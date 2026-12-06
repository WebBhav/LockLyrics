package com.example.ui.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekSliderMathTest {

    @Test
    fun formatTime_handlesZeroNegativeSecondsAndLongDurations() {
        assertEquals("0:00", formatTime(0L))
        assertEquals("0:00", formatTime(-1L))
        assertEquals("0:00", formatTime(-120_000L))
        assertEquals("0:09", formatTime(9_999L))
        assertEquals("0:59", formatTime(59_999L))
        assertEquals("1:00", formatTime(60_000L))
        assertEquals("1:05", formatTime(65_000L))
        assertEquals("60:00", formatTime(3_600_000L))
        assertEquals("61:05", formatTime(3_665_500L))
    }

    @Test
    fun fractionToPositionMs_clampsAndHandlesInvalidInputs() {
        assertEquals(0L, fractionToPositionMs(0f, 200_000L))
        assertEquals(100_000L, fractionToPositionMs(0.5f, 200_000L))
        assertEquals(200_000L, fractionToPositionMs(1f, 200_000L))
        assertEquals(0L, fractionToPositionMs(-0.25f, 200_000L))
        assertEquals(200_000L, fractionToPositionMs(1.75f, 200_000L))
        assertEquals(0L, fractionToPositionMs(0.5f, 0L))
        assertEquals(0L, fractionToPositionMs(0.5f, -5_000L))
        assertEquals(0L, fractionToPositionMs(Float.NaN, 200_000L))
    }

    @Test
    fun positionToFraction_clampsAndHandlesNonPositiveDuration() {
        assertEquals(0f, positionToFraction(0L, 200_000L), 0.0001f)
        assertEquals(0.25f, positionToFraction(50_000L, 200_000L), 0.0001f)
        assertEquals(1f, positionToFraction(200_000L, 200_000L), 0.0001f)
        assertEquals(0f, positionToFraction(-10_000L, 200_000L), 0.0001f)
        assertEquals(1f, positionToFraction(250_000L, 200_000L), 0.0001f)
        assertEquals(0f, positionToFraction(50_000L, 0L), 0.0001f)
        assertEquals(0f, positionToFraction(50_000L, -1_000L), 0.0001f)
    }

    @Test
    fun shouldHoldSeekTarget_holdsWhileStaleWithinWindowAndReleasesOnCatchupOrTimeout() {
        // Stale player position (50s vs target 120s) within 800 ms window -> hold target
        assertTrue(
            shouldHoldSeekTarget(
                targetPositionMs = 120_000L,
                reportedPositionMs = 50_000L,
                elapsedSinceSeekMs = 0L,
            )
        )
        assertTrue(
            shouldHoldSeekTarget(
                targetPositionMs = 120_000L,
                reportedPositionMs = 118_499L,
                elapsedSinceSeekMs = 799L,
            )
        )

        // Player reports position within 1.5 s tolerance (1500 ms inclusive) -> release hold
        assertFalse(
            shouldHoldSeekTarget(
                targetPositionMs = 120_000L,
                reportedPositionMs = 118_500L,
                elapsedSinceSeekMs = 200L,
            )
        )
        assertFalse(
            shouldHoldSeekTarget(
                targetPositionMs = 120_000L,
                reportedPositionMs = 121_500L,
                elapsedSinceSeekMs = 200L,
            )
        )

        // Timeout reached (800 ms elapsed) -> release hold even if player didn't catch up
        assertFalse(
            shouldHoldSeekTarget(
                targetPositionMs = 120_000L,
                reportedPositionMs = 50_000L,
                elapsedSinceSeekMs = 800L,
            )
        )
        assertFalse(
            shouldHoldSeekTarget(
                targetPositionMs = 120_000L,
                reportedPositionMs = 50_000L,
                elapsedSinceSeekMs = 1_500L,
            )
        )

        // Negative elapsed time -> never hold indefinitely
        assertFalse(
            shouldHoldSeekTarget(
                targetPositionMs = 120_000L,
                reportedPositionMs = 50_000L,
                elapsedSinceSeekMs = -10L,
            )
        )
    }
}
