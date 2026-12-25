package com.example.data.lyrics

import com.example.data.network.LrcLibApi
import com.example.data.network.LrcLibTrackDto
import com.example.data.network.LyricsPlusApi
import com.example.data.network.LyricsPlusResponseDto
import com.example.domain.lyrics.EnhancedLrcParser
import com.example.domain.lyrics.LyricLine
import com.example.domain.lyrics.LyricWord
import com.example.domain.lyrics.LyricsFormat
import com.example.domain.lyrics.TimingQuality
import com.example.domain.lyrics.TrackMatcher
import kotlin.math.abs
import kotlinx.coroutines.CancellationException

data class TrackQuery(
    val cleanTitle: String,
    val cleanArtist: String,
    val album: String = "",
    val durationSec: Int = 0,
    val isrc: String = "",
)

sealed interface ProviderResult {
    data class Synced(
        val lrcText: String,
        val format: LyricsFormat = LyricsFormat.LRC,
        val timingQuality: TimingQuality = TimingQuality.LINE,
        val parsedLines: List<LyricLine> = emptyList(),
        val resolvedSourceName: String? = null,
        val canonicalUrl: String? = null,
        val attributionUrl: String? = null,
    ) : ProviderResult

    data class PlainOnly(val text: String) : ProviderResult
    data object Instrumental : ProviderResult
    data object NotFound : ProviderResult
    data class Error(
        val reason: String,
        val requiresAuth: Boolean = false,
    ) : ProviderResult
}

interface LyricsProvider {
    val id: String
        get() = name.lowercase()
    val name: String
    val supportsWordTiming: Boolean
        get() = false
    suspend fun fetch(q: TrackQuery): ProviderResult
}

/**
 * Primary lyrics provider backed by LRCLIB (`/api/get` with fallback to `/api/search` matching
 * the closest duration within 3.0 seconds and validating title/artist compatibility).
 */
class LrclibProvider(
    private val api: LrcLibApi,
) : LyricsProvider {

    override val id: String = LyricsProviderIds.LRCLIB
    override val name: String = PROVIDER_NAME
    override val supportsWordTiming: Boolean = false

    override suspend fun fetch(q: TrackQuery): ProviderResult {
        if (q.cleanTitle.isBlank()) return ProviderResult.NotFound

        val result = runCatching {
            val matchedDto = fetchTrackDto(q)
            matchedDto?.toProviderResult(q) ?: ProviderResult.NotFound
        }
        result.exceptionOrNull()?.let { error ->
            if (error is CancellationException) throw error
            return ProviderResult.Error(error.message ?: "LRCLIB request failed")
        }
        return result.getOrDefault(ProviderResult.NotFound)
    }

    private suspend fun fetchTrackDto(q: TrackQuery): LrcLibTrackDto? {
        if (q.cleanArtist.isNotBlank()) {
            val getResponse = api.getLyrics(
                trackName = q.cleanTitle,
                artistName = q.cleanArtist,
                albumName = q.album.takeIf { it.isNotBlank() },
                duration = q.durationSec.takeIf { it > 0 },
            )
            when {
                getResponse.isSuccessful -> {
                    val body = getResponse.body()
                    if (body != null &&
                        TrackMatcher.isMetadataMatch(q.cleanTitle, q.cleanArtist, body.trackName, body.artistName) &&
                        (q.durationSec <= 0 || body.duration == null ||
                            TrackMatcher.isDurationMatch(body.duration, q.durationSec, MAX_DURATION_TOLERANCE_SEC))
                    ) {
                        return body
                    }
                }
                getResponse.code() == 404 -> {
                    // Fall through to /api/search below
                }
                else -> {
                    throw IllegalStateException("HTTP ${getResponse.code()}")
                }
            }
        }

        val searchQuery = listOf(q.cleanTitle, q.cleanArtist)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        val searchResponse = api.searchLyrics(query = searchQuery)
        if (!searchResponse.isSuccessful) {
            if (searchResponse.code() == 404) return null
            throw IllegalStateException("Search HTTP ${searchResponse.code()}")
        }

        val candidates = searchResponse.body().orEmpty()
        return pickBestSearchCandidate(candidates, q)
    }

    internal fun pickBestSearchCandidate(
        candidates: List<LrcLibTrackDto>,
        targetDurationSec: Int,
    ): LrcLibTrackDto? = pickBestSearchCandidate(candidates, TrackQuery("", "", durationSec = targetDurationSec))

    internal fun pickBestSearchCandidate(
        candidates: List<LrcLibTrackDto>,
        query: TrackQuery,
    ): LrcLibTrackDto? {
        if (candidates.isEmpty()) return null

        val withContent = candidates.filter { dto ->
            val hasBody = !dto.syncedLyrics.isNullOrBlank() ||
                !dto.plainLyrics.isNullOrBlank() ||
                dto.instrumental == true
            val metaOk = if (query.cleanTitle.isBlank()) {
                true
            } else {
                TrackMatcher.isMetadataMatch(query.cleanTitle, query.cleanArtist, dto.trackName, dto.artistName)
            }
            hasBody && metaOk
        }
        if (withContent.isEmpty()) return null

        if (query.durationSec <= 0) {
            return withContent.firstOrNull { !it.syncedLyrics.isNullOrBlank() }
                ?: withContent.first()
        }

        val withinTolerance = withContent.mapNotNull { dto ->
            val candidateDuration = dto.duration ?: return@mapNotNull null
            val delta = abs(candidateDuration - query.durationSec.toDouble())
            if (delta <= MAX_DURATION_TOLERANCE_SEC) {
                dto to delta
            } else {
                null
            }
        }

        if (withinTolerance.isEmpty()) return null

        return withinTolerance
            .sortedWith(
                compareBy<Pair<LrcLibTrackDto, Double>> { it.second }
                    .thenByDescending { !it.first.syncedLyrics.isNullOrBlank() }
            )
            .first()
            .first
    }

    companion object {
        const val PROVIDER_NAME = "LRCLIB"
        const val MAX_DURATION_TOLERANCE_SEC = TrackMatcher.DEFAULT_DURATION_TOLERANCE_SEC
    }
}

