package com.example.domain.lyrics

import java.util.Locale

/**
 * Parses Enhanced LRC (`[mm:ss.xx]<mm:ss.xx>word <mm:ss.xx>word`) and falls back to standard
 * line-level LRC via [LrcParser] when inline word tags are absent.
 *
 * All regexes are lazy, ICU-safe, and wrapped in [runCatching] so parsing can never throw on the
 * UI thread or on older Android ICU versions.
 */
object EnhancedLrcParser {

    // Matches [mm:ss], [mm:ss.x], [mm:ss.xx], [mm:ss.xxx], or [mm:ss:xx]
    private val lineTimestampRegex: Regex? by lazy {
        runCatching { Regex("""\[(\d{1,3}):(\d{2})(?:[\.:](\d{1,3}))?\]""") }.getOrNull()
    }

    // Matches <mm:ss>, <mm:ss.x>, <mm:ss.xx>, <mm:ss.xxx>, or <mm:ss:xx>
    private val wordTimestampRegex: Regex? by lazy {
        runCatching { Regex("""<(\d{1,3}):(\d{2})(?:[\.:](\d{1,3}))?>""") }.getOrNull()
    }

    // Matches [offset:+500] or [offset:-250]
    private val offsetTagRegex: Regex? by lazy {
        runCatching { Regex("""^\[offset:\s*([\+\-]?\d+)\s*\]$""", RegexOption.IGNORE_CASE) }.getOrNull()
    }

    fun parse(content: String): ParsedLyrics {
        if (content.isBlank()) {
            return ParsedLyrics(emptyList(), TimingQuality.NONE, LyricsFormat.LRC)
        }

        val lineTsRegex = lineTimestampRegex ?: return fallbackLineParse(content)
        val wordTsRegex = wordTimestampRegex ?: return fallbackLineParse(content)
        val offRegex = offsetTagRegex

        var globalOffsetMs = 0L
        var sawWordTag = false
        val parsedLines = mutableListOf<LyricLine>()

        runCatching {
            content.lineSequence().forEach { rawLine ->
                val trimmed = rawLine.trim()
                if (trimmed.isEmpty()) return@forEach

                val offsetMatch = offRegex?.matchEntire(trimmed)
                if (offsetMatch != null) {
                    globalOffsetMs = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
                    return@forEach
                }

                val lineMatches = lineTsRegex.findAll(trimmed).toList()
                if (lineMatches.isEmpty()) return@forEach

                val body = lineTsRegex.replace(trimmed, "").trim()
                if (body.isEmpty()) return@forEach

                val wordMatches = wordTsRegex.findAll(body).toList()
                if (wordMatches.isEmpty()) {
                    // Standard line without inline word tags
                    for (match in lineMatches) {
                        val timeMs = toMillis(match.groupValues[1], match.groupValues[2], match.groupValues[3])
                            ?: continue
                        parsedLines.add(LyricLine(timeMs = timeMs, text = body))
                    }
                    return@forEach
                }

                sawWordTag = true
                val segments = extractWordSegments(body, wordMatches)
                if (segments.isEmpty()) {
                    val plainText = wordTsRegex.replace(body, "").trim()
                    if (plainText.isNotEmpty()) {
                        for (match in lineMatches) {
                            val timeMs = toMillis(match.groupValues[1], match.groupValues[2], match.groupValues[3])
                                ?: continue
                            parsedLines.add(LyricLine(timeMs = timeMs, text = plainText))
                        }
                    }
                    return@forEach
                }

                // Build clean display text and word list per line timestamp
                val lineText = buildLineText(segments)
                if (lineText.isEmpty()) return@forEach

                val baseLineStartMs = lineMatches.firstNotNullOfOrNull { match ->
                    toMillis(match.groupValues[1], match.groupValues[2], match.groupValues[3])
                } ?: segments.first().startMs

                for (match in lineMatches) {
                    val lineStartMs = toMillis(match.groupValues[1], match.groupValues[2], match.groupValues[3])
                        ?: continue
                    val shiftMs = lineStartMs - baseLineStartMs
                    val shiftedWords = segments.map { word ->
                        val start = (word.startMs + shiftMs).coerceAtLeast(0L)
                        val end = (word.endMs + shiftMs).coerceAtLeast(start + 1L)
                        word.copy(startMs = start, endMs = end)
                    }
                    parsedLines.add(
                        LyricLine(
                            timeMs = lineStartMs,
                            text = lineText,
                            endTimeMs = shiftedWords.lastOrNull()?.endMs,
                            words = shiftedWords,
                        )
                    )
                }
            }
        }.onFailure {
            return fallbackLineParse(content)
        }

        if (parsedLines.isEmpty()) {
            return fallbackLineParse(content)
        }

        val adjusted = parsedLines
            .map { line ->
                if (globalOffsetMs == 0L) {
                    line
                } else {
                    val newLineTime = (line.timeMs - globalOffsetMs).coerceAtLeast(0L)
                    val newEnd = line.endTimeMs?.let { (it - globalOffsetMs).coerceAtLeast(newLineTime) }
                    val newWords = line.words.map { w ->
                        val ws = (w.startMs - globalOffsetMs).coerceAtLeast(0L)
                        val we = (w.endMs - globalOffsetMs).coerceAtLeast(ws + 1L)
                        w.copy(startMs = ws, endMs = we)
                    }
                    line.copy(timeMs = newLineTime, endTimeMs = newEnd, words = newWords)
                }
            }
            .sortedBy { it.timeMs }

        val finalLines = fillMissingWordEndTimes(adjusted)
        val hasRealWordTiming = sawWordTag && finalLines.any { it.words.isNotEmpty() }

        return ParsedLyrics(
            lines = finalLines,
            timingQuality = if (hasRealWordTiming) TimingQuality.WORD else TimingQuality.LINE,
            format = if (hasRealWordTiming) LyricsFormat.ENHANCED_LRC else LyricsFormat.LRC,
        )
    }

