package com.example.domain.lyrics

import kotlin.math.abs

/**
 * Metadata candidate used for conservative cross-provider matching (title, artist, album,
 * version/remix qualifiers, duration, and timing indicator).
 */
data class MatchCandidate<T>(
    val value: T,
    val title: String?,
    val artist: String?,
    val album: String? = null,
    val durationSec: Double? = null,
    val hasWordTimingHint: Boolean = false,
)

/**
 * Validates provider candidate metadata and parsed lyric timelines so wrong songs, remix/live
 * version mismatches, duration mismatches, or malformed timestamps never replace valid lyrics.
 */
object TrackMatcher {

    const val DEFAULT_DURATION_TOLERANCE_SEC = 3.0

    private val isrcRegex: Regex? by lazy {
        runCatching { Regex("""^[A-Z]{2}[A-Z0-9]{3}\d{7}$""") }.getOrNull()
    }

    private val nonWordRegex: Regex? by lazy {
        runCatching { Regex("""[^\p{L}\p{N}\s]+""") }.getOrNull()
    }

    private val whitespaceRegex: Regex? by lazy {
        runCatching { Regex("""\s+""") }.getOrNull()
    }

    private val majorVersionKeywords: Set<String> = setOf(
        "remix",
        "live",
        "acoustic",
        "instrumental",
        "karaoke",
        "slowed",
        "sped",
        "nightcore",
        "dub",
        "demo",
        "cover",
        "tribute",
        "reprise",
        "mashup",
        "vip",
        "unplugged",
        "orchestral",
        "acapella",
    )

    private val editVersionKeywords: Set<String> = setOf(
        "radio",
        "extended",
        "edit",
        "short",
    )

    fun normalizeIsrc(raw: String?): String? {
        val cleaned = raw?.trim()?.replace("-", "")?.uppercase().orEmpty()
        if (cleaned.length != 12) return null
        return cleaned.takeIf { isrcRegex?.matches(it) == true }
    }

    fun isValidIsrc(raw: String?): Boolean = normalizeIsrc(raw) != null

    fun isDurationMatch(
        candidateDurationSec: Double?,
        targetDurationSec: Int,
        toleranceSec: Double = DEFAULT_DURATION_TOLERANCE_SEC,
    ): Boolean {
        if (targetDurationSec <= 0) return true
        val candidate = candidateDurationSec ?: return false
        if (candidate <= 0.0 || candidate.isNaN() || candidate.isInfinite()) return false
        return abs(candidate - targetDurationSec.toDouble()) <= toleranceSec
    }

    fun isMetadataMatch(
        queryTitle: String,
        queryArtist: String,
        candidateTitle: String?,
        candidateArtist: String?,
    ): Boolean {
        val normQueryTitle = TitleCleaner.normalizeForKey(TitleCleaner.cleanTitle(queryTitle))
        if (normQueryTitle.isBlank()) return false

        // Only enforce title check when provider actually supplied a candidate title
        val normCandTitle = candidateTitle?.let { TitleCleaner.normalizeForKey(TitleCleaner.cleanTitle(it)) }.orEmpty()
        if (normCandTitle.isNotBlank() && !isTokenCompatible(normQueryTitle, normCandTitle, minOverlap = 0.5)) {
            return false
        }

        // Only enforce artist check when both query and candidate supply an artist
        val normQueryArtist = TitleCleaner.normalizeForKey(TitleCleaner.cleanArtist(queryArtist))
        val normCandArtist = candidateArtist?.let { TitleCleaner.normalizeForKey(TitleCleaner.cleanArtist(it)) }.orEmpty()
        if (normQueryArtist.isNotBlank() && normCandArtist.isNotBlank()) {
            if (!isTokenCompatible(normQueryArtist, normCandArtist, minOverlap = 0.4)) {
                return false
            }
        }
        return true
    }

    /**
     * Checks whether major version tags (remix, live, acoustic, instrumental, karaoke, slowed, etc.)
     * match between query and candidate titles so a remix or live cut is not picked for an album cut.
     */
    fun isVersionCompatible(queryTitle: String, candidateTitle: String?): Boolean {
        if (candidateTitle.isNullOrBlank()) return true
        val qMajor = extractKeywords(queryTitle, majorVersionKeywords)
        val cMajor = extractKeywords(candidateTitle, majorVersionKeywords)
        return qMajor == cMajor
    }

