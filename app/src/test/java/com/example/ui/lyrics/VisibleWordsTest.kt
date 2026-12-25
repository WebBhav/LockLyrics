package com.example.ui.lyrics

import com.example.domain.lyrics.LyricLine
import com.example.domain.lyrics.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VisibleWordsTest {

    @Test
    fun `middle of a line returns current word and upcoming words in order`() {
        val lines = listOf(
            LyricLine(10_000L, "Hold on tight right now"),
            LyricLine(14_000L, "Next line begins"),
        )
        val timeline = buildWordTimeline(lines, trackDurationMs = 180_000L)

        val visible = visibleWords(
            currentIndex = 1, // "on"
            upcomingCount = 3,
            wordTimeline = timeline,
        )

        assertEquals(listOf("on", "tight", "right", "now"), visible.map { it.text })
    }

    @Test
    fun `crossing into the next line continues seamlessly across line boundaries`() {
        val lines = listOf(
            LyricLine(10_000L, "Hold on tight"),
            LyricLine(13_500L, "Dancing in the dark"),
        )
        val timeline = buildWordTimeline(lines, trackDurationMs = 180_000L)

        val visible = visibleWords(
            currentIndex = 2, // "tight" (last word of line 0)
            upcomingCount = 3,
            wordTimeline = timeline,
        )

        assertEquals(listOf("tight", "Dancing", "in", "the"), visible.map { it.text })
        assertEquals(0, visible[0].lineIndex)
        assertEquals(1, visible[1].lineIndex)
        assertEquals(1, visible[2].lineIndex)
        assertEquals(1, visible[3].lineIndex)
    }

    @Test
    fun `end of song returns only the final word`() {
        val lines = listOf(
            LyricLine(10_000L, "Hold on"),
            LyricLine(13_000L, "Good night"),
        )
        val timeline = buildWordTimeline(lines, trackDurationMs = 180_000L)
        val lastIndex = timeline.lastIndex

        val visible = visibleWords(
            currentIndex = lastIndex,
            upcomingCount = 4,
            wordTimeline = timeline,
        )

        assertEquals(listOf("night"), visible.map { it.text })
    }

    @Test
    fun `instrumental gap greater than 4 seconds stops upcoming words before the gap`() {
        val timeline = listOf(
            TimelineWord(globalIndex = 0, lineIndex = 0, wordIndex = 0, text = "Hold", startMs = 10_000L, endMs = 11_000L),
            TimelineWord(globalIndex = 1, lineIndex = 0, wordIndex = 1, text = "on", startMs = 11_000L, endMs = 12_000L),
            // 5000 ms gap > 4000 ms UPCOMING_MAX_GAP_MS
            TimelineWord(globalIndex = 2, lineIndex = 1, wordIndex = 0, text = "After", startMs = 17_000L, endMs = 18_000L),
            TimelineWord(globalIndex = 3, lineIndex = 1, wordIndex = 1, text = "solo", startMs = 18_000L, endMs = 19_000L),
        )

        val visibleFromHold = visibleWords(
            currentIndex = 0,
            upcomingCount = 4,
            wordTimeline = timeline,
            maxGapMs = UPCOMING_MAX_GAP_MS,
        )
        assertEquals(listOf("Hold", "on"), visibleFromHold.map { it.text })

        val visibleFromOn = visibleWords(
            currentIndex = 1,
            upcomingCount = 3,
            wordTimeline = timeline,
            maxGapMs = UPCOMING_MAX_GAP_MS,
        )
        assertEquals(listOf("on"), visibleFromOn.map { it.text })
    }

    @Test
    fun `explicit instrumental marker line stops upcoming words before the marker`() {
        val lines = listOf(
            LyricLine(10_000L, "Hold on"),
            LyricLine(12_000L, "♪"),
            LyricLine(15_000L, "Back again"),
        )
        val timeline = buildWordTimeline(lines, trackDurationMs = 180_000L)

        val visible = visibleWords(
            currentIndex = 0, // "Hold"
            upcomingCount = 4,
            wordTimeline = timeline,
        )

        assertEquals(listOf("Hold", "on"), visible.map { it.text })
    }

    @Test
    fun `upcoming count larger than remaining words returns only remaining words`() {
        val lines = listOf(
            LyricLine(10_000L, "One two three"),
        )
        val timeline = buildWordTimeline(lines, trackDurationMs = 180_000L)

        val visible = visibleWords(
            currentIndex = 1, // "two"
            upcomingCount = 4,
            wordTimeline = timeline,
        )

        assertEquals(listOf("two", "three"), visible.map { it.text })
    }

    @Test
    fun `3d depth constants match specification`() {
        assertEquals(0.42f, PERSPECTIVE_K, 0.0001f)
        assertEquals(5, DEPTH_ALPHAS.size)
        assertEquals(1.00f, DEPTH_ALPHAS[0], 0.001f)
        assertEquals(0.90f, DEPTH_ALPHAS[1], 0.001f)
        assertEquals(0.72f, DEPTH_ALPHAS[2], 0.001f)
        assertEquals(0.55f, DEPTH_ALPHAS[3], 0.001f)
        assertEquals(0.40f, DEPTH_ALPHAS[4], 0.001f)
        assertEquals(5, DEPTH_BLUR_DP.size)
        assertEquals(0.0f, DEPTH_BLUR_DP[0], 0.001f)
        assertEquals(0.8f, DEPTH_BLUR_DP[1], 0.001f)
        assertEquals(1.6f, DEPTH_BLUR_DP[2], 0.001f)
        assertEquals(2.4f, DEPTH_BLUR_DP[3], 0.001f)
        assertEquals(3.0f, DEPTH_BLUR_DP[4], 0.001f)
        assertEquals(-10f, WORD_ROTATION_X_DEGREES, 0.001f)
        assertEquals(14f, TILT_PARALLAX_MAX_DP, 0.001f)
        assertEquals(84f, DEFAULT_BIG_FONT_PORTRAIT_SP, 0.001f)
        assertEquals(76f, DEFAULT_BIG_FONT_LANDSCAPE_SP, 0.001f)
        assertEquals(104f, MAX_BIG_FONT_3D_SP, 0.001f)
        assertEquals(12f, VP_CLOCK_CLEARANCE_DP, 0.001f)
        assertEquals(4_000L, UPCOMING_MAX_GAP_MS)
        assertTrue(MIN_WORDS_ON_SCREEN_3D == 2 && MAX_WORDS_ON_SCREEN_3D == 5)
    }

    @Test
    fun `resolveCurrentTimelineIndex holds active or last word across gaps and line ends`() {
        val timeline = listOf(
            TimelineWord(globalIndex = 0, lineIndex = 0, wordIndex = 0, text = "Hold", startMs = 10_000L, endMs = 10_500L),
            // 200 ms gap between words
            TimelineWord(globalIndex = 1, lineIndex = 0, wordIndex = 1, text = "on", startMs = 10_700L, endMs = 11_100L),
            // 6 s break between lines
            TimelineWord(globalIndex = 2, lineIndex = 1, wordIndex = 0, text = "Next", startMs = 17_100L, endMs = 17_600L),
        )

        assertEquals(-1, resolveCurrentTimelineIndex(emptyList(), 5_000L))
        assertEquals(0, resolveCurrentTimelineIndex(timeline, 2_000L)) // before first word
        assertEquals(0, resolveCurrentTimelineIndex(timeline, 10_000L)) // during "Hold"
        assertEquals(0, resolveCurrentTimelineIndex(timeline, 10_600L)) // gap between "Hold" and "on"
        assertEquals(1, resolveCurrentTimelineIndex(timeline, 10_900L)) // during "on"
        assertEquals(1, resolveCurrentTimelineIndex(timeline, 14_000L)) // middle of 6 s break
        assertEquals(2, resolveCurrentTimelineIndex(timeline, 17_100L)) // start of "Next"
        assertEquals(2, resolveCurrentTimelineIndex(timeline, 25_000L)) // past end of song
    }

    @Test
    fun `buildWordTimeline preserves real words with missing or invalid endMs`() {
        val lines = listOf(
            LyricLine(
                timeMs = 10_000L,
                text = "Hold on tight",
                words = listOf(
                    LyricWord("Hold", startMs = 10_000L, endMs = 10_000L),
                    LyricWord("on", startMs = 10_300L, endMs = 0L),
                    LyricWord("tight", startMs = 11_000L, endMs = 11_500L),
                ),
            ),
            LyricLine(timeMs = 12_000L, text = "Now"),
        )
        val timeline = buildWordTimeline(lines, trackDurationMs = 60_000L)

        assertEquals(listOf("Hold", "on", "tight", "Now"), timeline.map { it.text })
        assertEquals(10_300L, timeline[0].endMs)
        assertEquals(10_900L, timeline[1].endMs)
        assertEquals(11_500L, timeline[2].endMs)
    }

    @Test
    fun `visibleWords continues across long breaks and marker lines when enabled`() {
        val lines = listOf(
            LyricLine(10_000L, "Hold on"),
            LyricLine(12_000L, "♪"),
            LyricLine(22_000L, "Back again"),
        )
        val timeline = buildWordTimeline(lines, trackDurationMs = 180_000L)

        val continuous = visibleWords(
            currentIndex = 1, // "on"
            upcomingCount = 3,
            wordTimeline = timeline,
            maxGapMs = Long.MAX_VALUE,
            stopAtSkippedLine = false,
        )

        assertEquals(listOf("on", "Back", "again"), continuous.map { it.text })
    }
}
