package com.example.domain.lyrics

import java.text.Normalizer
import java.util.Locale

data class CleanedTrackMetadata(
    val title: String,
    val artist: String,
    val album: String,
)

object TitleCleaner {

    private val bracketedNoiseRegex = Regex(
        pattern = """[\(\[\{]\s*(?:official(?:\s+(?:music|lyric|lyrics|audio|hd|4k|visualizer))?\s*(?:video|audio|visualizer|mv)?|lyrics?(?:\s+video)?|audio|hd|4k|hq|visualizer|music\s+video|mv|remaster(?:ed)?(?:\s+\d{4})?|\d{4}\s+remaster(?:ed)?|deluxe(?:\s+edition)?|explicit|clean|radio\s+edit|single\s+version|album\s+version|original\s+mix|bonus\s+track|live(?:\s+at\s+[^\)\]\}]*)?)\s*[\)\]\}]""",
        option = RegexOption.IGNORE_CASE,
    )

    private val bracketedFeatRegex = Regex(
        pattern = """[\(\[\{]\s*(?:feat\.?|ft\.?|featuring)\s+[^\)\]\}]*[\)\]\}]""",
        option = RegexOption.IGNORE_CASE,
    )

    private val trailingFeatRegex = Regex(
        pattern = """(?:\s+[-–—|]?\s*|\s+)(?:feat\.?|ft\.?|featuring)\s+.+$""",
        option = RegexOption.IGNORE_CASE,
    )

    private val trailingDashNoiseRegex = Regex(
        pattern = """\s+[-–—|]\s*(?:official(?:\s+(?:music|lyric|lyrics|audio))?\s*(?:video|audio)?|lyrics?(?:\s+video)?|audio|remaster(?:ed)?(?:\s+\d{4})?|\d{4}\s+remaster(?:ed)?|live(?:\s+at\s+.+)?|topic)$""",
        option = RegexOption.IGNORE_CASE,
    )

    private val topicSuffixRegex = Regex(
        pattern = """\s*[-–—]\s*Topic$""",
        option = RegexOption.IGNORE_CASE,
    )

    private val vevoSuffixRegex = Regex(
        pattern = """VEVO$""",
        option = RegexOption.IGNORE_CASE,
    )

    private val multiSpaceRegex = Regex("""\s+""")
    private val nonAlnumRegex = Regex("""[^a-z0-9\s]""")

    fun cleanTitle(rawTitle: String): String {
        var result = rawTitle.trim()
        if (result.isEmpty()) return ""

        // Repeatedly strip bracketed and trailing noise until stable
        var previous: String
        do {
            previous = result
            result = result
                .replace(bracketedFeatRegex, " ")
                .replace(bracketedNoiseRegex, " ")
                .replace(trailingFeatRegex, "")
                .replace(trailingDashNoiseRegex, "")
                .replace(multiSpaceRegex, " ")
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
            .replace(topicSuffixRegex, "")
            .replace(vevoSuffixRegex, "")
            .replace(bracketedFeatRegex, " ")
            .replace(trailingFeatRegex, "")
            .replace(multiSpaceRegex, " ")
            .trim()
            .trimEnd('-', '–', '—', '|', ',')
            .trim()

        return result.ifBlank { rawArtist.trim() }
    }

    fun cleanAlbum(rawAlbum: String): String {
        var result = rawAlbum.trim()
        if (result.isEmpty()) return ""

        result = result
            .replace(bracketedNoiseRegex, " ")
            .replace(trailingDashNoiseRegex, "")
            .replace(multiSpaceRegex, " ")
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
        val withoutDiacritics = decomposed.replace(Regex("""\p{InCombiningDiacriticalMarks}+"""), "")
        return withoutDiacritics
            .lowercase(Locale.US)
            .replace(nonAlnumRegex, " ")
            .replace(multiSpaceRegex, " ")
            .trim()
    }

    fun buildCacheKey(title: String, artist: String, durationSec: Int): String {
        val normTitle = normalizeForKey(cleanTitle(title))
        val normArtist = normalizeForKey(cleanArtist(artist))
        val safeDuration = durationSec.coerceAtLeast(0)
        return "$normTitle|$normArtist|$safeDuration"
    }
}