    /**
     * Conservatively picks the best candidate matching title, artist, version/remix markers,
     * album (tie-breaker), duration tolerance, and word-timing hint.
     */
    fun <T> selectBestCandidate(
        candidates: List<MatchCandidate<T>>,
        queryTitle: String,
        queryArtist: String,
        queryAlbum: String = "",
        queryDurationSec: Int = 0,
        durationToleranceSec: Double = DEFAULT_DURATION_TOLERANCE_SEC,
    ): T? {
        if (candidates.isEmpty() || queryTitle.isBlank()) return null

        val normQueryTitle = TitleCleaner.normalizeForKey(TitleCleaner.cleanTitle(queryTitle))
        val normQueryAlbum = TitleCleaner.normalizeForKey(queryAlbum)
        val queryEditTags = extractKeywords(queryTitle, editVersionKeywords)

        val eligible = candidates.mapNotNull { candidate ->
            if (!isMetadataMatch(queryTitle, queryArtist, candidate.title, candidate.artist)) {
                return@mapNotNull null
            }
            if (!isVersionCompatible(queryTitle, candidate.title)) {
                return@mapNotNull null
            }
            val durationDelta = if (queryDurationSec > 0 && candidate.durationSec != null && candidate.durationSec > 0.0) {
                val delta = abs(candidate.durationSec - queryDurationSec.toDouble())
                if (delta > durationToleranceSec) return@mapNotNull null
                delta
            } else if (queryDurationSec > 0 && candidate.durationSec == null) {
                // Unknown candidate duration is allowed only as a fallback penalty
                durationToleranceSec + 1.0
            } else {
                0.0
            }

            val normCandTitle = candidate.title?.let { TitleCleaner.normalizeForKey(TitleCleaner.cleanTitle(it)) }.orEmpty()
            val exactTitleMatch = normCandTitle.isNotBlank() && normCandTitle == normQueryTitle

            val candEditTags = extractKeywords(candidate.title.orEmpty(), editVersionKeywords)
            val editMatch = queryEditTags == candEditTags

            val normCandAlbum = candidate.album?.let { TitleCleaner.normalizeForKey(it) }.orEmpty()
            val albumMatch = normQueryAlbum.isNotBlank() && normCandAlbum.isNotBlank() &&
                (normCandAlbum == normQueryAlbum || normCandAlbum.contains(normQueryAlbum) || normQueryAlbum.contains(normCandAlbum))

            val hasKnownDuration = candidate.durationSec != null && candidate.durationSec > 0.0
            ScoredCandidate(
                value = candidate.value,
                exactTitleMatch = exactTitleMatch,
                editMatch = editMatch,
                albumMatch = albumMatch,
                hasWordTimingHint = candidate.hasWordTimingHint,
                hasKnownDuration = hasKnownDuration,
                durationDelta = durationDelta,
            )
        }

        if (eligible.isEmpty()) return null

        // If query specified duration, do not pick an unknown-duration candidate when a verified
        // duration-matched candidate exists.
        return eligible
            .sortedWith(
                compareByDescending<ScoredCandidate<T>> { it.editMatch }
                    .thenByDescending { queryDurationSec <= 0 || it.hasKnownDuration }
                    .thenBy { it.durationDelta }
                    .thenByDescending { it.exactTitleMatch }
                    .thenByDescending { it.albumMatch }
                    .thenByDescending { it.hasWordTimingHint }
            )
            .first()
            .value
    }

    fun validateAndNormalizeLines(rawLines: List<LyricLine>): List<LyricLine> {
        if (rawLines.isEmpty()) return emptyList()
        val valid = rawLines.mapNotNull { line ->
            val trimmedText = line.text.trim()
            if (line.timeMs < 0L || trimmedText.isEmpty()) return@mapNotNull null

            val normalizedWords = line.words
                .mapNotNull { word ->
                    val wText = word.text.trim()
                    if (word.startMs < 0L || wText.isEmpty()) return@mapNotNull null
                    val safeEnd = if (word.endMs > word.startMs) word.endMs else word.startMs + 1L
                    word.copy(text = wText, endMs = safeEnd)
                }
                .sortedBy { it.startMs }

            val safeEnd = line.endTimeMs?.takeIf { it >= line.timeMs }
                ?: normalizedWords.lastOrNull()?.endMs
            LyricLine(
                timeMs = line.timeMs,
                text = trimmedText,
                endTimeMs = safeEnd,
                words = normalizedWords,
            )
        }
        return valid.sortedBy { it.timeMs }
    }

    fun detectTimingQuality(lines: List<LyricLine>): TimingQuality {
        if (lines.isEmpty()) return TimingQuality.NONE
        val linesWithWords = lines.count { it.words.isNotEmpty() }
        // Require at least one line (and >= 25% of lines when >= 4 lines exist) to carry real word timing
        val hasMeaningfulWordTiming = when {
            linesWithWords == 0 -> false
            lines.size < 4 -> linesWithWords >= 1
            else -> linesWithWords * 4 >= lines.size
        }
        return if (hasMeaningfulWordTiming) TimingQuality.WORD else TimingQuality.LINE
    }

    private fun extractKeywords(raw: String, dictionary: Set<String>): Set<String> {
        val cleaned = nonWordRegex?.replace(raw.lowercase(), " ") ?: raw.lowercase()
        val tokens = whitespaceRegex?.split(cleaned.trim()) ?: cleaned.trim().split(' ')
        return tokens.filter { it in dictionary }.toSet()
    }

    private fun isTokenCompatible(a: String, b: String, minOverlap: Double): Boolean {
        if (a == b) return true
        if (a.contains(b) || b.contains(a)) return true
        val tokensA = a.split(' ').filter { it.length > 1 }.toSet().ifEmpty { a.split(' ').filter { it.isNotEmpty() }.toSet() }
        val tokensB = b.split(' ').filter { it.length > 1 }.toSet().ifEmpty { b.split(' ').filter { it.isNotEmpty() }.toSet() }
        if (tokensA.isEmpty() || tokensB.isEmpty()) return true
        val shared = tokensA.intersect(tokensB).size.toDouble()
        val denominator = minOf(tokensA.size, tokensB.size).toDouble().coerceAtLeast(1.0)
        return (shared / denominator) >= minOverlap
    }

    private data class ScoredCandidate<T>(
        val value: T,
        val exactTitleMatch: Boolean,
        val editMatch: Boolean,
        val albumMatch: Boolean,
        val hasWordTimingHint: Boolean,
        val hasKnownDuration: Boolean,
        val durationDelta: Double,
    )
}
