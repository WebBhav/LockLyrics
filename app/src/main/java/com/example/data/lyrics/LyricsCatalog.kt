package com.example.data.lyrics

import com.example.domain.lyrics.TimingQuality

object LyricsProviderIds {
    const val LRCLIB = "lrclib"
    const val LYRICSPLUS = "lyricsplus"
    const val LRCMUX = "lrcmux"
    const val LRC_RED = "lrc_red"
    const val BINI_LYRICS = "binilyrics"
    const val BETTER_LYRICS = "betterlyrics"
    const val PORTATO = "portato"
    const val UNISON = "unison"
}

data class ProviderDescriptor(
    val id: String,
    val displayName: String,
    val expectedTiming: TimingQuality,
    val timingBadge: String,
    val catalogueNote: String,
    val attributionNote: String,
    val attributionUrl: String = "",
    val isAvailable: Boolean,
    val unavailableReason: String = "",
    val defaultEnabled: Boolean = isAvailable,
)

/**
 * Honest catalog of lyric providers investigated for LockLyrics.
 * Active providers use verified public endpoints without bypassing access controls.
 * Portato and Unison remain listed separately with exact explanations.
 */
object LyricsCatalog {

    val defaultOrderIds: List<String> = listOf(
        LyricsProviderIds.LYRICSPLUS,
        LyricsProviderIds.LRC_RED,
        LyricsProviderIds.BETTER_LYRICS,
        LyricsProviderIds.BINI_LYRICS,
        LyricsProviderIds.LRCLIB,
        LyricsProviderIds.LRCMUX,
    )

    val defaultEnabledIds: Set<String> = setOf(
        LyricsProviderIds.LYRICSPLUS,
        LyricsProviderIds.LRC_RED,
        LyricsProviderIds.BETTER_LYRICS,
        LyricsProviderIds.BINI_LYRICS,
        LyricsProviderIds.LRCLIB,
        LyricsProviderIds.LRCMUX,
    )