/**
 * Fallback lyrics provider backed by LRCMux (`GET {base}/api/get` with LRCLIB-compatible query
 * parameters and JSON fields). Detects Enhanced LRC word tags automatically when returned.
 */
class LrcMuxProvider(
    private val api: LrcLibApi,
) : LyricsProvider {

    override val id: String = LyricsProviderIds.LRCMUX
    override val name: String = PROVIDER_NAME
    override val supportsWordTiming: Boolean = true

    override suspend fun fetch(q: TrackQuery): ProviderResult {
        if (q.cleanTitle.isBlank()) return ProviderResult.NotFound

        val result = runCatching {
            val response = api.getLyrics(
                trackName = q.cleanTitle,
                artistName = q.cleanArtist,
                albumName = q.album.takeIf { it.isNotBlank() },
                duration = q.durationSec.takeIf { it > 0 },
            )
            when {
                response.isSuccessful -> {
                    response.body()?.toProviderResult(q) ?: ProviderResult.NotFound
                }
                response.code() == 404 -> ProviderResult.NotFound
                else -> ProviderResult.Error("HTTP ${response.code()}")
            }
        }
        result.exceptionOrNull()?.let { error ->
            if (error is CancellationException) throw error
            return ProviderResult.Error(error.message ?: "LRCMux request failed")
        }
        return result.getOrDefault(ProviderResult.NotFound)
    }

    companion object {
        const val PROVIDER_NAME = "LRCMux"
        const val BASE_URL = "https://api.lrcmux.dev/"
    }
}

/**
 * Clean-room LyricsPlus v2 provider (`GET /v2/lyrics/get`, Apache-2.0 protocol).
 * Supports real word/syllable timestamps (`syllabus`) and falls back gracefully to a secondary
 * public mirror only on network errors or 429/5xx responses.
 */
