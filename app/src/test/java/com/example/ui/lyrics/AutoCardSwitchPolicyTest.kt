package com.example.ui.lyrics

import com.example.data.lyrics.LyricsResult
import com.example.domain.lyrics.LyricLine
import com.example.domain.lyrics.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoCardSwitchPolicyTest {

    private fun synced(lines: List<LyricLine>): LyricsResult.Synced =
        LyricsResult.Synced(
            lines = lines,
            rawLrc = "",
            fromCache = false,
            sourceName = "LyricsPlus",
        )

    private fun step(
        hasTrack: Boolean = true,
        isPlaying: Boolean = true,
        songKey: String = "song_a",
        offsetMs: Int = 0,
        lyricsResult: LyricsResult,
        lines: List<LyricLine> = (lyricsResult as? LyricsResult.Synced)?.lines.orEmpty(),
        posMs: Long,
        activeIndex: Int = lines.indexOfLast { it.timeMs <= posMs },
        loadingElapsedMs: Long = 0L,
        clockMs: Long = posMs,
        breakMinMs: Long = AutoCardSwitchPolicy.DEFAULT_BREAK_MIN_MS,
        memory: BreakMemory = BreakMemory(songKey = songKey, offsetMs = offsetMs),
    ): BreakStateResult = AutoCardSwitchPolicy.breakState(
        hasTrack = hasTrack,
        isPlaying = isPlaying,
        songKey = songKey,
        offsetMs = offsetMs,
        lyricsResult = lyricsResult,
        lines = lines,
        effectivePositionMs = posMs,
        activeLineIndex = activeIndex,
        loadingElapsedMs = loadingElapsedMs,
        nowClockMs = clockMs,
        breakMinMs = breakMinMs,
        memory = memory,
    )

    @Test
    fun shortWordAndLinePauses_neverShowCard() {
        // Word-synced lines with 0.3s–2.5s natural breaths between words and lines
        val lines = listOf(
            LyricLine(
                timeMs = 1_000L,
                text = "Hello world",
                words = listOf(
                    LyricWord("Hello", 1_000L, 1_400L),
                    LyricWord("world", 3_900L, 4_500L), // 2.5s pause BETWEEN words
                ),
            ),
            LyricLine(
                timeMs = 6_800L, // 2.3s pause between lines
                text = "Hold on",
                words = listOf(
                    LyricWord("Hold", 6_800L, 7_200L),
                    LyricWord("on", 7_500L, 8_000L),
                ),
            ),
            LyricLine(
                timeMs = 8_300L, // 0.3s breath between lines
                text = "Now sing",
                words = listOf(
                    LyricWord("Now", 8_300L, 8_700L),
                    LyricWord("sing", 8_900L, 9_400L),
                ),
            ),
        )
        val result = synced(lines)
        var mem = BreakMemory()
        for (t in 0L..9_500L step 100L) {
            val out = step(lyricsResult = result, posMs = t, clockMs = t, memory = mem)
            assertFalse("Card must stay hidden at ${t}ms (${out.decisionLabel})", out.shouldShowCard)
            mem = out.memory
        }
    }

    @Test
    fun ninePointNineSecondGap_defaultThresholdTenSeconds_doesNotShowCard() {
        val lines = listOf(
            LyricLine(
                timeMs = 1_000L,
                text = "End here",
                words = listOf(LyricWord("here", 1_500L, 2_000L)),
            ),
            // gap = 11_900 - 2_000 = 9_900 ms (< 10_000 ms default)
            LyricLine(timeMs = 11_900L, text = "Resume"),
        )
        val result = synced(lines)
        var mem = BreakMemory()
        for (t in 1_000L..12_500L step 200L) {
            val out = step(lyricsResult = result, posMs = t, clockMs = t, memory = mem)
            assertFalse("9.9s gap should not show card at ${t}ms", out.shouldShowCard)
            mem = out.memory
        }
    }

    @Test
    fun twelveSecondInstrumentalBreak_showsFromPlus2sToMinus800ms() {
        // line ends at 10_000ms, next line starts at 22_000ms -> gap = 12_000ms
        // visible window: [12_000ms, 21_200ms)
        val lines = listOf(
            LyricLine(
                timeMs = 7_000L,
                text = "Fade out",
                words = listOf(
                    LyricWord("Fade", 7_000L, 8_200L),
                    LyricWord("out", 8_500L, 10_000L),
                ),
            ),
            LyricLine(timeMs = 22_000L, text = "Back in"),
        )
        val result = synced(lines)
        var mem = BreakMemory()

        // Before 12_000ms (entry delay 2s): hidden
        for (t in 9_500L..11_900L step 100L) {
            val out = step(lyricsResult = result, posMs = t, clockMs = t, memory = mem)
            assertFalse("Expected hidden during entry delay at ${t}ms", out.shouldShowCard)
            mem = out.memory
        }

        // At +2s (12_000ms): shows
        val showStart = step(lyricsResult = result, posMs = 12_000L, clockMs = 12_000L, memory = mem)
        assertTrue(showStart.shouldShowCard)
        assertEquals(AutoCardReason.INSTRUMENTAL_GAP, showStart.reason)
        mem = showStart.memory

        // At 21_100ms: still shown
        val justBeforeHide = step(lyricsResult = result, posMs = 21_100L, clockMs = 21_100L, memory = mem)
        assertTrue(justBeforeHide.shouldShowCard)
        mem = justBeforeHide.memory

        // At -800ms before next line (21_200ms): hides so first word is never delayed
        val hideAtLead = step(lyricsResult = result, posMs = 21_200L, clockMs = 21_200L, memory = mem)
        assertFalse(hideAtLead.shouldShowCard)
    }

    @Test
    fun fourteenSecondIntro_showsImmediatelyFromZeroUntilMinus800ms() {
        val lines = listOf(
            LyricLine(timeMs = 14_000L, text = "First lyric"),
        )
        val result = synced(lines)

        val atZero = step(lyricsResult = result, posMs = 0L, clockMs = 0L)
        assertTrue(atZero.shouldShowCard)
        assertEquals(AutoCardReason.INTRO_WAIT, atZero.reason)

        // Still shown at 13_100ms
        val beforeLead = step(lyricsResult = result, posMs = 13_100L, clockMs = 13_100L, memory = atZero.memory)
        assertTrue(beforeLead.shouldShowCard)

        // Hides at 14_000 - 800 = 13_200ms
        val atLead = step(lyricsResult = result, posMs = 13_200L, clockMs = 13_200L, memory = beforeLead.memory)
        assertFalse(atLead.shouldShowCard)
    }

    @Test
    fun seekingIntoAndOutOfGap_recomputesImmediatelyWithNoTimers() {
        val lines = listOf(
            LyricLine(
                timeMs = 2_000L,
                endTimeMs = 4_000L,
                text = "Start",
            ),
            LyricLine(timeMs = 16_000L, text = "Next"), // 12s gap [4s..16s], visible [6s..15.2s)
            LyricLine(timeMs = 18_000L, text = "Line 3"),
        )
        val result = synced(lines)

        // Singing at 3s
        val singing = step(lyricsResult = result, posMs = 3_000L, clockMs = 1_000L)
        assertFalse(singing.shouldShowCard)

        // Seek straight into middle of gap (10s) only 100ms later
        val seekIntoGap = step(
            lyricsResult = result,
            posMs = 10_000L,
            clockMs = 1_100L,
            memory = singing.memory,
        )
        assertTrue(seekIntoGap.shouldShowCard)
        assertTrue(seekIntoGap.isImmediate)

        // Seek straight out of gap to 16.5s only 100ms later (bypassing 2s min display)
        val seekOut = step(
            lyricsResult = result,
            posMs = 16_500L,
            clockMs = 1_200L,
            memory = seekIntoGap.memory,
        )
        assertFalse(seekOut.shouldShowCard)
        assertTrue(seekOut.isImmediate)
    }

    @Test
    fun customThresholds_sixSecondsAndThirtySeconds() {
        val sevenSecondGap = listOf(
            LyricLine(timeMs = 1_000L, endTimeMs = 3_000L, text = "A"),
            LyricLine(timeMs = 10_000L, text = "B"), // 7s gap
        )
        val twentyNineSecondGap = listOf(
            LyricLine(timeMs = 1_000L, endTimeMs = 3_000L, text = "A"),
            LyricLine(timeMs = 32_000L, text = "B"), // 29s gap
        )
        val thirtyOneSecondGap = listOf(
            LyricLine(timeMs = 1_000L, endTimeMs = 3_000L, text = "A"),
            LyricLine(timeMs = 34_000L, text = "B"), // 31s gap
        )

        // At 6s threshold: 7s gap shows after 2s (at 5s)
        val at6s = step(
            lyricsResult = synced(sevenSecondGap),
            posMs = 5_500L,
            clockMs = 5_500L,
            breakMinMs = 6_000L,
        )
        assertTrue(at6s.shouldShowCard)

        // At 30s threshold: 29s gap stays hidden, 31s gap shows after 2s
        val hiddenAt30s = step(
            lyricsResult = synced(twentyNineSecondGap),
            posMs = 15_000L,
            clockMs = 15_000L,
            breakMinMs = 30_000L,
        )
        assertFalse(hiddenAt30s.shouldShowCard)

        val shownAt30s = step(
            lyricsResult = synced(thirtyOneSecondGap),
            posMs = 15_000L,
            clockMs = 15_000L,
            breakMinMs = 30_000L,
        )
        assertTrue(shownAt30s.shouldShowCard)
    }

    @Test
    fun lineOnlyLyrics_usesEstimatedLineEndCappedAtNextStart() {
        // Text length = 30 chars -> 30 * 90 = 2_700 ms (over 1_500 ms floor)
        val line = LyricLine(timeMs = 10_000L, text = "123456789012345678901234567890")
        assertEquals(12_700L, AutoCardSwitchPolicy.lineEndMs(line, nextStartMs = 25_000L))
        // Capped at next line start
        assertEquals(11_200L, AutoCardSwitchPolicy.lineEndMs(line, nextStartMs = 11_200L))

        // Short text uses 1_500 ms minimum
        val shortLine = LyricLine(timeMs = 10_000L, text = "Hey")
        assertEquals(11_500L, AutoCardSwitchPolicy.lineEndMs(shortLine, nextStartMs = 25_000L))

        // Word-timed line with invalid/missing last word endMs falls back to word start + 600ms
        val missingEndWordLine = LyricLine(
            timeMs = 10_000L,
            text = "Oh yeah",
            words = listOf(
                LyricWord("Oh", 10_000L, 10_400L),
                LyricWord("yeah", 11_000L, 10_800L), // endMs < startMs
            ),
        )
        assertEquals(11_600L, AutoCardSwitchPolicy.lineEndMs(missingEndWordLine, nextStartMs = 25_000L))

        // Verify breakState measures gap from estimated end (12_700ms) to next line (22_000ms) = 9.3s (<10s)
        val lineOnlySong = listOf(line, LyricLine(timeMs = 22_000L, text = "Next"))
        val notABreak = step(
            lyricsResult = synced(lineOnlySong),
            posMs = 16_000L,
            clockMs = 16_000L,
            breakMinMs = 10_000L,
        )
        assertFalse(notABreak.shouldShowCard)
        assertEquals(9_300L, notABreak.currentGapMs)
    }

    @Test
    fun loadingAndNoLyrics_showAfter2500msAndHoldWhenPaused() {
        val loadingEarly = step(
            lyricsResult = LyricsResult.Loading,
            posMs = 1_000L,
            loadingElapsedMs = 2_400L,
        )
        assertFalse(loadingEarly.shouldShowCard)

        val loadingLate = step(
            lyricsResult = LyricsResult.Loading,
            posMs = 2_600L,
            loadingElapsedMs = 2_500L,
        )
        assertTrue(loadingLate.shouldShowCard)
        assertEquals(AutoCardReason.LOADING, loadingLate.reason)

        val notFound = step(
            lyricsResult = LyricsResult.NotFound(instrumental = false, sourceName = "LRCLIB"),
            posMs = 3_000L,
        )
        assertTrue(notFound.shouldShowCard)
        assertEquals(AutoCardReason.MISSING_OR_ERROR, notFound.reason)

        // Pausing never changes state (both hidden -> hidden and shown -> shown)
        val pausedWhileHidden = step(
            isPlaying = false,
            lyricsResult = LyricsResult.NotFound(instrumental = false, sourceName = "LRCLIB"),
            posMs = 3_000L,
            clockMs = 3_100L,
            memory = loadingEarly.memory,
        )
        assertFalse(pausedWhileHidden.shouldShowCard)

        val pausedWhileShown = step(
            isPlaying = false,
            lyricsResult = synced(listOf(LyricLine(0L, "Hello"))),
            posMs = 5_000L,
            clockMs = 5_100L,
            memory = notFound.memory,
        )
        assertTrue(pausedWhileShown.shouldShowCard)
    }

    @Test
    fun cooldownPreventsReShowingWithinFiveSecondsAfterHide() {
        // Two 10s gaps separated by a 2s lyric
        val lines = listOf(
            LyricLine(timeMs = 0L, endTimeMs = 1_000L, text = "One"),
            LyricLine(timeMs = 11_000L, endTimeMs = 13_000L, text = "Two"),
            LyricLine(timeMs = 23_000L, text = "Three"),
        )
        val result = synced(lines)
        val shownFirst = step(lyricsResult = result, posMs = 3_500L, clockMs = 3_500L)
        assertTrue(shownFirst.shouldShowCard)

        // Hides at 11_000 - 800 = 10_200ms
        val hiddenAt = step(lyricsResult = result, posMs = 10_200L, clockMs = 10_200L, memory = shownFirst.memory)
        assertFalse(hiddenAt.shouldShowCard)

        // Second break window opens at 15_000ms (only 4.8s after hide at 10_200ms) -> cooldown blocks it!
        val blockedByCooldown = step(lyricsResult = result, posMs = 15_000L, clockMs = 15_000L, memory = hiddenAt.memory)
        assertFalse(blockedByCooldown.shouldShowCard)

        // At 15_200ms (5.0s after hide at 10_200ms) -> allowed again!
        val afterCooldown = step(lyricsResult = result, posMs = 15_200L, clockMs = 15_200L, memory = blockedByCooldown.memory)
        assertTrue(afterCooldown.shouldShowCard)
    }
}
