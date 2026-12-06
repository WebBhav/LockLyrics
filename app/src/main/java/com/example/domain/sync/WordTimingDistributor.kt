package com.example.domain.sync

import kotlin.math.roundToLong

data class TimedWord(
    val index: Int,
    val text: String,
    val startMs: Long,
    val endMs: Long,
) {
    val durationMs: Long
        get() = (endMs - startMs).coerceAtLeast(0L)
}

object WordTimingDistributor {

    private val whitespaceRegex: Regex? by lazy {
        runCatching { Regex("""\s+""") }.getOrNull()
    }

    private const val WEIGHT_TERMINAL_PUNCTUATION = 2.5
    private const val WEIGHT_PAUSE_PUNCTUATION = 1.5
    private const val WEIGHT_OTHER_PUNCTUATION = 0.5

    /** Gaps longer than this between two consecutive lyric lines indicate an instrumental break. */
    const val INSTRUMENTAL_GAP_THRESHOLD_MS = 10_000L
    private const val MS_PER_WEIGHT_UNIT = 185L
    private const val MIN_VOCAL_SPAN_MS = 2_400L
    private const val MAX_VOCAL_SPAN_MS = 8_500L

    /**
     * Checks whether [lineText] is blank, purely non-alphanumeric symbols/notes, or a standalone
     * instrumental marker ("instrumental", "music", "interlude") using a simple character scan
     * rather than a complex regex.
     */
    fun isInstrumentalLine(lineText: String): Boolean {
        val trimmed = lineText.trim()
        if (trimmed.isEmpty()) return true
        val lettersAndDigits = buildString(trimmed.length) {
            var i = 0
            while (i < trimmed.length) {
                val cp = trimmed.codePointAt(i)
                val count = Character.charCount(cp)
                i += count
                if (Character.isLetterOrDigit(cp)) {
                    appendCodePoint(cp)
                }
            }
        }
        return lettersAndDigits.isEmpty() ||
            lettersAndDigits.equals("instrumental", ignoreCase = true) ||
            lettersAndDigits.equals("music", ignoreCase = true) ||
            lettersAndDigits.equals("interlude", ignoreCase = true)
    }

    /**
     * Computes a word's relative timing weight from its character count plus a small pause
     * weight for trailing/embedded punctuation.
     */
    fun wordWeight(word: String): Double {
        if (word.isBlank()) return 0.0
        var charCount = 0
        var punctuationWeight = 0.0

        for (ch in word) {
            when {
                ch.isLetterOrDigit() -> charCount++
                ch == '.' || ch == '!' || ch == '?' || ch == '…' || ch == ';' || ch == ':' -> {
                    punctuationWeight += WEIGHT_TERMINAL_PUNCTUATION
                }
                ch == ',' || ch == '—' || ch == '–' -> {
                    punctuationWeight += WEIGHT_PAUSE_PUNCTUATION
                }
                !ch.isWhitespace() && ch != '\'' && ch != '’' -> {
                    punctuationWeight += WEIGHT_OTHER_PUNCTUATION
                }
            }
        }

        val base = charCount.coerceAtLeast(1).toDouble()
        return base + punctuationWeight
    }

    /**
     * Determines the active end timestamp for a line. Uses [nextLineStartMs] directly for normal
     * spacing, and caps excessively long gaps so instrumental interludes fade out cleanly.
     */
    fun computeLineEndMs(
        lineText: String,
        lineStartMs: Long,
        nextLineStartMs: Long?,
        trackDurationMs: Long = 0L,
    ): Long {
        val estimatedSpan = estimateVocalSpanMs(lineText)

        if (nextLineStartMs != null && nextLineStartMs > lineStartMs) {
            val rawGap = nextLineStartMs - lineStartMs
            return if (rawGap > INSTRUMENTAL_GAP_THRESHOLD_MS) {
                lineStartMs + estimatedSpan.coerceAtMost(rawGap)
            } else {
                nextLineStartMs
            }
        }

        val fallbackEnd = lineStartMs + estimatedSpan
        return if (trackDurationMs > lineStartMs) {
            fallbackEnd.coerceAtMost(trackDurationMs)
        } else {
            fallbackEnd
        }
    }

    /**
     * Splits [lineText] into words and distributes `[lineStartMs, lineEndMs]` across them
     * proportionally to each word's character + punctuation weight.
     */
    fun distributeWords(
        lineText: String,
        lineStartMs: Long,
        lineEndMs: Long,
    ): List<TimedWord> {
        if (isInstrumentalLine(lineText) || lineEndMs <= lineStartMs) return emptyList()

        val tokens = splitTokens(lineText)
        if (tokens.isEmpty()) return emptyList()

        val totalDurationMs = lineEndMs - lineStartMs
        if (tokens.size == 1) {
            return listOf(
                TimedWord(
                    index = 0,
                    text = tokens[0],
                    startMs = lineStartMs,
                    endMs = lineEndMs,
                )
            )
        }

        val weights = tokens.map { wordWeight(it) }
        val totalWeight = weights.sum().coerceAtLeast(1.0)

        val result = ArrayList<TimedWord>(tokens.size)
        var cumulativeWeight = 0.0
        var cursorMs = lineStartMs

        for (i in tokens.indices) {
            cumulativeWeight += weights[i]
            val targetEndMs = if (i == tokens.lastIndex) {
                lineEndMs
            } else {
                val proportion = cumulativeWeight / totalWeight
                (lineStartMs + (totalDurationMs * proportion).roundToLong())
                    .coerceIn(cursorMs + 1L, lineEndMs - (tokens.lastIndex - i))
            }

            result.add(
                TimedWord(
                    index = i,
                    text = tokens[i],
                    startMs = cursorMs,
                    endMs = targetEndMs,
                )
            )
            cursorMs = targetEndMs
        }

        return result
    }

    /**
     * Binary-searches [words] for the word active at [positionMs].
     * Returns `-1` before the first word starts or once the final word has finished.
     */
    fun findActiveWordIndex(
        words: List<TimedWord>,
        positionMs: Long,
    ): Int {
        if (words.isEmpty()) return -1
        if (positionMs < words.first().startMs || positionMs >= words.last().endMs) return -1

        var low = 0
        var high = words.lastIndex
        var result = -1

        while (low <= high) {
            val mid = (low + high) ushr 1
            val word = words[mid]
            if (positionMs < word.startMs) {
                high = mid - 1
            } else if (positionMs >= word.endMs) {
                low = mid + 1
            } else {
                result = mid
                break
            }
        }
        return result
    }

    private fun splitTokens(lineText: String): List<String> {
        val trimmed = lineText.trim()
        if (trimmed.isEmpty()) return emptyList()
        val regex = whitespaceRegex
        val raw = if (regex != null) trimmed.split(regex) else trimmed.split(' ', '\t', '\n', '\r')
        return raw.filter { it.isNotBlank() }
    }

    private fun estimateVocalSpanMs(lineText: String): Long {
        val tokens = splitTokens(lineText)
        val totalWeight = tokens.sumOf { wordWeight(it) }
        return (totalWeight * MS_PER_WEIGHT_UNIT)
            .roundToLong()
            .coerceIn(MIN_VOCAL_SPAN_MS, MAX_VOCAL_SPAN_MS)
    }
}
