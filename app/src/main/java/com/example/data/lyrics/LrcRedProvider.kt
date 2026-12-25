package com.example.data.lyrics

import com.example.data.network.LrcRedApi
import com.example.data.network.LrcRedHitDto
import com.example.domain.lyrics.EnhancedLrcParser
import com.example.domain.lyrics.LyricsFormat
import com.example.domain.lyrics.MatchCandidate
import com.example.domain.lyrics.TimingQuality
import com.example.domain.lyrics.TrackMatcher
import com.example.domain.lyrics.TtmlParser
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException

/**
 * Provider for lrc.red (`https://lrc.red/docs`):
 * - Uses `GET /s/{ISRC}.ttml` directly when MediaMetadata supplies a valid ISRC.
 * - Falls back to `GET /search.json?q=<title artist>` and selects a candidate conservatively
 *   using title, artist, remix/live/version markers, album, and duration tolerance.
 * - Preserves real TTML word/syllable timing and distinguishes WORD vs LINE timing.
 * - Attributes results to https://lrc.red and shares fetched documents via [ttmlCache].
 */
class LrcRedProvider(
    private val api: LrcRedApi,
    private val ttmlCache: TtmlDocumentCache = TtmlDocumentCache(),
) : LyricsProvider {

    override val id: String = LyricsProviderIds.LRC_RED
    override val name: String = PROVIDER_NAME
    override val supportsWordTiming: Boolean = true

    override suspend fun fetch(q: TrackQuery): ProviderResult {
        if (q.cleanTitle.isBlank() && !TrackMatcher.isValidIsrc(q.isrc)) {
            return ProviderResult.NotFound
        }

        // 1. Direct ISRC lookup first when available from media metadata
        val metadataIsrc = TrackMatcher.normalizeIsrc(q.isrc)
        if (metadataIsrc != null) {
            when (val direct = fetchByIsrcSafely(metadataIsrc)) {
                is ProviderResult.Synced -> return direct
                is ProviderResult.Error -> {
                    // Stop on rate limit instead of hammering search.json
                    if (direct.reason.contains("429")) return direct
                }
                else -> {
                    // Fall through to metadata search below
                }
            }
        }

        if (q.cleanTitle.isBlank()) return ProviderResult.NotFound

        // 2. Metadata search without requiring an ISRC
        val searchQuery = listOf(q.cleanTitle, q.cleanArtist)
            .filter { it.isNotBlank() }
            .joinToString(" ")

        val searchAttempt = runCatching {
            val response = api.search(searchQuery)
            when {
                response.isSuccessful -> {
                    val hits = response.body()?.hits.orEmpty()
                    val matched = selectBestHit(hits, q) ?: return@runCatching ProviderResult.NotFound
                    val isrc = TrackMatcher.normalizeIsrc(matched.isrc)
                        ?: return@runCatching ProviderResult.NotFound
                    fetchByIsrcSafely(isrc)
                }
                response.code() == 404 -> ProviderResult.NotFound
                response.code() == 429 -> ProviderResult.Error("Rate limited (HTTP 429)")
                else -> ProviderResult.Error("HTTP ${response.code()}")
            }
        }

        searchAttempt.exceptionOrNull()?.let { err ->
            if (err is CancellationException) throw err
            return mapNetworkError("lrc.red", err)
        }
        return searchAttempt.getOrDefault(ProviderResult.NotFound)
    }

    internal fun selectBestHit(hits: List<LrcRedHitDto>, q: TrackQuery): LrcRedHitDto? {
        if (hits.isEmpty()) return null
        val candidates = hits.mapNotNull { hit ->
            if (TrackMatcher.normalizeIsrc(hit.isrc) == null) return@mapNotNull null
            MatchCandidate(
                value = hit,
                title = hit.title,
                artist = hit.artist,
                album = hit.album,
                durationSec = hit.duration,
            )
        }
        return TrackMatcher.selectBestCandidate(
            candidates = candidates,
            queryTitle = q.cleanTitle,
            queryArtist = q.cleanArtist,
            queryAlbum = q.album,
            queryDurationSec = q.durationSec,
            durationToleranceSec = TrackMatcher.DEFAULT_DURATION_TOLERANCE_SEC,
        )
    }

    private suspend fun fetchByIsrcSafely(isrc: String): ProviderResult {
        val canonicalUrl = "https://lrc.red/s/$isrc.ttml"
        ttmlCache.get(canonicalUrl)?.let { cached ->
            return parseTtmlResult(cached.ttml, canonicalUrl)
        }

        val attempt = runCatching {
            val response = api.getTtmlByIsrc(isrc)
            when {
                response.isSuccessful -> {
                    val body = response.body()?.use { it.string() }.orEmpty()
                    if (body.isBlank()) {
                        ProviderResult.Error("Malformed empty TTML response")
                    } else {
                        ttmlCache.put(canonicalUrl, body, "lrc.red")
                        parseTtmlResult(body, canonicalUrl)
                    }
                }
                response.code() == 404 -> ProviderResult.NotFound
                response.code() == 429 -> ProviderResult.Error("Rate limited (HTTP 429)")
                else -> ProviderResult.Error("HTTP ${response.code()}")
            }
        }

        attempt.exceptionOrNull()?.let { err ->
            if (err is CancellationException) throw err
            return mapNetworkError("lrc.red", err)
        }
        return attempt.getOrDefault(ProviderResult.NotFound)
    }

    internal fun parseTtmlResult(ttml: String, canonicalUrl: String): ProviderResult {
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
            resolvedSourceName = PROVIDER_NAME,
            canonicalUrl = canonicalUrl,
            attributionUrl = ATTRIBUTION_URL,
        )
    }

    companion object {
        const val PROVIDER_NAME = "lrc.red"
        const val ATTRIBUTION_URL = "https://lrc.red"

        internal fun mapNetworkError(providerLabel: String, error: Throwable): ProviderResult.Error {
            return when (error) {
                is SocketTimeoutException -> ProviderResult.Error("$providerLabel request timed out")
                is IOException -> ProviderResult.Error("$providerLabel network error: ${error.message ?: "connection failed"}")
                else -> ProviderResult.Error(error.message ?: "$providerLabel request failed")
            }
        }
    }
}
