package com.example.ui.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KineticLayoutTest {

    @Test
    fun `depth projection matches scale, alpha, blur, lane stagger, and tilt tables`() {
        // scale(d) = 1 / (1 + 0.42 * d) -> d0=1.00, d1~0.70, d2~0.54, d3~0.44, d4~0.37
        assertEquals(1.00f, depthScale(0f), 0.0001f)
        assertEquals(1f / 1.42f, depthScale(1f), 0.0001f)
        assertEquals(0.70f, depthScale(1f), 0.01f)
        assertEquals(1f / 1.84f, depthScale(2f), 0.0001f)
        assertEquals(0.54f, depthScale(2f), 0.01f)
        assertEquals(1f / 2.26f, depthScale(3f), 0.0001f)
        assertEquals(0.44f, depthScale(3f), 0.01f)
        assertEquals(1f / 2.68f, depthScale(4f), 0.0001f)
        assertEquals(0.37f, depthScale(4f), 0.01f)

        // Exact alpha curve by depth: d0=1.0, d1=0.90, d2=0.72, d3=0.55, d4=0.40
        assertEquals(1.00f, depthAlpha(0f), 0.0001f)
        assertEquals(0.90f, depthAlpha(1f), 0.0001f)
        assertEquals(0.72f, depthAlpha(2f), 0.0001f)
        assertEquals(0.55f, depthAlpha(3f), 0.0001f)
        assertEquals(0.40f, depthAlpha(4f), 0.0001f)

        // Exact depth-of-field blur curve (API 31+): d0=0, d1=0.8, d2=1.6, d3=2.4, d4=3.0 dp
        assertEquals(0.0f, depthBlurDp(0f), 0.0001f)
        assertEquals(0.8f, depthBlurDp(1f), 0.0001f)
        assertEquals(1.6f, depthBlurDp(2f), 0.0001f)
        assertEquals(2.4f, depthBlurDp(3f), 0.0001f)
        assertEquals(3.0f, depthBlurDp(4f), 0.0001f)
        assertEquals(1.2f, depthBlurDp(1.5f), 0.0001f)

        // Deterministic stagger pattern [-0.16, +0.14, -0.08, +0.18] repeated
        assertEquals(-0.16f, laneFraction(0), 0.0001f)
        assertEquals(0.14f, laneFraction(1), 0.0001f)
        assertEquals(-0.08f, laneFraction(2), 0.0001f)
        assertEquals(0.18f, laneFraction(3), 0.0001f)
        assertEquals(-0.16f, laneFraction(4), 0.0001f)
        assertEquals(0.14f, laneFraction(5), 0.0001f)

        // Nearest word (d = 0) is strictly centered with zero rotationX and zero blur
        val nearest = projectWord3D(
            wordIndex = 3,
            depth = 0f,
            laneCenterX = 540f,
            vanishingPointY = 450f,
            restY = 1200f,
            lyricAreaWidthPx = 1080f,
            unscaledWordWidthPx = 300f,
            bigFontSizePx = 252f,
        )
        assertEquals(540f, nearest.centerX, 0.01f)
        assertEquals(1200f, nearest.centerY, 0.01f)
        assertEquals(1200f + 0.25f * 252f, nearest.baselineY, 0.01f)
        assertEquals(0f, nearest.rotationXDeg, 0.001f)
        assertEquals(1.0f, nearest.alpha, 0.001f)
        assertEquals(0.0f, nearest.blurDp, 0.001f)

        // Word at d = 2 projects along VP -> restY with rotationX = -10 deg and blur = 1.6 dp
        val mid = projectWord3D(
            wordIndex = 1,
            depth = 2f,
            laneCenterX = 540f,
            vanishingPointY = 450f,
            restY = 1200f,
            lyricAreaWidthPx = 1080f,
            unscaledWordWidthPx = 220f,
            bigFontSizePx = 252f,
        )
        val s2 = depthScale(2f)
        assertEquals(450f + (1200f - 450f) * s2, mid.centerY, 0.01f)
        assertEquals(540f + (0.14f * 1080f) * s2, mid.centerX, 0.01f)
        assertEquals(-10f, mid.rotationXDeg, 0.001f)
        assertEquals(0.72f, mid.alpha, 0.001f)
        assertEquals(1.6f, mid.blurDp, 0.001f)
    }

    @Test
    fun `portrait 1080x2400 keeps vanishing point below clock and restY at 50 percent`() {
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
    fun `landscape 2400x1080 uses full right half, 8 percent VP, 52 percent restY, and no overlap at 4 and 5 words`() {
        val density = 3f
        val layout4 = computeWordFlow3DLayout(
            windowWidthPx = 2400f,
            windowHeightPx = 1080f,
            density = density,
            requestedWordsOnScreen = 4,
            insetLeftPx = 120f,
            insetTopPx = 0f,
            insetRightPx = 0f,
            insetBottomPx = 0f,
        )

        assertTrue(layout4.isLandscape)
        val expectedHalfWidth = (2400f - 120f) * 0.5f // 1140f
        val expectedRestY = 1080f * LANDSCAPE_REST_Y_FRACTION // 561.6f
        val expectedVpY = 1080f * LANDSCAPE_VP_TOP_FRACTION // 86.4f

        assertEquals(120f + expectedHalfWidth * 0.5f, layout4.clockCenterX, 0.01f)
        assertEquals(120f + expectedHalfWidth * 1.5f, layout4.laneCenterX, 0.01f)
        assertEquals(expectedRestY, layout4.clockCenterY, 0.01f)
        assertEquals(expectedRestY, layout4.restY, 0.01f)
        assertEquals(expectedVpY, layout4.vanishingPointY, 0.01f)
        assertEquals(expectedHalfWidth, layout4.lyricAreaWidthPx, 0.01f)
        assertEquals(expectedHalfWidth * 0.90f, layout4.lyricFitWidthPx, 0.01f)
        assertEquals(4, layout4.visibleWordCount)
        assertTrue(layout4.bigFontSp in MIN_BIG_FONT_3D_SP..DEFAULT_BIG_FONT_LANDSCAPE_SP)
        assertNoNeighbourOverlapUnder85PercentRule(layout4)

        // Requesting 5 words on 2400x1080 landscape shrinks/falls back cleanly so no overlap occurs
        val layout5 = computeWordFlow3DLayout(
            windowWidthPx = 2400f,
            windowHeightPx = 1080f,
            density = density,
            requestedWordsOnScreen = 5,
            insetLeftPx = 120f,
            insetTopPx = 0f,
            insetRightPx = 0f,
            insetBottomPx = 0f,
        )
        assertTrue(layout5.isLandscape)
        assertEquals(expectedRestY, layout5.restY, 0.01f)
        assertEquals(expectedVpY, layout5.vanishingPointY, 0.01f)
        assertTrue(layout5.visibleWordCount in MIN_WORDS_ON_SCREEN_3D..5)
        assertTrue(layout5.bigFontSp >= MIN_BIG_FONT_3D_SP)
        assertNoNeighbourOverlapUnder85PercentRule(layout5)
    }

    @Test
    fun `landscape 1280x720 anchors VP at 8 percent of safe height, restY at 52 percent, and clock on left half`() {
        val density = 2f
        val insetTop = 24f
        val insetBottom = 24f
        val layout = computeWordFlow3DLayout(
            windowWidthPx = 1280f,
            windowHeightPx = 720f,
            density = density,
            requestedWordsOnScreen = 4,
            insetLeftPx = 0f,
            insetTopPx = insetTop,
            insetRightPx = 0f,
            insetBottomPx = insetBottom,
        )

        val expectedAreaHeight = 720f - insetTop - insetBottom
        val expectedVpY = insetTop + expectedAreaHeight * LANDSCAPE_VP_TOP_FRACTION
        val expectedRestY = 720f * LANDSCAPE_REST_Y_FRACTION

        assertTrue(layout.isLandscape)
        assertEquals(640f, layout.lyricAreaLeftPx, 0.01f)
        assertEquals(1280f, layout.lyricAreaRightPx, 0.01f)
        assertEquals(960f, layout.laneCenterX, 0.01f)
        assertEquals(320f, layout.clockCenterX, 0.01f)
        assertEquals(expectedRestY, layout.clockCenterY, 0.01f)
        assertEquals(expectedRestY, layout.restY, 0.01f)
        assertEquals(expectedVpY, layout.vanishingPointY, 0.01f)
        assertTrue(layout.visibleWordCount >= MIN_WORDS_ON_SCREEN_3D)
        assertNoNeighbourOverlapUnder85PercentRule(layout)
    }

    @Test
    fun `landscape tablet fits all 4 words at default 76 sp without overlap`() {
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
    fun `short screen shrinks clock and falls back cleanly with no overlap`() {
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
        assertTrue(layout.visibleWordCount in MIN_WORDS_ON_SCREEN_3D..4)
        assertNoNeighbourOverlapUnder85PercentRule(layout)
    }

    @Test
    fun `portrait 1080x2400 fits full 84 sp default at 2 words and obeys 85 percent rule at 5 words`() {
        val density = 3f
        val layoutFor5 = computeWordFlow3DLayout(
            windowWidthPx = 1080f,
            windowHeightPx = 2400f,
            density = density,
            requestedWordsOnScreen = 5,
            insetTopPx = 96f,
        )
        assertTrue(layoutFor5.visibleWordCount in MIN_WORDS_ON_SCREEN_3D..5)
        assertTrue(layoutFor5.bigFontSp >= MIN_BIG_FONT_3D_SP)
        assertNoNeighbourOverlapUnder85PercentRule(layoutFor5)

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

    @Test
    fun `depth dust pool preallocates at most 14 particles with bounded sizes and alpha`() {
        val pool = DepthDustPool()
        assertEquals(14, pool.count)
        assertTrue(pool.count <= DEPTH_DUST_POOL_SIZE)
        for (i in 0 until pool.count) {
            assertTrue("Alpha exceeded 35%", pool.peakAlpha[i] in 0.05f..DEPTH_DUST_MAX_ALPHA)
            assertTrue("Dot diameter out of bounds", pool.dotDiameterDp[i] in 1.0f..2.5f)
            assertTrue("Streak length out of bounds", pool.streakLengthDp[i] in 6.0f..10.0f)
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
