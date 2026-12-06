package com.example.ui.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KineticLayoutTest {

    @Test
    fun `depth projection matches perspective formulas, lane stagger, tilt, and depth alphas`() {
        // scale(d) = 1 / (1 + 0.22 * d)
        assertEquals(1.0f, depthScale(0f), 0.0001f)
        assertEquals(1f / 1.22f, depthScale(1f), 0.0001f) // ~0.82
        assertEquals(1f / 1.44f, depthScale(2f), 0.0001f) // ~0.69
        assertEquals(1f / 1.66f, depthScale(3f), 0.0001f) // ~0.60
        assertEquals(1f / 1.88f, depthScale(4f), 0.0001f) // ~0.53

        // Exact alpha curve by depth
        assertEquals(1.00f, depthAlpha(0f), 0.0001f)
        assertEquals(0.92f, depthAlpha(1f), 0.0001f)
        assertEquals(0.78f, depthAlpha(2f), 0.0001f)
        assertEquals(0.62f, depthAlpha(3f), 0.0001f)
        assertEquals(0.48f, depthAlpha(4f), 0.0001f)

        // Deterministic stagger pattern [-0.16, +0.14, -0.08, +0.18] repeated
        assertEquals(-0.16f, laneFraction(0), 0.0001f)
        assertEquals(0.14f, laneFraction(1), 0.0001f)
        assertEquals(-0.08f, laneFraction(2), 0.0001f)
        assertEquals(0.18f, laneFraction(3), 0.0001f)
        assertEquals(-0.16f, laneFraction(4), 0.0001f)
        assertEquals(0.14f, laneFraction(5), 0.0001f)

        // Nearest word (d = 0) is strictly centered with zero rotationX
        val nearest = projectWord3D(
            wordIndex = 3,
            depth = 0f,
            laneCenterX = 540f,
            vanishingPointY = 450f,
            restY = 1200f,
            lyricAreaWidthPx = 1080f,
            unscaledWordWidthPx = 300f,
            bigFontSizePx = 144f,
        )
        assertEquals(540f, nearest.centerX, 0.01f)
        assertEquals(1200f, nearest.centerY, 0.01f)
        assertEquals(1200f + 0.25f * 144f, nearest.baselineY, 0.01f)
        assertEquals(0f, nearest.rotationXDeg, 0.001f)
        assertEquals(1.0f, nearest.alpha, 0.001f)

        // Word at d = 2 projects along VP -> restY with lateral(2) = lane(1) * min(2, 1) * scale(2)
        val mid = projectWord3D(
            wordIndex = 1,
            depth = 2f,
            laneCenterX = 540f,
            vanishingPointY = 450f,
            restY = 1200f,
            lyricAreaWidthPx = 1080f,
            unscaledWordWidthPx = 220f,
            bigFontSizePx = 144f,
        )
        val s2 = depthScale(2f)
        assertEquals(450f + (1200f - 450f) * s2, mid.centerY, 0.01f)
        assertEquals(540f + (0.14f * 1080f) * s2, mid.centerX, 0.01f)
        assertEquals(-6f, mid.rotationXDeg, 0.001f)
        assertEquals(0.78f, mid.alpha, 0.001f)
    }

    @Test
    fun `portrait layout places vanishing point below clock and restY at exact screen middle`() {
        val density = 3f
        val layout = computeWordFlow3DLayout(
            windowWidthPx = 1080f,
            windowHeightPx = 2400f,
            density = density,
            requestedWordsOnScreen = 4,
            insetTopPx = 96f,
            insetBottomPx = 72f,
        )

        assertFalse(layout.isLandscape)
        assertEquals(540f, layout.laneCenterX, 0.01f)
        assertEquals(540f, layout.vanishingPointX, 0.01f)
        assertEquals(1200f, layout.restY, 0.01f)
        assertEquals(1200f + 0.25f * layout.bigFontSizePx, layout.restBaselineY, 0.01f)
        assertEquals(layout.clockBottomY + VP_CLOCK_CLEARANCE_DP * density, layout.vanishingPointY, 0.01f)
        assertEquals(540f, layout.clockCenterX, 0.01f)
        assertEquals(1.0f, layout.clockScale, 0.001f)
        assertEquals(4, layout.visibleWordCount)
        assertTrue(layout.bigFontSp in MIN_BIG_FONT_3D_SP..DEFAULT_BIG_FONT_PORTRAIT_SP)
        assertNoNeighbourOverlapUnder85PercentRule(layout)
    }

    @Test
    fun `landscape layout splits halves with clock left, lyrics right, and 90 percent right-half fit width`() {
        val density = 3f
        val layout = computeWordFlow3DLayout(
            windowWidthPx = 2400f,
            windowHeightPx = 1080f,
            density = density,
            requestedWordsOnScreen = 4,
            insetLeftPx = 120f,
            insetTopPx = 0f,
            insetRightPx = 0f,
            insetBottomPx = 0f,
        )

        assertTrue(layout.isLandscape)
        val expectedHalfWidth = (2400f - 120f) * 0.5f // 1140f

        assertEquals(120f + expectedHalfWidth * 0.5f, layout.clockCenterX, 0.01f)
        assertEquals(120f + expectedHalfWidth * 1.5f, layout.laneCenterX, 0.01f)
        assertEquals(540f, layout.clockCenterY, 0.01f)
        assertEquals(540f, layout.restY, 0.01f)
        assertEquals(expectedHalfWidth, layout.lyricAreaWidthPx, 0.01f)
        assertEquals(expectedHalfWidth * 0.90f, layout.lyricFitWidthPx, 0.01f)
        assertEquals(VP_CLOCK_CLEARANCE_DP * density, layout.vanishingPointY, 0.01f)
        assertTrue(layout.bigFontSp <= DEFAULT_BIG_FONT_LANDSCAPE_SP)
        assertTrue(layout.visibleWordCount >= MIN_WORDS_ON_SCREEN_3D)
        assertNoNeighbourOverlapUnder85PercentRule(layout)
    }

    @Test
    fun `landscape tablet fits all 4 words at default 56 sp without overlap`() {
        val layout = computeWordFlow3DLayout(
            windowWidthPx = 2560f,
            windowHeightPx = 1600f,
            density = 2f,
            requestedWordsOnScreen = 4,
        )

        assertTrue(layout.isLandscape)
        assertEquals(4, layout.visibleWordCount)
        assertEquals(DEFAULT_BIG_FONT_LANDSCAPE_SP, layout.bigFontSp, 0.01f)
        assertNoNeighbourOverlapUnder85PercentRule(layout)
    }

    @Test
    fun `short screen shrinks clock and falls back to minimum 2 words with no overlap`() {
        val density = 3f
        val layout = computeWordFlow3DLayout(
            windowWidthPx = 1080f,
            windowHeightPx = 1200f, // 400 dp tall short portrait screen
            density = density,
            requestedWordsOnScreen = 5,
            insetTopPx = 72f,
        )

        assertEquals(600f, layout.restY, 0.01f)
        assertTrue("Expected clockScale < 1f on short portrait screen", layout.clockScale < 1.0f)
        assertEquals(MIN_WORDS_ON_SCREEN_3D, layout.visibleWordCount)
        assertNoNeighbourOverlapUnder85PercentRule(layout)
    }

    @Test
    fun `count fallback reduces visible words when requested count cannot fit at 40 sp minimum`() {
        val density = 3f
        // On a 1080x2400 portrait screen (density 3), availH ~= 747px (249 dp):
        // 5 words requires ~38.8 sp (< 40 sp), so it must fall back to 4 words (>= 40 sp).
        val layoutFor5 = computeWordFlow3DLayout(
            windowWidthPx = 1080f,
            windowHeightPx = 2400f,
            density = density,
            requestedWordsOnScreen = 5,
            insetTopPx = 96f,
        )
        assertEquals(4, layoutFor5.visibleWordCount)
        assertTrue(layoutFor5.bigFontSp >= MIN_BIG_FONT_3D_SP)
        assertNoNeighbourOverlapUnder85PercentRule(layoutFor5)

        // When requesting 2 words on the same screen, full 64 sp default fits easily
        val layoutFor2 = computeWordFlow3DLayout(
            windowWidthPx = 1080f,
            windowHeightPx = 2400f,
            density = density,
            requestedWordsOnScreen = 2,
            insetTopPx = 96f,
        )
        assertEquals(2, layoutFor2.visibleWordCount)
        assertEquals(DEFAULT_BIG_FONT_PORTRAIT_SP, layoutFor2.bigFontSp, 0.01f)
        assertNoNeighbourOverlapUnder85PercentRule(layoutFor2)
    }

    @Test
    fun `long word shrinks to 90 percent width and stays at least 5 percent inside lyric area at all depths`() {
        val layout = computeWordFlow3DLayout(
            windowWidthPx = 1080f,
            windowHeightPx = 2400f,
            density = 3f,
            requestedWordsOnScreen = 4,
        )

        // Simulate a very long word that measures 1800 px at layout.bigFontSp
        val fittedSp = computeFittedWordFontSp(
            measuredWidthAtMaxSpPx = 1800f,
            fitWidthPx = layout.lyricFitWidthPx,
            maxFontSp = layout.bigFontSp,
        )
        assertTrue("Long word should shrink below bigFontSp", fittedSp < layout.bigFontSp)

        // After shrinking, its unscaled width equals 90% of the lyric area width
        val fittedWidthPx = 1800f * (fittedSp / layout.bigFontSp)
        assertEquals(layout.lyricFitWidthPx, fittedWidthPx, 1.0f)

        val minAllowedLeft = layout.lyricAreaLeftPx + layout.lyricAreaWidthPx * WORD_AREA_INSET_FRACTION
        val maxAllowedRight = layout.lyricAreaRightPx - layout.lyricAreaWidthPx * WORD_AREA_INSET_FRACTION

        // Verify clamping across every depth and every stagger lane
        for (wordIdx in 0..7) {
            for (depth in 0 until layout.visibleWordCount) {
                val proj = projectWord3D(
                    wordIndex = wordIdx,
                    depth = depth.toFloat(),
                    laneCenterX = layout.laneCenterX,
                    vanishingPointY = layout.vanishingPointY,
                    restY = layout.restY,
                    lyricAreaWidthPx = layout.lyricAreaWidthPx,
                    unscaledWordWidthPx = fittedWidthPx,
                    bigFontSizePx = layout.bigFontSizePx,
                )
                assertTrue(
                    "Word $wordIdx at depth $depth leftBound ${proj.leftBoundX} < $minAllowedLeft",
                    proj.leftBoundX >= minAllowedLeft - 0.5f,
                )
                assertTrue(
                    "Word $wordIdx at depth $depth rightBound ${proj.rightBoundX} > $maxAllowedRight",
                    proj.rightBoundX <= maxAllowedRight + 0.5f,
                )
            }
        }
    }

    private fun assertNoNeighbourOverlapUnder85PercentRule(layout: WordFlow3DLayoutMetrics) {
        val projections = (0 until layout.visibleWordCount).map { d ->
            projectWord3D(
                wordIndex = d,
                depth = d.toFloat(),
                laneCenterX = layout.laneCenterX,
                vanishingPointY = layout.vanishingPointY,
                restY = layout.restY,
                lyricAreaWidthPx = layout.lyricAreaWidthPx,
                unscaledWordWidthPx = layout.lyricFitWidthPx * 0.5f,
                bigFontSizePx = layout.bigFontSizePx,
            )
        }

        for (d in 0 until projections.lastIndex) {
            val nearer = projections[d]
            val farther = projections[d + 1]
            val verticalGap = nearer.centerY - farther.centerY
            val fartherLineHeight = layout.bigLineHeightPx * farther.scale
            val requiredGap = NEIGHBOUR_GAP_MIN_RATIO * fartherLineHeight
            assertTrue(
                "Depth $d -> ${d + 1} vertical gap $verticalGap < 85% of farther line height ($requiredGap)",
                verticalGap >= requiredGap - 0.1f,
            )
        }
    }
}
