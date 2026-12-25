package com.example.data.lyrics

import com.example.data.network.BetterLyricsApi
import com.example.domain.lyrics.EnhancedLrcParser
import com.example.domain.lyrics.LyricsFormat
import com.example.domain.lyrics.TimingQuality
import com.example.domain.lyrics.TrackMatcher
import com.example.domain.lyrics.TtmlParser
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.JsonEncodingException
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException

/**
 * Provider for the public BetterLyrics cache endpoint (`https://docs.betterlyrics.org/`):
 * `GET https://api.betterlyrics.org/getLyrics?s=<title>&a=<artist>&al=<album>&d=<durationSec>`
 *
 * Cached tracks return HTTP 200 `{ "ttml": "..." }` without an API key.
 * Uncached tracks return HTTP 401; this reports
 * `"Not available without authorization for this track"` and lets the repository fall back to
 * the next provider without disabling BetterLyrics or negative-caching the song.
 */
class BetterLyricsProvider(
    private val api: BetterLyricsApi,
) : LyricsProvider {

    override val id: String = LyricsProviderIds.BETTER_LYRICS
    override val name: String = PROVIDER_NAME
    override val supportsWordTiming: Boolean = true

    override suspend fun fetch(q: TrackQuery): ProviderResult {
        if (q.cleanTitle.isBlank()) return ProviderResult.NotFound

        val attempt = runCatching {
            val response = api.getLyrics(
                song = q.cleanTitle,
                artist = q.cleanArtist,
                album = q.album.takeIf { it.isNotBlank() },
                durationSec = q.durationSec.takeIf { it > 0 },
            )
            when {
                response.isSuccessful -> {
                    val ttml = response.body()?.ttml?.takeIf { it.isNotBlank() }
                        ?: return@runCatching ProviderResult.Error("Malformed response: missing ttml field")
                    parseTtml(ttml)
                }
                response.code() == 401 -> ProviderResult.Error(
                    reason = AUTH_REQUIRED_MESSAGE,
                    requiresAuth = true,
                )
                response.code() == 404 -> ProviderResult.NotFound
                response.code() == 429 -> ProviderResult.Error("Rate limited (HTTP 429)")
                else -> ProviderResult.Error("HTTP ${response.code()}")
            }
        }

        attempt.exceptionOrNull()?.let { err ->
            if (err is CancellationException) throw err
            return when (err) {
                is SocketTimeoutException -> ProviderResult.Error("BetterLyrics request timed out")
                is JsonDataException, is JsonEncodingException -> ProviderResult.Error("Malformed JSON response")
                is IOException -> ProviderResult.Error("BetterLyrics network error: ${err.message ?: "connection failed"}")
                else -> ProviderResult.Error(err.message ?: "BetterLyrics request failed")
            }
        }
        return attempt.getOrDefault(ProviderResult.NotFound)
    }

    internal fun parseTtml(ttml: String): ProviderResult {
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
            attributionUrl = ATTRIBUTION_URL,
        )
    }

    companion object {
        const val PROVIDER_NAME = "BetterLyrics"
        const val ATTRIBUTION_URL = "https://docs.betterlyrics.org/"
        const val AUTH_REQUIRED_MESSAGE = "Not available without authorization for this track"
    }
}