class LyricsPlusProvider(
    private val apis: List<LyricsPlusApi>,
) : LyricsProvider {

    constructor(api: LyricsPlusApi) : this(listOf(api))

    override val id: String = LyricsProviderIds.LYRICSPLUS
    override val name: String = PROVIDER_NAME
    override val supportsWordTiming: Boolean = true

    override suspend fun fetch(q: TrackQuery): ProviderResult {
        if (q.cleanTitle.isBlank()) return ProviderResult.NotFound
        if (apis.isEmpty()) return ProviderResult.Error("No LyricsPlus mirrors configured")

        var sawNotFound = false
        var lastError: String? = null

        for (api in apis) {
            val attempt = runCatching {
                val response = api.getLyrics(
                    title = q.cleanTitle,
                    artist = q.cleanArtist,
                    album = q.album.takeIf { it.isNotBlank() },
                    durationSec = q.durationSec.takeIf { it > 0 },
                    isrc = q.isrc.takeIf { it.isNotBlank() },
                )
                when {
                    response.isSuccessful -> {
                        val body = response.body() ?: return@runCatching ProviderResult.NotFound
                        parseLyricsPlusResponse(body, q)
                    }
                    response.code() == 404 -> ProviderResult.NotFound
                    response.code() == 429 -> ProviderResult.Error("Rate limited (HTTP 429)")
                    else -> ProviderResult.Error("HTTP ${response.code()}")
                }
            }

            val err = attempt.exceptionOrNull()
            if (err is CancellationException) throw err
            if (err != null) {
                lastError = err.message ?: "LyricsPlus request failed"
                continue
            }

            when (val res = attempt.getOrDefault(ProviderResult.NotFound)) {
                is ProviderResult.Synced -> return res
                is ProviderResult.PlainOnly -> return res
                ProviderResult.Instrumental -> return res
                ProviderResult.NotFound -> sawNotFound = true
                is ProviderResult.Error -> lastError = res.reason
            }
        }

        return if (sawNotFound) {
            ProviderResult.NotFound
        } else {
            ProviderResult.Error(lastError ?: "LyricsPlus mirrors unavailable")
        }
    }

    internal fun parseLyricsPlusResponse(
        dto: LyricsPlusResponseDto,
        query: TrackQuery,
    ): ProviderResult {
        val rawLines = dto.lyrics.orEmpty()
        if (rawLines.isEmpty()) return ProviderResult.NotFound

        val meta = dto.metadata
        if (!TrackMatcher.isMetadataMatch(query.cleanTitle, query.cleanArtist, meta?.title, meta?.artist)) {
            return ProviderResult.NotFound
        }
        val metaDurationSec = meta?.durationMs?.takeIf { it > 0L }?.let { ms ->
            // LyricsPlus may return ms or seconds depending on upstream source
            if (ms > 1_000L) ms / 1_000.0 else ms.toDouble()
        }
        if (query.durationSec > 0 && metaDurationSec != null &&
            !TrackMatcher.isDurationMatch(metaDurationSec, query.durationSec, TrackMatcher.DEFAULT_DURATION_TOLERANCE_SEC + 1.0)
        ) {
            return ProviderResult.NotFound
        }

        val parsedLines = mutableListOf<LyricLine>()
        val isWordType = dto.type.equals("Word", ignoreCase = true)

        for (lineDto in rawLines) {
            val lineStart = lineDto.timeMs ?: continue
            if (lineStart < 0L) continue
            val lineEnd = lineDto.durationMs?.takeIf { it > 0L }?.let { lineStart + it }
            val lineTextFallback = lineDto.text?.trim().orEmpty()

            val syllables = lineDto.syllabus.orEmpty()
            val mergedWords = if (syllables.isNotEmpty()) {
                mergeSyllablesToWords(syllables)
            } else {
                emptyList()
            }

            if (mergedWords.isNotEmpty()) {
                val text = lineTextFallback.ifEmpty { mergedWords.joinToString(" ") { it.text } }
                parsedLines.add(
                    LyricLine(
                        timeMs = lineStart,
                        text = text,
                        endTimeMs = lineEnd ?: mergedWords.last().endMs,
                        words = mergedWords,
                    )
                )
            } else if (lineTextFallback.isNotEmpty()) {
                parsedLines.add(
                    LyricLine(
                        timeMs = lineStart,
                        text = lineTextFallback,
                        endTimeMs = lineEnd,
                    )
                )
            }
        }

        val validated = TrackMatcher.validateAndNormalizeLines(parsedLines)
        if (validated.isEmpty()) {
            val plain = rawLines.mapNotNull { it.text?.trim()?.takeIf { t -> t.isNotEmpty() } }
            return if (plain.isNotEmpty()) {
                ProviderResult.PlainOnly(plain.joinToString("\n"))
            } else {
                ProviderResult.NotFound
            }
        }

        val detected = TrackMatcher.detectTimingQuality(validated)
        val quality = if (isWordType && detected == TimingQuality.WORD) {
            TimingQuality.WORD
        } else {
            detected
        }
        val format = if (quality == TimingQuality.WORD) {
            LyricsFormat.ENHANCED_LRC
        } else {
            LyricsFormat.LRC
        }

        return ProviderResult.Synced(
            lrcText = EnhancedLrcParser.encode(validated),
            format = format,
            timingQuality = quality,
            parsedLines = validated,
        )
    }

    /**
     * Merges consecutive syllable tokens into whole words using trailing whitespace as the word
     * boundary marker while preserving exact syllable start/end timestamps.
     */
    private fun mergeSyllablesToWords(syllables: List<com.example.data.network.LyricsPlusSyllableDto>): List<LyricWord> {
        val valid = syllables.mapNotNull { s ->
            val rawText = s.text ?: return@mapNotNull null
            val trimmed = rawText.trim()
            val start = s.timeMs ?: return@mapNotNull null
            if (trimmed.isEmpty() || start < 0L) return@mapNotNull null
            val duration = s.durationMs?.coerceAtLeast(1L) ?: DEFAULT_SYLLABLE_MS
            val endsWithSpace = rawText.lastOrNull()?.isWhitespace() == true
            Triple(trimmed, start to (start + duration), endsWithSpace)
        }.sortedBy { it.second.first }

        if (valid.isEmpty()) return emptyList()

        val words = mutableListOf<LyricWord>()
        var textBuilder = StringBuilder()
        var wordStart = -1L
        var wordEnd = -1L

        for ((text, range, endsWithSpace) in valid) {
            val (sStart, sEnd) = range
            if (wordStart < 0L) {
                wordStart = sStart
                wordEnd = sEnd
                textBuilder.append(text)
            } else {
                textBuilder.append(text)
                if (sEnd > wordEnd) wordEnd = sEnd
            }

            if (endsWithSpace) {
                val wordText = textBuilder.toString().trim()
                if (wordText.isNotEmpty()) {
                    words.add(
                        LyricWord(
                            text = wordText,
                            startMs = wordStart,
                            endMs = wordEnd.coerceAtLeast(wordStart + 1L),
                        )
                    )
                }
                textBuilder = StringBuilder()
                wordStart = -1L
                wordEnd = -1L
            }
        }

        if (wordStart >= 0L) {
            val wordText = textBuilder.toString().trim()
            if (wordText.isNotEmpty()) {
                words.add(
                    LyricWord(
                        text = wordText,
                        startMs = wordStart,
                        endMs = wordEnd.coerceAtLeast(wordStart + 1L),
                    )
                )
            }
        }

        return words
    }

    companion object {
        const val PROVIDER_NAME = "LyricsPlus"
        private const val DEFAULT_SYLLABLE_MS = 280L
    }
}