    val allDescriptors: List<ProviderDescriptor> = listOf(
        ProviderDescriptor(
            id = LyricsProviderIds.LYRICSPLUS,
            displayName = "LyricsPlus",
            expectedTiming = TimingQuality.WORD,
            timingBadge = "Word / Line",
            catalogueNote = "Public community mirrors (best-effort, no SLA; may rate-limit or return challenges).",
            attributionNote = "LyricsPlus protocol (Apache-2.0, github.com/ibratabian17/LyricsPlus).",
            attributionUrl = "https://github.com/ibratabian17/LyricsPlus",
            isAvailable = true,
        ),
        ProviderDescriptor(
            id = LyricsProviderIds.LRC_RED,
            displayName = "lrc.red",
            expectedTiming = TimingQuality.WORD,
            timingBadge = "TTML (Word / Line)",
            catalogueNote = "Direct ISRC lookup when available, otherwise conservative title/artist search via search.json. Attribution required.",
            attributionNote = "lrc.red (https://lrc.red).",
            attributionUrl = "https://lrc.red",
            isAvailable = true,
        ),
        ProviderDescriptor(
            id = LyricsProviderIds.BETTER_LYRICS,
            displayName = "BetterLyrics",
            expectedTiming = TimingQuality.WORD,
            timingBadge = "TTML (Public Cache)",
            catalogueNote = "Uses public cached /getLyrics hits without an API key. Uncached tracks return 401 and fall back to the next source.",
            attributionNote = "BetterLyrics (https://docs.betterlyrics.org/).",
            attributionUrl = "https://docs.betterlyrics.org/",
            isAvailable = true,
        ),
        ProviderDescriptor(
            id = LyricsProviderIds.BINI_LYRICS,
            displayName = "BiniLyrics",
            expectedTiming = TimingQuality.WORD,
            timingBadge = "TTML (lrc.red compat.)",
            catalogueNote = "Compatible lookup (lyrics-api.binimum.org); currently redirects to lrc.red and shares its catalogue. Deduplicated with lrc.red.",
            attributionNote = "BiniLyrics / lrc.red (https://lrc.red).",
            attributionUrl = "https://lrc.red",
            isAvailable = true,
        ),
        ProviderDescriptor(
            id = LyricsProviderIds.LRCLIB,
            displayName = "LRCLIB",
            expectedTiming = TimingQuality.LINE,
            timingBadge = "Line / Plain",
            catalogueNote = "Community-maintained open database (lrclib.net). No word-level timestamps by default.",
            attributionNote = "LRCLIB (https://lrclib.net/docs).",
            attributionUrl = "https://lrclib.net",
            isAvailable = true,
        ),
        ProviderDescriptor(
            id = LyricsProviderIds.LRCMUX,
            displayName = "LRCMux",
            expectedTiming = TimingQuality.WORD,
            timingBadge = "Enhanced / Line",
            catalogueNote = "Aggregator overlapping LRCLIB and other public sources; emits word tags when upstream provides them.",
            attributionNote = "LRCMux (https://lrcmux.dev/docs).",
            attributionUrl = "https://lrcmux.dev",
            isAvailable = true,
        ),
        ProviderDescriptor(
            id = LyricsProviderIds.PORTATO,
            displayName = "BetterLyrics Portato",
            expectedTiming = TimingQuality.WORD,
            timingBadge = "QRC (upstream tier)",
            catalogueNote = "Upstream word-sync tier behind BetterLyrics' authorized backend; not a separate public unauthenticated endpoint.",
            attributionNote = "https://docs.betterlyrics.org/",
            attributionUrl = "https://docs.betterlyrics.org/",
            isAvailable = false,
            unavailableReason = "Unavailable separately: no independent public unauthenticated Portato endpoint verified. Use BetterLyrics above for public cached TTML hits.",
        ),
        ProviderDescriptor(
            id = LyricsProviderIds.UNISON,
            displayName = "Unison",
            expectedTiming = TimingQuality.WORD,
            timingBadge = "YouTube ID",
            catalogueNote = "Requires YouTube videoId (?v=...) and an OSI-approved open-source app license plus curator links.",
            attributionNote = "unison.betterlyrics.org (Unison Community License).",
            attributionUrl = "https://unison.betterlyrics.org",
            isAvailable = false,
            unavailableReason = "Unavailable: MediaSession lacks YouTube videoId and repo has no OSI-approved LICENSE file.",
        ),
    )

    val availableDescriptors: List<ProviderDescriptor>
        get() = allDescriptors.filter { it.isAvailable }

    val unavailableDescriptors: List<ProviderDescriptor>
        get() = allDescriptors.filterNot { it.isAvailable }

    fun descriptorFor(idOrName: String): ProviderDescriptor? {
        return allDescriptors.firstOrNull {
            it.id.equals(idOrName, ignoreCase = true) ||
                it.displayName.equals(idOrName, ignoreCase = true)
        }
    }

    /**
     * Resolves required attribution (label + URL) for a stored `sourceName`.
     * Any BiniLyrics result served from lrc.red receives lrc.red attribution.
     */
    fun attributionForSourceName(sourceName: String): Pair<String, String>? {
        val lower = sourceName.lowercase()
        return when {
            lower.contains("lrc.red") -> "lrc.red" to "https://lrc.red"
            lower.contains("binilyrics") -> "lrc.red" to "https://lrc.red"
            lower.contains("betterlyrics") -> "BetterLyrics" to "https://docs.betterlyrics.org/"
            lower.contains("lrclib") -> "LRCLIB" to "https://lrclib.net"
            lower.contains("lrcmux") -> "LRCMux" to "https://lrcmux.dev"
            lower.contains("lyricsplus") -> "LyricsPlus" to "https://github.com/ibratabian17/LyricsPlus"
            else -> null
        }
    }

    fun normalizeOrder(storedOrder: List<String>): List<String> {
        val validAvailable = availableDescriptors.map { it.id }.toSet()
        val seen = linkedSetOf<String>()
        storedOrder.forEach { id ->
            if (id in validAvailable) seen.add(id)
        }
        defaultOrderIds.forEach { id ->
            if (id in validAvailable) seen.add(id)
        }
        return seen.toList()
    }
}
