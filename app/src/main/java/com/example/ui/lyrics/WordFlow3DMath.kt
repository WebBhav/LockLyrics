package com.example.ui.lyrics

import kotlin.math.floor

const val PERSPECTIVE_K = 0.42f
const val DEFAULT_BIG_FONT_PORTRAIT_SP = 84f
const val DEFAULT_BIG_FONT_LANDSCAPE_SP = 76f
const val MIN_BIG_FONT_3D_SP = 40f
const val MAX_BIG_FONT_3D_SP = 104f
const val EMERGENCY_MIN_FONT_3D_SP = 20f
const val MIN_WORDS_ON_SCREEN_3D = 2
const val MAX_WORDS_ON_SCREEN_3D = 5
const val NEIGHBOUR_GAP_MIN_RATIO = 0.85f
const val VP_CLOCK_CLEARANCE_DP = 12f
const val LANDSCAPE_VP_TOP_FRACTION = 0.08f
const val LANDSCAPE_REST_Y_FRACTION = 0.52f
const val WORD_AREA_INSET_FRACTION = 0.05f
const val WORD_FIT_WIDTH_FRACTION = 0.90f
const val WORD_ROTATION_X_DEGREES = -10f
const val CAMERA_DISTANCE_DENSITY_MULTIPLIER = 12f
const val TILT_PARALLAX_MAX_DP = 14f
const val LYRIC_3D_LINE_HEIGHT_MULTIPLIER = 1.0f

val DEPTH_ALPHAS: FloatArray = floatArrayOf(1.00f, 0.90f, 0.72f, 0.55f, 0.40f)
val DEPTH_BLUR_DP: FloatArray = floatArrayOf(0.0f, 0.8f, 1.6f, 2.4f, 3.0f)
val LANE_STAGGER_PATTERN: FloatArray = floatArrayOf(-0.16f, 0.14f, -0.08f, 0.18f)

/**
 * Projected screen-space geometry for a single word at continuous depth [depth].
 */
data class Word3DProjection(
    val depth: Float,
    val scale: Float,
    val centerX: Float,
    val centerY: Float,
    val baselineY: Float,
    val rotationXDeg: Float,
    val alpha: Float,
    val blurDp: Float,
    val leftBoundX: Float,
    val rightBoundX: Float,
)

/**
 * Full-screen layout metrics for the 3D word-flow lock-screen lyrics stage.
 */
data class WordFlow3DLayoutMetrics(
    val isLandscape: Boolean,
    val windowWidthPx: Float,
    val windowHeightPx: Float,
    val laneCenterX: Float,
    val vanishingPointX: Float,
    val vanishingPointY: Float,
    val restY: Float,
    val restBaselineY: Float,
    val lyricAreaLeftPx: Float,
    val lyricAreaRightPx: Float,
    val lyricAreaTopPx: Float,
    val lyricAreaBottomPx: Float,
    val lyricAreaWidthPx: Float,
    val lyricFitWidthPx: Float,
    val clockCenterX: Float,
    val clockCenterY: Float,
    val clockTopY: Float,
    val clockBottomY: Float,
    val clockScale: Float,
    val bigFontSp: Float,
    val bigFontSizePx: Float,
    val bigLineHeightPx: Float,
    val visibleWordCount: Int,
)

/**
 * Perspective scale factor `scale(d) = 1 / (1 + k * d)`.
 * With `k = 0.42`: d=0 -> 1.00, d=1 -> 0.70, d=2 -> 0.54, d=3 -> 0.44, d=4 -> 0.37.
 */
fun depthScale(d: Float, k: Float = PERSPECTIVE_K): Float {
    val safeD = d.coerceAtLeast(0f)
    return 1f / (1f + k * safeD)
}

/**
 * Smoothly interpolated opacity for continuous depth `d`:
 * d0 = 1.00, d1 = 0.90, d2 = 0.72, d3 = 0.55, d4 = 0.40.
 */