private fun LrcLibTrackDto.toProviderResult(query: TrackQuery): ProviderResult {
    if (!TrackMatcher.isMetadataMatch(query.cleanTitle, query.cleanArtist, trackName, artistName)) {
        return ProviderResult.NotFound
    }
    if (query.durationSec > 0 && duration != null &&
        !TrackMatcher.isDurationMatch(duration, query.durationSec, TrackMatcher.DEFAULT_DURATION_TOLERANCE_SEC)
    ) {
        return ProviderResult.NotFound
    }

    val synced = syncedLyrics?.takeIf { it.isNotBlank() }
    if (synced != null) {
        val parsed = EnhancedLrcParser.parse(synced)
        val validated = TrackMatcher.validateAndNormalizeLines(parsed.lines)
        if (validated.isNotEmpty()) {
            val quality = TrackMatcher.detectTimingQuality(validated)
            val format = if (quality == TimingQuality.WORD) LyricsFormat.ENHANCED_LRC else LyricsFormat.LRC
            return ProviderResult.Synced(
                lrcText = synced,
                format = format,
                timingQuality = quality,
                parsedLines = validated,
            )
        }
    }
    val plain = plainLyrics?.takeIf { it.isNotBlank() }
    if (plain != null) {
        return ProviderResult.PlainOnly(plain)
    }
    if (instrumental == true) {
        return ProviderResult.Instrumental
    }
    return ProviderResult.NotFound
}
