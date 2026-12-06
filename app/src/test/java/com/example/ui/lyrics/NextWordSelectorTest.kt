package com.example.ui.lyrics

import com.example.domain.lyrics.LyricLine
import com.example.domain.lyrics.LyricSanitizer
import com.example.domain.sync.WordTimingDistributor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NextWordSelectorTest {

    private fun timedWordsForLine(
        lines: List<LyricLine>,
        lineIndex: Int,
        trackDurationMs: Long = 180_000L,
    ) = WordTimingDistributor.distributeWords(
        lineText = lines[lineIndex].text,
        lineStartMs = lines[lineIndex].timeMs,
        lineEndMs = WordTimingDistributor.computeLineEndMs(
            lineText = lines[lineIndex].text,
            lineStartMs = lines[lineIndex].timeMs,
            nextLineStartMs = lines.getOrNull(lineIndex + 1)?.timeMs,
            trackDurationMs = trackDurationMs,
        ),
    )

    @Test
    fun `middle of a line selects the next cleaned word in the same line`() {
        val cleanedText = LyricSanitizer.clean("(Hold on, tight!) ♪")!!
        val lines = listOf(
            LyricLine(10_000L, cleanedText),
            LyricLine(14_000L, "Here we go"),
        )
        val timedWords = timedWordsForLine(lines, 0)

        assertEquals(
            WordSlot(lineIndex = 0, wordIndex = 1, text = "on,"),
            selectNextWord(lines, activeLineIndex = 0, activeTimedWords = timedWords, activeWordIndex = 0),
        )
        assertEquals(
            WordSlot(lineIndex = 0, wordIndex = 2, text = "tight!"),
            selectNextWord(lines, activeLineIndex = 0, activeTimedWords = timedWords, activeWordIndex = 1),
        )
    }

    @Test
    fun `last word of a line selects the first cleaned word of the next lyric line`() {
        val lines = listOf(
            LyricLine(10_000L, "Hold on tight"),
            LyricLine(14_500L, "Dancing in the dark"),
        )
        val timedWords = timedWordsForLine(lines, 0)

        assertEquals(
            WordSlot(lineIndex = 1, wordIndex = 0, text = "Dancing"),
            selectNextWord(lines, activeLineIndex = 0, activeTimedWords = timedWords, activeWordIndex = 2),
        )
    }

    @Test
    fun `last word of the last line of the song returns null`() {
        val lines = listOf(
            LyricLine(10_000L, "Hold on tight"),
            LyricLine(14_500L, "Good night"),
        )
        val timedWords = timedWordsForLine(lines, 1)

        // First word of last line still previews its own second word
        assertEquals(
            WordSlot(lineIndex = 1, wordIndex = 1, text = "night"),
            selectNextWord(lines, activeLineIndex = 1, activeTimedWords = timedWords, activeWordIndex = 0),
        )
        // Final word of song has no next word
        assertNull(
            selectNextWord(lines, activeLineIndex = 1, activeTimedWords = timedWords, activeWordIndex = 1),
        )
    }

    @Test
    fun `instrumental gap before next line returns null on last word of current line`() {
        val lines = listOf(
            LyricLine(10_000L, "Hold on tight"),
            LyricLine(35_000L, "Back after the solo"), // 25 s gap > 10 s instrumental threshold
        )
        val timedWords = timedWordsForLine(lines, 0)

        // Still inside line 0: next word within line 0 is shown normally
        assertEquals(
            WordSlot(lineIndex = 0, wordIndex = 2, text = "tight"),
            selectNextWord(lines, activeLineIndex = 0, activeTimedWords = timedWords, activeWordIndex = 1),
        )
        // Last word before the instrumental gap: show nothing in the next-word slot
        assertNull(
            selectNextWord(lines, activeLineIndex = 0, activeTimedWords = timedWords, activeWordIndex = 2),
        )
    }

    @Test
    fun `explicit instrumental marker line next returns null on last word of current line`() {
        val lines = listOf(
            LyricLine(10_000L, "Hold on tight"),
            LyricLine(14_000L, "♪"),
            LyricLine(20_000L, "Back again"),
        )
        val timedWords = timedWordsForLine(lines, 0)

        assertNull(
            selectNextWord(lines, activeLineIndex = 0, activeTimedWords = timedWords, activeWordIndex = 2),
        )
    }

    @Test
    fun `inactive line or out of bounds word index returns null`() {
        val lines = listOf(LyricLine(10_000L, "Hello world"))
        val timedWords = timedWordsForLine(lines, 0)

        assertNull(selectNextWord(lines, activeLineIndex = -1, activeTimedWords = timedWords, activeWordIndex = 0))
        assertNull(selectNextWord(lines, activeLineIndex = 0, activeTimedWords = timedWords, activeWordIndex = -1))
        assertNull(selectNextWord(emptyList(), activeLineIndex = 0, activeTimedWords = emptyList(), activeWordIndex = 0))
    }
}