fun depthAlpha(d: Float): Float {
    if (d <= 0f) return DEPTH_ALPHAS[0]
    val lastIdx = DEPTH_ALPHAS.lastIndex
    if (d >= lastIdx.toFloat()) {
        val extra = d - lastIdx.toFloat()
        return (DEPTH_ALPHAS[lastIdx] - extra * 0.14f).coerceIn(0f, DEPTH_ALPHAS[lastIdx])
    }
    val lower = floor(d.toDouble()).toInt().coerceIn(0, lastIdx - 1)
    val frac = d - lower.toFloat()
    val a0 = DEPTH_ALPHAS[lower]
    val a1 = DEPTH_ALPHAS[lower + 1]
    return a0 + (a1 - a0) * frac
}

/**
 * Smoothly interpolated depth-of-field blur radius (dp) for continuous depth `d` (API 31+):
 * d0 = 0.0 dp, d1 = 0.8 dp, d2 = 1.6 dp, d3 = 2.4 dp, d4 = 3.0 dp.
 */
fun depthBlurDp(d: Float): Float {
    if (d <= 0f) return DEPTH_BLUR_DP[0]
    val lastIdx = DEPTH_BLUR_DP.lastIndex
    if (d >= lastIdx.toFloat()) return DEPTH_BLUR_DP[lastIdx]
    val lower = floor(d.toDouble()).toInt().coerceIn(0, lastIdx - 1)
    val frac = d - lower.toFloat()
    val b0 = DEPTH_BLUR_DP[lower]
    val b1 = DEPTH_BLUR_DP[lower + 1]
    return b0 + (b1 - b0) * frac
}

/**
 * Deterministic horizontal lane offset fraction of lyric area width for [wordIndex]:
 * `[-0.16, +0.14, -0.08, +0.18]` repeated.
 */
fun laneFraction(wordIndex: Int): Float {
    val size = LANE_STAGGER_PATTERN.size
    val mod = ((wordIndex % size) + size) % size
    return LANE_STAGGER_PATTERN[mod]
}

/**
 * Pure width-fitting helper keeping a single word within 90% of the lyric area width.
 * [measuredWidthAtMaxSpPx] is the measured single-line width of the word at [maxFontSp].
 */
fun computeFittedWordFontSp(
    measuredWidthAtMaxSpPx: Float,
    fitWidthPx: Float,
    maxFontSp: Float,
    minFontSp: Float = EMERGENCY_MIN_FONT_3D_SP,
): Float {
    val safeMax = maxFontSp.coerceAtLeast(minFontSp)
    val safeFit = fitWidthPx.coerceAtLeast(1f)
    if (measuredWidthAtMaxSpPx <= safeFit || measuredWidthAtMaxSpPx <= 1f) {
        return safeMax
    }
    return (safeMax * (safeFit / measuredWidthAtMaxSpPx)).coerceIn(minFontSp, safeMax)
}

/**
 * Projects a word at continuous depth [depth] into screen coordinates, clamping horizontally so
 * its scaled bounds always remain at least 5% inside the lyric area.
 */
