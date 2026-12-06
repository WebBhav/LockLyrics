package com.example.domain.sync

import com.example.domain.lyrics.LyricLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LyricLineNavigatorTest {

    private val lines = listOf(
        LyricLine(2_000L, "First line"),
        LyricLine(10_000L, "Second line"),
        LyricLine(18_500L, "Third line"),
        LyricLine(25_000L, "Fourth line"),
    )

    @Test
    fun `returns null for empty lyrics list`() {
        assertNull(LyricLineNavigator.previousLineSeekTargetMs(emptyList(), 0, 0))
        assertNull(LyricLineNavigator.nextLineSeekTargetMs(emptyList(), -1, 0))
    }

    @Test
    fun `selects previous lyric line timestamp adjusted by per-song offset`() {
        // At line 2 (18500ms), previous line is line 1 (10000ms)
        assertEquals(10_000L, LyricLineNavigator.previousLineSeekTargetMs(lines, currentIndex = 2, songOffsetMs = 0))
        // Positive offset (+400ms): player position needs to be 10000 - 400 = 9600ms
        assertEquals(9_600L, LyricLineNavigator.previousLineSeekTargetMs(lines, currentIndex = 2, songOffsetMs = 400))
        // Negative offset (-500ms): player position needs to be 10000 - (-500) = 10500ms
        assertEquals(10_500L, LyricLineNavigator.previousLineSeekTargetMs(lines, currentIndex = 2, songOffsetMs = -500))
    }

    @Test
    fun `previous line at index 0 restarts line 0 and clamps negative targets to 0`() {
        assertEquals(2_000L, LyricLineNavigator.previousLineSeekTargetMs(lines, currentIndex = 0, songOffsetMs = 0))
        // Line 0 is 2000ms, offset +3000ms -> 2000 - 3000 = -1000 -> clamped to 0ms
        assertEquals(0L, LyricLineNavigator.previousLineSeekTargetMs(lines, currentIndex = 0, songOffsetMs = 3_000))
        // Before first line (-1) has no previous line
        assertNull(LyricLineNavigator.previousLineSeekTargetMs(lines, currentIndex = -1, songOffsetMs = 0))
    }

    @Test
    fun `selects next lyric line timestamp adjusted by per-song offset`() {
        // Before first line (-1) jumps to line 0 (2000ms)
        assertEquals(2_000L, LyricLineNavigator.nextLineSeekTargetMs(lines, currentIndex = -1, songOffsetMs = 0))
        // Line 0 -> line 1 (10000ms) with +250ms offset -> 9750ms
        assertEquals(9_750L, LyricLineNavigator.nextLineSeekTargetMs(lines, currentIndex = 0, songOffsetMs = 250))
        // Line 2 -> line 3 (25000ms) with -1000ms offset -> 26000ms
        assertEquals(26_000L, LyricLineNavigator.nextLineSeekTargetMs(lines, currentIndex = 2, songOffsetMs = -1_000))
    }

    @Test
    fun `next line at final line returns null`() {
        assertNull(LyricLineNavigator.nextLineSeekTargetMs(lines, currentIndex = lines.lastIndex, songOffsetMs = 0))
        assertNull(LyricLineNavigator.nextLineSeekTargetMs(lines, currentIndex = lines.size + 5, songOffsetMs = 0))
    }
}
