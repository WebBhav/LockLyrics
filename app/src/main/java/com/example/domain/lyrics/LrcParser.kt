package com.example.domain.lyrics

data class LyricLine(
    val timeMs: Long,
    val text: String,
    val endTimeMs: Long? = null,
    val words: List<LyricWord> = emptyList(),
) {
    val hasWordTiming: Boolean
        get() = words.isNotEmpty()
}

object LrcParser {

    // Matches [mm:ss], [mm:ss.x], [mm:ss.xx], [mm:ss.xxx], or [mm:ss:xx]
    private val timestampRegex: Regex? by lazy {
        runCatching { Regex("""\[(\d{1,3}):(\d{2})(?:[\.:](\d{1,3}))?\]""") }.getOrNull()
    }

    // Matches [offset:+500] or [offset:-250]
    private val offsetTagRegex: Regex? by lazy {
        runCatching { Regex("""^\[offset:\s*([\+\-]?\d+)\s*\]$""", RegexOption.IGNORE_CASE) }.getOrNull()
    }

    /**
     * Parses an LRC string into a time-sorted list of [LyricLine] entries.
     * Supports 2-digit centiseconds, 3-digit milliseconds, multiple timestamps per line,
     * and optional [offset:ms] metadata tags.
     */
    fun parse(lrcContent: String): List<LyricLine> {
        if (lrcContent.isBlank()) return emptyList()
        val tsRegex = timestampRegex ?: return emptyList()
        val offRegex = offsetTagRegex

        val rawEntries = mutableListOf<LyricLine>()
        var globalOffsetMs = 0L

        lrcContent.lineSequence().forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) return@forEach

            val offsetMatch = offRegex?.matchEntire(trimmed)
            if (offsetMatch != null) {
                globalOffsetMs = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
                return@forEach
            }

            val matches = tsRegex.findAll(trimmed).toList()
            if (matches.isEmpty()) return@forEach

            val lyricText = tsRegex.replace(trimmed, "").trim()
            if (lyricText.isEmpty()) return@forEach

            for (match in matches) {
                val minutes = match.groupValues[1].toLongOrNull() ?: continue
                val seconds = match.groupValues[2].toLongOrNull() ?: continue
                if (seconds >= 60L) continue

                val fractionRaw = match.groupValues[3]
                val fractionMs = when (fractionRaw.length) {
                    0 -> 0L
                    1 -> (fractionRaw.toLongOrNull() ?: 0L) * 100L
                    2 -> (fractionRaw.toLongOrNull() ?: 0L) * 10L
                    else -> fractionRaw.take(3).toLongOrNull() ?: 0L
                }

                val timeMs = (minutes * 60_000L) + (seconds * 1_000L) + fractionMs
                rawEntries.add(LyricLine(timeMs = timeMs, text = lyricText))
            }
        }

        if (rawEntries.isEmpty()) return emptyList()

        return rawEntries
            .map { line ->
                if (globalOffsetMs == 0L) {
                    line
                } else {
                    line.copy(timeMs = (line.timeMs - globalOffsetMs).coerceAtLeast(0L))
                }
            }
            .sortedBy { it.timeMs }
    }
}
