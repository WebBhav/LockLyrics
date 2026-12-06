package com.example.domain.lyrics

import java.text.Normalizer
import java.util.Locale

data class CleanedTrackMetadata(
    val title: String,
    val artist: String,
    val album: String,
)

object TitleCleaner {

    private val bracketedNoiseRegex: Regex? by lazy {
        runCatching {
            Regex(
                pattern = """[\(\[\{]\s*(?:official(?:\s+(?:music|lyric|lyrics|audio|hd|4k|visualizer))?\s*(?:video|audio|visualizer|mv)?|lyrics?(?:\s+video)?|audio|hd|4k|hq|visualizer|music\s+video|mv|remaster(?:ed)?(?:\s+\d{4})?|\d{4}\s+remaster(?:ed)?|deluxe(?:\s+edition)?|explicit|clean|radio\s+edit|single\s+version|album\s+version|original\s+mix|bonus\s+track|live(?:\s+at\s+[^\)\]\}]*)?)\s*[\)\]\}]""",
                option = RegexOption.IGNORE_CASE,
            )
        }.getOrNull()
    }

    private val bracketedFeatRegex: Regex? by lazy {
        runCatching {
            Regex(
                pattern = """[\(\[\{]\s*(?:feat\.?|ft\.?|featuring)\s+[^\)\]\}]*[\)\]\}]""",
                option = RegexOption.IGNORE_CASE,
            )
        }.getOrNull()
    }

    private val trailingFeatRegex: Regex? by lazy {
        runCatching {
            Regex(
                pattern = """(?:\s+[\-–—\|]?\s*|\s+)(?:feat\.?|ft\.?|featuring)\s+.+$""",
                option = RegexOption.IGNORE_CASE,
            )
        }.getOrNull()
    }

    private val trailingDashNoiseRegex: Regex? by lazy {
        runCatching {
            Regex(
                pattern = """\s+[\-–—\|]\s*(?:official(?:\s+(?:music|lyric|lyrics|audio))?\s*(?:video|audio)?|lyrics?(?:\s+video)?|audio|remaster(?:ed)?(?:\s+\d{4})?|\d{4}\s+remaster(?:ed)?|live(?:\s+at\s+.+)?|topic)$""",
                option = RegexOption.IGNORE_CASE,
            )
        }.getOrNull()
    }

    private val topicSuffixRegex: Regex? by lazy {
        runCatching {
            Regex(
                pattern = """\s*[\-–—]\s*Topic$""",
                option = RegexOption.IGNORE_CASE,
            )
        }.getOrNull()
    }

    private val vevoSuffixRegex: Regex? by lazy {
        runCatching {
            Regex(
                pattern = """VEVO$""",
                option = RegexOption.IGNORE_CASE,
            )
        }.getOrNull()
    }

    private val multiSpaceRegex: Regex? by lazy {
        runCatching { Regex("""\s+""") }.getOrNull()
    }

    private val nonAlnumRegex: Regex? by lazy {
        runCatching { Regex("""[^a-z0-9\s]""") }.getOrNull()
    }

    fun cleanTitle(rawTitle: String): String {
        var result = rawTitle.trim()
        if (result.isEmpty()) return ""

        // Repeatedly strip bracketed and trailing noise until stable
        var previous: String
        do {
            previous = result
            result = result
                .replaceSafe(bracketedFeatRegex, " ")
                .replaceSafe(bracketedNoiseRegex, " ")
                .replaceSafe(trailingFeatRegex, "")
                .replaceSafe(trailingDashNoiseRegex, "")
                .replaceSafe(multiSpaceRegex, " ")
                .trim()
                .trimEnd('-', '–', '—', '|', ':')
                .trim()
        } while (result != previous)

        return result.ifBlank { rawTitle.trim() }
    }

    fun cleanArtist(rawArtist: String): String {
        var result = rawArtist.trim()
        if (result.isEmpty()) return ""

        result = result
            .replaceSafe(topicSuffixRegex, "")
            .replaceSafe(vevoSuffixRegex, "")
            .replaceSafe(bracketedFeatRegex, " ")
            .replaceSafe(trailingFeatRegex, "")
            .replaceSafe(multiSpaceRegex, " ")
            .trim()
            .trimEnd('-', '–', '—', '|', ',')
            .trim()

        return result.ifBlank { rawArtist.trim() }
    }

    fun cleanAlbum(rawAlbum: String): String {
        var result = rawAlbum.trim()
        if (result.isEmpty()) return ""

        result = result
            .replaceSafe(bracketedNoiseRegex, " ")
            .replaceSafe(trailingDashNoiseRegex, "")
            .replaceSafe(multiSpaceRegex, " ")
            .trim()

        return result
    }

    fun clean(title: String, artist: String, album: String = ""): CleanedTrackMetadata {
        return CleanedTrackMetadata(
            title = cleanTitle(title),
            artist = cleanArtist(artist),
            album = cleanAlbum(album),
        )
    }

    fun normalizeForKey(value: String): String {
        val decomposed = Normalizer.normalize(value.trim(), Normalizer.Form.NFD)
        val withoutDiacritics = decomposed.filter { ch ->
            Character.getType(ch) != Character.NON_SPACING_MARK.toInt()
        }
        return withoutDiacritics
            .lowercase(Locale.US)
            .replaceSafe(nonAlnumRegex, " ")
            .replaceSafe(multiSpaceRegex, " ")
            .trim()
    }

    fun buildCacheKey(title: String, artist: String, durationSec: Int): String {
        val normTitle = normalizeForKey(cleanTitle(title))
        val normArtist = normalizeForKey(cleanArtist(artist))
        val safeDuration = durationSec.coerceAtLeast(0)
        return "$normTitle|$normArtist|$safeDuration"
    }

    fun buildSongKey(title: String, artist: String, durationMs: Long): String {
        val durationSec = if (durationMs > 0L) kotlin.math.round(durationMs / 1000.0).toInt() else 0
        return buildCacheKey(title = title, artist = artist, durationSec = durationSec)
    }

    private fun String.replaceSafe(regex: Regex?, replacement: String): String {
        return if (regex != null) replace(regex, replacement) else this
    }
}