    /**
     * Serializes a list of [LyricLine] (with optional real [LyricLine.words]) into Enhanced LRC
     * when word timestamps exist, or standard LRC otherwise. This preserves real word timings
     * cleanly in the Room `syncedLyrics` column without losing backwards compatibility.
     */
    fun encode(lines: List<LyricLine>): String {
        if (lines.isEmpty()) return ""
        return buildString {
            lines.forEachIndexed { index, line ->
                if (index > 0) append('\n')
                append('[')
                append(formatTimestamp(line.timeMs))
                append(']')
                if (line.words.isNotEmpty()) {
                    line.words.forEachIndexed { wIdx, word ->
                        if (wIdx > 0) append(' ')
                        append('<')
                        append(formatTimestamp(word.startMs))
                        append('>')
                        append(word.text)
                    }
                    val lastEnd = line.words.last().endMs
                    if (lastEnd > line.words.last().startMs) {
                        append('<')
                        append(formatTimestamp(lastEnd))
                        append('>')
                    }
                } else {
                    append(line.text)
                }
            }
        }
    }

    fun containsEnhancedWordTags(content: String): Boolean {
        if (content.isBlank()) return false
        return wordTimestampRegex?.containsMatchIn(content) == true
    }

    private fun extractWordSegments(
        body: String,
        matches: List<MatchResult>,
    ): List<LyricWord> {
        val rawTokens = mutableListOf<Pair<Long, String>>()
        for (i in matches.indices) {
            val match = matches[i]
            val startMs = toMillis(match.groupValues[1], match.groupValues[2], match.groupValues[3])
                ?: continue
            val textStart = match.range.last + 1
            val textEnd = if (i + 1 < matches.size) matches[i + 1].range.first else body.length
            val tokenText = body.substring(textStart, textEnd).trim()
            if (tokenText.isEmpty()) {
                // Closing timestamp marker like <00:15.20> with no text
                rawTokens.add(startMs to "")
            } else {
                rawTokens.add(startMs to tokenText)
            }
        }
        if (rawTokens.isEmpty()) return emptyList()

        val words = mutableListOf<LyricWord>()
        for (i in rawTokens.indices) {
            val (startMs, text) = rawTokens[i]
            if (text.isEmpty()) continue
            val nextStartMs = rawTokens.getOrNull(i + 1)?.first
            val endMs = if (nextStartMs != null && nextStartMs > startMs) {
                nextStartMs
            } else {
                startMs + DEFAULT_LAST_WORD_DURATION_MS
            }
            words.add(LyricWord(text = text, startMs = startMs, endMs = endMs))
        }
        return words.sortedBy { it.startMs }
    }

    private fun fillMissingWordEndTimes(lines: List<LyricLine>): List<LyricLine> {
        if (lines.isEmpty()) return lines
        return lines.mapIndexed { idx, line ->
            if (line.words.isEmpty()) return@mapIndexed line
            val nextLineStart = lines.getOrNull(idx + 1)?.timeMs
            val updatedWords = line.words.mapIndexed { wIdx, word ->
                val nextWordStart = line.words.getOrNull(wIdx + 1)?.startMs
                val safeStart = word.startMs.coerceAtLeast(0L)
                val targetEnd = when {
                    word.endMs > safeStart -> {
                        if (nextWordStart != null && nextWordStart > safeStart) {
                            word.endMs.coerceAtMost(nextWordStart)
                        } else {
                            word.endMs
                        }
                    }
                    nextWordStart != null && nextWordStart > safeStart -> nextWordStart
                    nextLineStart != null && nextLineStart > safeStart -> nextLineStart
                    else -> safeStart + DEFAULT_LAST_WORD_DURATION_MS
                }
                word.copy(startMs = safeStart, endMs = targetEnd.coerceAtLeast(safeStart + 1L))
            }
            line.copy(
                words = updatedWords,
                endTimeMs = line.endTimeMs?.coerceAtLeast(updatedWords.last().endMs)
                    ?: updatedWords.last().endMs,
            )
        }
    }

    private fun buildLineText(words: List<LyricWord>): String {
        return words.joinToString(" ") { it.text }.trim()
    }

    private fun toMillis(minutesRaw: String, secondsRaw: String, fractionRaw: String): Long? {
        val minutes = minutesRaw.toLongOrNull() ?: return null
        val seconds = secondsRaw.toLongOrNull() ?: return null
        if (seconds >= 60L || minutes < 0L) return null
        val fractionMs = when (fractionRaw.length) {
            0 -> 0L
            1 -> (fractionRaw.toLongOrNull() ?: 0L) * 100L
            2 -> (fractionRaw.toLongOrNull() ?: 0L) * 10L
            else -> fractionRaw.take(3).toLongOrNull() ?: 0L
        }
        return (minutes * 60_000L) + (seconds * 1_000L) + fractionMs
    }

    private fun formatTimestamp(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val totalSeconds = clamped / 1_000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        val millis = clamped % 1_000L
        return String.format(Locale.US, "%02d:%02d.%03d", minutes, seconds, millis)
    }

    private fun fallbackLineParse(content: String): ParsedLyrics {
        val lines = LrcParser.parse(content)
        return ParsedLyrics(
            lines = lines,
            timingQuality = if (lines.isNotEmpty()) TimingQuality.LINE else TimingQuality.NONE,
            format = LyricsFormat.LRC,
        )
    }

    private const val DEFAULT_LAST_WORD_DURATION_MS = 450L
}
