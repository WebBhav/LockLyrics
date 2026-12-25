package com.example.domain.lyrics

enum class TimingQuality(val rank: Int, val label: String) {
    NONE(0, "NONE"),
    PLAIN(1, "PLAIN"),
    LINE(2, "LINE"),
    WORD(3, "WORD");

    companion object {
        fun fromStored(value: String?): TimingQuality {
            return entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: LINE
        }
    }
}

enum class LyricsFormat(val label: String) {
    PLAIN("Plain"),
    LRC("LRC"),
    ENHANCED_LRC("Enhanced LRC"),
    TTML("TTML");

    companion object {
        fun fromStored(value: String?): LyricsFormat {
            return entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: LRC
        }
    }
}

data class LyricWord(
    val text: String,
    val startMs: Long,
    val endMs: Long,
) {
    val durationMs: Long
        get() = (endMs - startMs).coerceAtLeast(0L)
}

data class ParsedLyrics(
    val lines: List<LyricLine>,
    val timingQuality: TimingQuality,
    val format: LyricsFormat,
)