fun projectWord3D(
    wordIndex: Int,
    depth: Float,
    laneCenterX: Float,
    vanishingPointY: Float,
    restY: Float,
    lyricAreaWidthPx: Float,
    unscaledWordWidthPx: Float,
    bigFontSizePx: Float = 0f,
    k: Float = PERSPECTIVE_K,
): Word3DProjection {
    val safeD = depth.coerceAtLeast(0f)
    val s = depthScale(safeD, k)
    val y = vanishingPointY + (restY - vanishingPointY) * s
    val lateralRamp = minOf(safeD, 1f)
    val rawLateralPx = laneFraction(wordIndex) * lyricAreaWidthPx * lateralRamp
    val rawX = laneCenterX + rawLateralPx * s

    val areaLeft = laneCenterX - lyricAreaWidthPx * 0.5f
    val areaRight = laneCenterX + lyricAreaWidthPx * 0.5f
    val insetPx = lyricAreaWidthPx * WORD_AREA_INSET_FRACTION
    val minLeft = areaLeft + insetPx
    val maxRight = areaRight - insetPx

    val scaledHalfW = (unscaledWordWidthPx.coerceAtLeast(0f) * s) * 0.5f
    val minCenterX = minLeft + scaledHalfW
    val maxCenterX = maxRight - scaledHalfW
    val clampedX = if (minCenterX <= maxCenterX) {
        rawX.coerceIn(minCenterX, maxCenterX)
    } else {
        laneCenterX
    }

    val baselineY = y + BASELINE_X_HEIGHT_FACTOR * bigFontSizePx * s
    val rotationXDeg = WORD_ROTATION_X_DEGREES * lateralRamp

    return Word3DProjection(
        depth = safeD,
        scale = s,
        centerX = clampedX,
        centerY = y,
        baselineY = baselineY,
        rotationXDeg = rotationXDeg,
        alpha = depthAlpha(safeD),
        blurDp = depthBlurDp(safeD),
        leftBoundX = clampedX - scaledHalfW,
        rightBoundX = clampedX + scaledHalfW,
    )
}

/**
 * Computes portrait or landscape 3D word-flow layout metrics:
 * - Portrait: clock at top center, vanishing point at `(laneCenterX, clockBottomY + 12 dp)`,
 *   `restY` at exact 50% of full window height.
 * - Landscape: lyric area is the whole right half of the window (respecting horizontal & vertical
 *   safe/cutout insets, with no reserved top header band), `VP.y = areaTop + 8% * areaHeight`,
 *   `restY = windowHeight * 0.52`, and clock vertically centered in the left half on that same
 *   `restY` midline.
 * - Auto-fit: solves for the largest font size (default 84 sp portrait / 76 sp landscape,
 *   max 104 sp) such that for every neighbouring pair `(d, d + 1)`,
 *   `y(d) - y(d + 1) >= 0.85 * lineHeight(d + 1)`. If it cannot fit at the 40 sp minimum,
 *   reduces `visibleWordCount` down to minimum 2.
 */
