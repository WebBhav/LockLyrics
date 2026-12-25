package com.example.data.lyrics

import com.example.data.network.BiniLyricsCandidateDto
import com.example.data.network.BiniLyricsResponseDto
import com.example.data.network.LrcLibNetworkFactory
import com.example.data.network.SafeLyricsUrlValidator
import com.example.domain.lyrics.EnhancedLrcParser
import com.example.domain.lyrics.LyricsFormat
import com.example.domain.lyrics.MatchCandidate
import com.example.domain.lyrics.TimingQuality
import com.example.domain.lyrics.TrackMatcher
import com.example.domain.lyrics.TtmlParser
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient

/**
 * Compatible lookup provider for BiniLyrics (`https://lyrics-api.binimum.org/`).
 *
 * This endpoint currently redirects (HTTP 307) to `https://lrc.red/api/v1` and may serve the same
 * catalogue as [LrcRedProvider]. All redirects and returned `lyricsUrl` targets are strictly
 * validated against trusted HTTPS hosts and public IP addresses. Fetched TTML documents are shared
 * via [ttmlCache] to prevent duplicate downloads, and lrc.red attribution is applied whenever
 * data resolves from lrc.red.
 */
class BiniLyricsProvider(
    private val client: OkHttpClient,
    private val ttmlCache: TtmlDocumentCache = TtmlDocumentCache(),
    private val baseUrl: HttpUrl = LrcLibNetworkFactory.BINI_LYRICS_BASE_URL.toHttpUrlOrNull()
        ?: error("Invalid BiniLyrics base URL"),
    private val allowedHosts: Set<String> = SafeLyricsUrlValidator.BINI_LYRICS_ALLOWED_HOSTS,
) : LyricsProvider {

    override val id: String = LyricsProviderIds.BINI_LYRICS
    override val name: String = PROVIDER_NAME
    override val supportsWordTiming: Boolean = true

    private val moshiAdapter = LrcLibNetworkFactory.createMoshi()
        .adapter(BiniLyricsResponseDto::class.java)

    override suspend fun fetch(q: TrackQuery): ProviderResult {
        if (q.cleanTitle.isBlank()) return ProviderResult.NotFound

        val requestUrl = baseUrl.newBuilder()
            .addQueryParameter("track", q.cleanTitle)
            .apply {
                if (q.cleanArtist.isNotBlank()) addQueryParameter("artist", q.cleanArtist)
                if (q.album.isNotBlank()) addQueryParameter("album", q.album)
                if (q.durationSec > 0) addQueryParameter("duration", q.durationSec.toString())
            }
            .build()

        val attempt = runCatching {
            val response = SafeLyricsUrlValidator.executeWithSafeRedirects(
                client = client,
                initialUrl = requestUrl,
                allowedHosts = allowedHosts,
                acceptHeader = "application/json",
            )
            response.use { res ->
                when {
                    res.isSuccessful -> {
                        val finalSearchUrl = res.request.url
                        val rawJson = res.body?.string().orEmpty()
                        if (rawJson.isBlank()) {
                            return@runCatching ProviderResult.Error("Malformed empty response")
                        }
                        val dto = runCatching { moshiAdapter.fromJson(rawJson) }.getOrNull()
                            ?: return@runCatching ProviderResult.Error("Malformed JSON response")

                        val candidate = selectBestCandidate(dto.results.orEmpty(), q)
                            ?: return@runCatching ProviderResult.NotFound
                        val rawLyricsUrl = candidate.lyricsUrl?.trim().orEmpty()
                        if (rawLyricsUrl.isEmpty()) {
                            return@runCatching ProviderResult.NotFound
                        }

                        val validatedUrl = SafeLyricsUrlValidator.validateTrustedHttpsUrl(
                            rawUrl = rawLyricsUrl,
                            allowedHosts = allowedHosts,
                            baseUrl = finalSearchUrl,
                        ) ?: return@runCatching ProviderResult.Error("Blocked untrusted lyricsUrl")

                        val resolvedFromLrcRed = isLrcRedSource(
                            responseSource = dto.source,
                            searchHost = finalSearchUrl.host,
                            lyricsHost = validatedUrl.host,
                        )

                        fetchAndParseTtml(
                            targetUrl = validatedUrl,
                            fromLrcRed = resolvedFromLrcRed,
                        )
                    }
                    res.code == 401 -> ProviderResult.Error(
                        reason = "Not available without authorization for this track",
                        requiresAuth = true,
                    )
                    res.code == 404 -> ProviderResult.NotFound
                    res.code == 429 -> ProviderResult.Error("Rate limited (HTTP 429)")
                    else -> ProviderResult.Error("HTTP ${res.code}")
                }
            }
        }

        attempt.exceptionOrNull()?.let { err ->
            if (err is CancellationException) throw err
            return when (err) {
                is SecurityException -> ProviderResult.Error(err.message ?: "Blocked unsafe URL")
                is SocketTimeoutException -> ProviderResult.Error("BiniLyrics request timed out")
                is IOException -> ProviderResult.Error("BiniLyrics network error: ${err.message ?: "connection failed"}")
                else -> ProviderResult.Error(err.message ?: "BiniLyrics request failed")
            }
        }
        return attempt.getOrDefault(ProviderResult.NotFound)
    }

    internal fun selectBestCandidate(
        candidates: List<BiniLyricsCandidateDto>,
        q: TrackQuery,
    ): BiniLyricsCandidateDto? {
        if (candidates.isEmpty()) return null
        val matchCandidates = candidates.mapNotNull { item ->
            if (item.lyricsUrl.isNullOrBlank()) return@mapNotNull null
            val hasWordHint = item.timingType.equals("word", ignoreCase = true) ||
                item.timingType.equals("syllable", ignoreCase = true)
            MatchCandidate(
                value = item,
                title = item.trackName,
                artist = item.artistName,
                album = item.albumName,
                durationSec = item.duration,
                hasWordTimingHint = hasWordHint,
            )
        }
        return TrackMatcher.selectBestCandidate(
            candidates = matchCandidates,
            queryTitle = q.cleanTitle,
            queryArtist = q.cleanArtist,
            queryAlbum = q.album,
            queryDurationSec = q.durationSec,
            durationToleranceSec = TrackMatcher.DEFAULT_DURATION_TOLERANCE_SEC,
        )
    }

    private fun fetchAndParseTtml(
        targetUrl: HttpUrl,
        fromLrcRed: Boolean,
    ): ProviderResult {
        val canonicalKey = targetUrl.toString()
        ttmlCache.get(canonicalKey)?.let { cached ->
            val cachedFromLrcRed = fromLrcRed || cached.resolvedHost.endsWith("lrc.red")
            return buildSyncedResult(cached.ttml, canonicalKey, cachedFromLrcRed)
        }

        val response = SafeLyricsUrlValidator.executeWithSafeRedirects(
            client = client,
            initialUrl = targetUrl,
            allowedHosts = allowedHosts,
            acceptHeader = "application/ttml+xml, application/xml, text/xml;q=0.9, */*;q=0.5",
        )
        return response.use { res ->
            when {
                res.isSuccessful -> {
                    val ttml = res.body?.string().orEmpty()
                    if (ttml.isBlank()) {
                        ProviderResult.Error("Malformed empty TTML response")
                    } else {
                        val finalHost = res.request.url.host.lowercase()
                        val resolvedFromLrcRed = fromLrcRed ||
                            finalHost == "lrc.red" ||
                            finalHost == "www.lrc.red"
                        ttmlCache.put(canonicalKey, ttml, finalHost)
                        val finalUrl = res.request.url.toString()
                        if (finalUrl != canonicalKey) {
                            ttmlCache.put(finalUrl, ttml, finalHost)
                        }
                        buildSyncedResult(ttml, finalUrl, resolvedFromLrcRed)
                    }
                }
                res.code == 401 -> ProviderResult.Error(
                    reason = "Not available without authorization for this track",
                    requiresAuth = true,
                )
                res.code == 404 -> ProviderResult.NotFound
                res.code == 429 -> ProviderResult.Error("Rate limited (HTTP 429)")
                else -> ProviderResult.Error("HTTP ${res.code}")
            }
        }
    }

    private fun buildSyncedResult(
        ttml: String,
        canonicalUrl: String,
        fromLrcRed: Boolean,
    ): ProviderResult {
        val parsed = TtmlParser.parse(ttml)
        val validated = TrackMatcher.validateAndNormalizeLines(parsed.lines)
        if (validated.isEmpty()) {
            return ProviderResult.Error("Malformed TTML response")
        }

        val detected = TrackMatcher.detectTimingQuality(validated)
        val effectiveQuality = if (parsed.timingQuality == TimingQuality.WORD && detected == TimingQuality.WORD) {
            TimingQuality.WORD
        } else {
            TimingQuality.LINE
        }

        return ProviderResult.Synced(
            lrcText = EnhancedLrcParser.encode(validated),
            format = LyricsFormat.TTML,
            timingQuality = effectiveQuality,
            parsedLines = validated,
            resolvedSourceName = if (fromLrcRed) "BiniLyrics · lrc.red" else PROVIDER_NAME,
            canonicalUrl = canonicalUrl,
            attributionUrl = if (fromLrcRed) LrcRedProvider.ATTRIBUTION_URL else ATTRIBUTION_URL,
        )
    }

    private fun isLrcRedSource(
        responseSource: String?,
        searchHost: String,
        lyricsHost: String,
    ): Boolean {
        val src = responseSource.orEmpty().uppercase()
        val sHost = searchHost.lowercase()
        val lHost = lyricsHost.lowercase()
        return src.contains("LRC-RED") ||
            src.contains("LRC.RED") ||
            sHost == "lrc.red" || sHost == "www.lrc.red" ||
            lHost == "lrc.red" || lHost == "www.lrc.red"
    }

    companion object {
        const val PROVIDER_NAME = "BiniLyrics"
        const val ATTRIBUTION_URL = "https://lyrics-api.binimum.org/"
    }
}
