package com.example.ui.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KineticLayoutTest {

    @Test
    fun `portrait centers current word at exact 50 percent of full window width and height with fixed baseline`() {
        val density = 3f
        val layout = computeKineticLayout(
            windowWidthPx = 1080f,
            windowHeightPx = 2400f,
            density = density,
            insetTopPx = 96f,
            insetBottomPx = 72f,
        )

        assertFalse(layout.isLandscape)
        assertEquals(540f, layout.lyricCenterX, 0.01f)
        assertEquals(1200f, layout.lyricCenterY, 0.01f)

        // Baseline anchor = centerY + 0.25 * maxBigFontSizePx
        assertEquals(
            1200f + 0.25f * layout.maxBigFontSizePx,
            layout.currentBaselineY,
            0.01f,
        )

        // Next-word slot offset = currentLineHeight / 2 + 20 dp + smallLineHeight / 2
        val maxBigLineHeight = layout.maxBigFontSizePx * LYRIC_LINE_HEIGHT_MULTIPLIER
        val smallLineHeight = layout.smallFontSizePx * LYRIC_LINE_HEIGHT_MULTIPLIER
        val expectedOffset = (maxBigLineHeight * 0.5f) + (NEXT_SLOT_GAP_DP * density) + (smallLineHeight * 0.5f)
        assertEquals(1200f - expectedOffset, layout.nextSlotCenterY, 0.01f)
        assertEquals(
            layout.nextSlotCenterY + 0.25f * layout.smallFontSizePx,
            layout.nextSlotBaselineY,
            0.01f,
        )

        // Clock stays at top center with full scale and does not overlap the next-word slot
        assertEquals(540f, layout.clockCenterX, 0.01f)
        assertEquals(1.0f, layout.clockScale, 0.001f)
        val nextSlotTop = layout.nextSlotCenterY - smallLineHeight * 0.5f
        val naturalClockHeight = (19f + 68f) * density + 2f * density
        assertTrue(layout.clockTopY + naturalClockHeight * layout.clockScale < nextSlotTop)
    }

    @Test
    fun `short portrait screen shrinks clock instead of moving lyric center`() {
        val density = 3f
        val layout = computeKineticLayout(
            windowWidthPx = 1080f,
            windowHeightPx = 1200f, // 400 dp tall short portrait screen
            density = density,
            insetTopPx = 72f,
        )

        // Lyric center stays pinned at 50% of full window height
        assertEquals(600f, layout.lyricCenterY, 0.01f)
        // Clock shrinks below 1.0 so it never overlaps the next-word slot
        assertTrue("Expected clockScale < 1f on short portrait screen, got ${layout.clockScale}", layout.clockScale < 1.0f)

        val smallLineHeight = layout.smallFontSizePx * LYRIC_LINE_HEIGHT_MULTIPLIER
        val nextSlotTop = layout.nextSlotCenterY - smallLineHeight * 0.5f
        val clockHeight = ((19f + 68f) * density + 2f * density) * layout.clockScale
        assertTrue(layout.clockTopY + clockHeight <= nextSlotTop)
    }

    @Test
    fun `landscape splits screen into equal halves on the same full-height midline with 90 percent right-half fit width`() {
        val density = 3f
        val layout = computeKineticLayout(
            windowWidthPx = 2400f,
            windowHeightPx = 1080f,
            density = density,
            insetLeftPx = 120f, // display cutout on left edge
            insetTopPx = 0f,
            insetRightPx = 0f,
            insetBottomPx = 0f,
        )

        assertTrue(layout.isLandscape)
        val expectedHalfWidth = (2400f - 120f) * 0.5f // 1140f

        // Left half center for clock, right half center for lyrics
        assertEquals(120f + expectedHalfWidth * 0.5f, layout.clockCenterX, 0.01f)
        assertEquals(120f + expectedHalfWidth * 1.5f, layout.lyricCenterX, 0.01f)

        // Both sit on the exact same horizontal midline (50% of full screen height)
        assertEquals(540f, layout.clockCenterY, 0.01f)
        assertEquals(540f, layout.lyricCenterY, 0.01f)

        // Shrink-to-fit uses 90% of the right half's width
        assertEquals(expectedHalfWidth, layout.lyricAvailableWidthPx, 0.01f)
        assertEquals(expectedHalfWidth * 0.90f, layout.lyricFitWidthPx, 0.01f)

        // Same baseline anchor and next-slot offset rules apply in landscape
        assertEquals(
            540f + 0.25f * layout.maxBigFontSizePx,
            layout.currentBaselineY,
            0.01f,
        )
        val maxBigLineHeight = layout.maxBigFontSizePx * LYRIC_LINE_HEIGHT_MULTIPLIER
        val smallLineHeight = layout.smallFontSizePx * LYRIC_LINE_HEIGHT_MULTIPLIER
        val expectedOffset = (maxBigLineHeight * 0.5f) + (NEXT_SLOT_GAP_DP * density) + (smallLineHeight * 0.5f)
        assertEquals(540f - expectedOffset, layout.nextSlotCenterY, 0.01f)
    }

    @Test
    fun `next slot scale equals smallSp divided by fittedBigSp so every small word has uniform size`() {
        assertEquals(0.25f, computeNextSlotScale(smallSp = 24f, fittedBigSp = 96f), 0.0001f)
        assertEquals(0.50f, computeNextSlotScale(smallSp = 24f, fittedBigSp = 48f), 0.0001f)
        assertEquals(24f / 72f, computeNextSlotScale(smallSp = 24f, fittedBigSp = 72f), 0.0001f)
        assertEquals(1.0f, computeNextSlotScale(smallSp = 24f, fittedBigSp = 24f), 0.0001f)
        // Very long word shrunk slightly below smallSp stays clamped at 1.0f
        assertEquals(1.0f, computeNextSlotScale(smallSp = 24f, fittedBigSp = 22f), 0.0001f)
    }
}