fun computeWordFlow3DLayout(
    windowWidthPx: Float,
    windowHeightPx: Float,
    density: Float,
    requestedWordsOnScreen: Int = 4,
    fontScale: Float = 1f,
    insetLeftPx: Float = 0f,
    insetTopPx: Float = 0f,
    insetRightPx: Float = 0f,
    insetBottomPx: Float = 0f,
    preferredBigFontSp: Float? = null,
): WordFlow3DLayoutMetrics {
    val safeW = windowWidthPx.coerceAtLeast(1f)
    val safeH = windowHeightPx.coerceAtLeast(1f)
    val safeDensity = density.coerceAtLeast(0.5f)
    val spToPx = safeDensity * fontScale.coerceAtLeast(0.5f)
    val isLandscape = safeW > safeH
    val clampedRequested = requestedWordsOnScreen.coerceIn(
        MIN_WORDS_ON_SCREEN_3D,
        MAX_WORDS_ON_SCREEN_3D,
    )

    val defaultBigSp = (
        preferredBigFontSp ?: if (isLandscape) {
            DEFAULT_BIG_FONT_LANDSCAPE_SP
        } else {
            DEFAULT_BIG_FONT_PORTRAIT_SP
        }
        ).coerceIn(MIN_BIG_FONT_3D_SP, MAX_BIG_FONT_3D_SP)

    val vpClearancePx = VP_CLOCK_CLEARANCE_DP * safeDensity

    // Natural unscaled clock dimensions (date ~19 sp + 2 dp gap + serif time ~68 sp)
    val naturalClockHeightPx = (19f + 68f) * spToPx + 2f * safeDensity
    val naturalClockWidthPx = 200f * spToPx

    val restY: Float
    val laneCenterX: Float
    val lyricAreaLeftPx: Float
    val lyricAreaRightPx: Float
    val lyricAreaTopPx: Float
    val lyricAreaBottomPx: Float
    val lyricAreaWidthPx: Float
    val clockCenterX: Float
    val clockCenterY: Float
    val clockTopY: Float
    val clockBottomY: Float
    val clockScale: Float
    val vanishingPointY: Float

    if (!isLandscape) {
        restY = safeH * 0.5f
        laneCenterX = safeW * 0.5f
        val halfSafeWidth = minOf(
            (laneCenterX - insetLeftPx).coerceAtLeast(1f),
            (safeW - insetRightPx - laneCenterX).coerceAtLeast(1f),
        )
        lyricAreaWidthPx = halfSafeWidth * 2f
        lyricAreaLeftPx = laneCenterX - halfSafeWidth
        lyricAreaRightPx = laneCenterX + halfSafeWidth
        lyricAreaTopPx = insetTopPx.coerceIn(0f, safeH - 1f)
        lyricAreaBottomPx = (safeH - insetBottomPx).coerceIn(lyricAreaTopPx + 1f, safeH)

        // Keep clock at top center; shrink clock on very short portrait screens so 3D flow retains room
        val minFlowHeightFor2AtMinSp =
            (MIN_BIG_FONT_3D_SP * spToPx * LYRIC_3D_LINE_HEIGHT_MULTIPLIER * NEIGHBOUR_GAP_MIN_RATIO) /
                PERSPECTIVE_K
        val preferredClockTopY = insetTopPx + 18f * safeDensity
        val maxClockBottomY = (restY - minFlowHeightFor2AtMinSp - vpClearancePx)
            .coerceAtLeast(insetTopPx + 24f * safeDensity)
        clockTopY = preferredClockTopY.coerceAtMost(
            (maxClockBottomY - 36f * safeDensity).coerceAtLeast(insetTopPx)
        )
        val availableClockHeightPx = (maxClockBottomY - clockTopY).coerceAtLeast(24f * safeDensity)
        clockScale = (availableClockHeightPx / naturalClockHeightPx).coerceIn(0.40f, 1.0f)
        clockBottomY = clockTopY + naturalClockHeightPx * clockScale
        clockCenterX = safeW * 0.5f
        clockCenterY = clockTopY + naturalClockHeightPx * clockScale * 0.5f
        vanishingPointY = clockBottomY + vpClearancePx
    } else {
        // Landscape: whole right half between safe insets; clock centered in left half on restY
        val safeLeft = insetLeftPx.coerceIn(0f, safeW * 0.4f)
        val safeRight = (safeW - insetRightPx).coerceIn(safeLeft + 2f, safeW)
        val balancedMid = safeLeft + (safeRight - safeLeft) * 0.5f
        lyricAreaLeftPx = maxOf(safeW * 0.5f, balancedMid).coerceAtMost(safeRight - 1f)
        lyricAreaRightPx = safeRight
        lyricAreaWidthPx = (lyricAreaRightPx - lyricAreaLeftPx).coerceAtLeast(1f)
        laneCenterX = lyricAreaLeftPx + lyricAreaWidthPx * 0.5f

        lyricAreaTopPx = insetTopPx.coerceIn(0f, safeH * 0.4f)
        lyricAreaBottomPx = (safeH - insetBottomPx).coerceIn(lyricAreaTopPx + 1f, safeH)
        val areaHeight = (lyricAreaBottomPx - lyricAreaTopPx).coerceAtLeast(1f)

        vanishingPointY = lyricAreaTopPx + areaHeight * LANDSCAPE_VP_TOP_FRACTION
        restY = safeH * LANDSCAPE_REST_Y_FRACTION

        val leftHalfWidth = (lyricAreaLeftPx - safeLeft).coerceAtLeast(1f)
        clockCenterX = safeLeft + leftHalfWidth * 0.5f
        clockCenterY = restY

        val scaleByWidth = (leftHalfWidth * 0.85f) / naturalClockWidthPx
        val scaleByHeight = (areaHeight * 0.70f) / naturalClockHeightPx
        clockScale = minOf(scaleByWidth, scaleByHeight).coerceIn(0.45f, 1.0f)
        clockTopY = restY - (naturalClockHeightPx * clockScale * 0.5f)
        clockBottomY = restY + (naturalClockHeightPx * clockScale * 0.5f)
    }

    val availableVerticalPx = (restY - vanishingPointY).coerceAtLeast(1f)

    // Auto-fit font size and visible word count under the 85% neighbour-gap invariant:
    // For neighbouring depths (d, d+1):
    //   y(d) - y(d+1) >= 0.85 * lineHeight(d+1)
    // Since (scale(d) - scale(d+1)) / scale(d+1) = k / (1 + k * d), the tightest pair is
    // d = count - 2, giving maxLineHeightPx = availableVerticalPx * k / (0.85 * (1 + k * (count - 2))).
    var chosenCount = MIN_WORDS_ON_SCREEN_3D
    var chosenFontSp = EMERGENCY_MIN_FONT_3D_SP
    var foundAtMinFont = false

    for (candidateCount in clampedRequested downTo MIN_WORDS_ON_SCREEN_3D) {
        val farthestPairIndex = (candidateCount - 2).coerceAtLeast(0)
        val maxLineHeightPx = (availableVerticalPx * PERSPECTIVE_K) /
            (NEIGHBOUR_GAP_MIN_RATIO * (1f + PERSPECTIVE_K * farthestPairIndex))
        val maxFittingSp = maxLineHeightPx / (LYRIC_3D_LINE_HEIGHT_MULTIPLIER * spToPx)
        if (maxFittingSp >= MIN_BIG_FONT_3D_SP) {
            chosenCount = candidateCount
            chosenFontSp = minOf(defaultBigSp, maxFittingSp).coerceIn(
                MIN_BIG_FONT_3D_SP,
                MAX_BIG_FONT_3D_SP,
            )
            foundAtMinFont = true
            break
        }
    }

    if (!foundAtMinFont) {
        chosenCount = MIN_WORDS_ON_SCREEN_3D
        val maxLineHeightFor2 = (availableVerticalPx * PERSPECTIVE_K) / NEIGHBOUR_GAP_MIN_RATIO
        val maxFittingSp = maxLineHeightFor2 / (LYRIC_3D_LINE_HEIGHT_MULTIPLIER * spToPx)
        chosenFontSp = maxFittingSp.coerceIn(EMERGENCY_MIN_FONT_3D_SP, defaultBigSp)
    }

    val bigFontSizePx = chosenFontSp * spToPx
    val bigLineHeightPx = bigFontSizePx * LYRIC_3D_LINE_HEIGHT_MULTIPLIER
    val restBaselineY = restY + BASELINE_X_HEIGHT_FACTOR * bigFontSizePx

    return WordFlow3DLayoutMetrics(
        isLandscape = isLandscape,
        windowWidthPx = safeW,
        windowHeightPx = safeH,
        laneCenterX = laneCenterX,
        vanishingPointX = laneCenterX,
        vanishingPointY = vanishingPointY,
        restY = restY,
        restBaselineY = restBaselineY,
        lyricAreaLeftPx = lyricAreaLeftPx,
        lyricAreaRightPx = lyricAreaRightPx,
        lyricAreaTopPx = lyricAreaTopPx,
        lyricAreaBottomPx = lyricAreaBottomPx,
        lyricAreaWidthPx = lyricAreaWidthPx,
        lyricFitWidthPx = lyricAreaWidthPx * WORD_FIT_WIDTH_FRACTION,
        clockCenterX = clockCenterX,
        clockCenterY = clockCenterY,
        clockTopY = clockTopY,
        clockBottomY = clockBottomY,
        clockScale = clockScale,
        bigFontSp = chosenFontSp,
        bigFontSizePx = bigFontSizePx,
        bigLineHeightPx = bigLineHeightPx,
        visibleWordCount = chosenCount,
    )
}
