package com.example.ui.lyrics

import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.SweepGradient
import android.os.Build
import android.view.RoundedCorner
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlin.math.atan2
import kotlinx.coroutines.isActive

private const val BASE_LAP_SECONDS = 7.0f
private const val LINE_BOOST_DURATION_SEC = 1.0f
private const val LINE_BOOST_EXTRA_MULTIPLIER = 0.75f
private const val MINIMUM_VISIBLE_ARC_DEGREES = 156f

// Always-on base outline (~35% alpha) and ~16 dp soft inward bleed (~8% peak cumulative alpha)
private const val BASE_OUTLINE_STROKE_DP = 2.5f
private const val BASE_OUTLINE_ALPHA = (0.35f * 255f).toInt()
private val BASE_INWARD_BLEED_WIDTHS_DP = floatArrayOf(32f, 24f, 16f, 8f) // clipped half = 16, 12, 8, 4 dp
private val BASE_INWARD_BLEED_ALPHAS = intArrayOf(
    (0.015f * 255f).toInt(),
    (0.020f * 255f).toInt(),
    (0.025f * 255f).toInt(),
    (0.028f * 255f).toInt(),
)

// Travelling arc 4-layer border stroke widths (dp) and alphas — no BlurMaskFilter
private val GLOW_STROKE_WIDTHS_DP = floatArrayOf(18f, 12f, 6f, 2.5f)
private val GLOW_STROKE_ALPHAS = intArrayOf(
    (0.06f * 255f).toInt(),
    (0.12f * 255f).toInt(),
    (0.28f * 255f).toInt(),
    (0.90f * 255f).toInt(),
)

// Soft inward bleed (~24 dp inward from the clipped border along the travelling arc)
private val ARC_INWARD_BLEED_WIDTHS_DP = floatArrayOf(48f, 36f, 24f, 14f)
private val ARC_INWARD_BLEED_ALPHAS = intArrayOf(
    (0.012f * 255f).toInt(),
    (0.022f * 255f).toInt(),
    (0.038f * 255f).toInt(),
    (0.060f * 255f).toInt(),
)

/**
 * Pure geometry helper returning the minimum angular sweep (in degrees around the screen center)
 * required so the lit arc always exceeds the angle subtended by the longest side plus 20 degrees,
 * guaranteeing at least two adjacent sides of the screen are illuminated simultaneously.
 *
 * Example: for 1080 x 2400, the vertical edge subtends 2 * atan2(2400, 1080) ≈ 131.54°,
 * so this function returns ≈ 151.54°.
 */
fun minArcDegrees(widthPx: Float, heightPx: Float): Float {
    if (widthPx <= 0f || heightPx <= 0f) return MINIMUM_VISIBLE_ARC_DEGREES
    val longest = maxOf(widthPx, heightPx).toDouble()
    val shortest = minOf(widthPx, heightPx).toDouble()
    val longestSideSpanDeg = Math.toDegrees(2.0 * atan2(longest, shortest)).toFloat()
    return (longestSideSpanDeg + 20f).coerceAtMost(360f)
}

private data class DisplayCornerRadiiPx(
    val topLeft: Float,
    val topRight: Float,
    val bottomRight: Float,
    val bottomLeft: Float,
)

private fun resolveDisplayCornerRadiiPx(
    view: View,
    fallbackRadiusPx: Float,
): DisplayCornerRadiiPx {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val insets = view.rootWindowInsets
        if (insets != null) {
            val tl = insets.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius?.toFloat()
            val tr = insets.getRoundedCorner(RoundedCorner.POSITION_TOP_RIGHT)?.radius?.toFloat()
            val br = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)?.radius?.toFloat()
            val bl = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius?.toFloat()
            val maxKnown = listOfNotNull(tl, tr, br, bl).maxOrNull() ?: 0f
            if (maxKnown > 0f) {
                return DisplayCornerRadiiPx(
                    topLeft = tl ?: maxKnown,
                    topRight = tr ?: maxKnown,
                    bottomRight = br ?: maxKnown,
                    bottomLeft = bl ?: maxKnown,
                )
            }
        }
    }
    return DisplayCornerRadiiPx(
        topLeft = fallbackRadiusPx,
        topRight = fallbackRadiusPx,
        bottomRight = fallbackRadiusPx,
        bottomLeft = fallbackRadiusPx,
    )
}

private class EdgeGlowRenderer {
    // Full-screen outer physical boundary (used to clip inward bleeds strictly inside the rounded screen)
    val outerClipPath = Path()
    // Base outline path inset by half its stroke width so outer edge touches 0..W, 0..H cleanly
    val baseOutlinePath = Path()
    // Preallocated concentric paths for the 4 travelling glow strokes (each inset by half its stroke width)
    val glowLayerPaths = Array(GLOW_STROKE_WIDTHS_DP.size) { Path() }

    private val scratchRect = RectF()
    private val scratchRadii = FloatArray(8)
    private val shaderMatrix = Matrix()

    private var cachedWidth = -1f
    private var cachedHeight = -1f
    private var cachedDensity = -1f
    private var cachedTl = -1f
    private var cachedTr = -1f
    private var cachedBr = -1f
    private var cachedBl = -1f

    private var cachedShaderCx = -1f
    private var cachedShaderCy = -1f
    private var cachedShaderArcDeg = -1f
    private var cachedShaderColor = 0
    var sweepShader: SweepGradient? = null
        private set

    var centerX: Float = 0f
        private set
    var centerY: Float = 0f
        private set
    var arcSpanDegrees: Float = MINIMUM_VISIBLE_ARC_DEGREES
        private set

    var rotationDegrees: Float = -90f
    var boostRemainingSec: Float = 0f

    val baseOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }

    val sweepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    fun triggerLineBoost() {
        boostRemainingSec = LINE_BOOST_DURATION_SEC
    }

    fun step(dtSec: Float) {
        if (dtSec <= 0f) return
        val clampedDt = dtSec.coerceAtMost(0.05f)
        val speedMultiplier = if (boostRemainingSec > 0f) {
            val fraction = (boostRemainingSec / LINE_BOOST_DURATION_SEC).coerceIn(0f, 1f)
            boostRemainingSec = (boostRemainingSec - clampedDt).coerceAtLeast(0f)
            1f + LINE_BOOST_EXTRA_MULTIPLIER * fraction * fraction
        } else {
            1f
        }
        rotationDegrees = (rotationDegrees + (360f / BASE_LAP_SECONDS) * clampedDt * speedMultiplier) % 360f
    }

    fun ensureGeometryAndShader(
        width: Float,
        height: Float,
        densityPx: Float,
        radii: DisplayCornerRadiiPx,
        tintRgb: Int,
    ) {
        val geometryChanged = width != cachedWidth ||
            height != cachedHeight ||
            densityPx != cachedDensity ||
            radii.topLeft != cachedTl ||
            radii.topRight != cachedTr ||
            radii.bottomRight != cachedBr ||
            radii.bottomLeft != cachedBl

        if (geometryChanged) {
            cachedWidth = width
            cachedHeight = height
            cachedDensity = densityPx
            cachedTl = radii.topLeft
            cachedTr = radii.topRight
            cachedBr = radii.bottomRight
            cachedBl = radii.bottomLeft

            centerX = width * 0.5f
            centerY = height * 0.5f
            // Always cover at least longestSide + 20°, guaranteeing >= 2 adjacent sides lit
            arcSpanDegrees = maxOf(MINIMUM_VISIBLE_ARC_DEGREES, minArcDegrees(width, height))
                .coerceAtMost(350f)

            // Outer physical screen rounded rect (zero margin — hugs all four physical edges)
            buildInsetRoundRect(outerClipPath, width, height, 0f, radii)

            // Always-on base outline inset by half its stroke width so it is never clipped
            val baseHalfStroke = (BASE_OUTLINE_STROKE_DP * densityPx) * 0.5f
            buildInsetRoundRect(baseOutlinePath, width, height, baseHalfStroke, radii)

            // Each travelling glow stroke inset by half its own stroke width so outer edge hugs 0..W, 0..H
            for (i in GLOW_STROKE_WIDTHS_DP.indices) {
                val halfStroke = (GLOW_STROKE_WIDTHS_DP[i] * densityPx) * 0.5f
                buildInsetRoundRect(glowLayerPaths[i], width, height, halfStroke, radii)
            }
        }

        val shaderNeedsRebuild = sweepShader == null ||
            centerX != cachedShaderCx ||
            centerY != cachedShaderCy ||
            arcSpanDegrees != cachedShaderArcDeg ||
            tintRgb != cachedShaderColor

        if (shaderNeedsRebuild) {
            cachedShaderCx = centerX
            cachedShaderCy = centerY
            cachedShaderArcDeg = arcSpanDegrees
            cachedShaderColor = tintRgb

            val spanFrac = (arcSpanDegrees / 360f).coerceIn(0.10f, 0.96f)
            val rgbOnly = tintRgb and 0x00FFFFFF
            val colors = intArrayOf(
                0x00000000 or rgbOnly, // 0: start of tail (transparent)
                (0x1E shl 24) or rgbOnly, // soft tail entry
                (0x66 shl 24) or rgbOnly, // rising mid-tail
                (0xC8 shl 24) or rgbOnly, // bright leading shoulder
                (0xFF shl 24) or rgbOnly, // luminous white-tinted head
                (0x00 shl 24) or rgbOnly, // clean drop after head
                0x00000000 or rgbOnly, // remainder of perimeter unlit
            )
            val positions = floatArrayOf(
                0.0f,
                spanFrac * 0.14f,
                spanFrac * 0.45f,
                spanFrac * 0.78f,
                spanFrac * 0.94f,
                spanFrac,
                1.0f,
            )

            sweepShader = SweepGradient(centerX, centerY, colors, positions)
            sweepPaint.shader = sweepShader
        }
    }

    fun updateShaderRotation() {
        val shader = sweepShader ?: return
        shaderMatrix.setRotate(rotationDegrees, centerX, centerY)
        shader.setLocalMatrix(shaderMatrix)
    }

    private fun buildInsetRoundRect(
        targetPath: Path,
        width: Float,
        height: Float,
        insetPx: Float,
        radii: DisplayCornerRadiiPx,
    ) {
        val clampedInset = insetPx.coerceAtMost(minOf(width, height) * 0.45f)
        val left = clampedInset
        val top = clampedInset
        val right = (width - clampedInset).coerceAtLeast(left + 1f)
        val bottom = (height - clampedInset).coerceAtLeast(top + 1f)
        val maxR = minOf(right - left, bottom - top) * 0.5f

        val tl = (radii.topLeft - clampedInset).coerceIn(0f, maxR)
        val tr = (radii.topRight - clampedInset).coerceIn(0f, maxR)
        val br = (radii.bottomRight - clampedInset).coerceIn(0f, maxR)
        val bl = (radii.bottomLeft - clampedInset).coerceIn(0f, maxR)

        scratchRadii[0] = tl
        scratchRadii[1] = tl
        scratchRadii[2] = tr
        scratchRadii[3] = tr
        scratchRadii[4] = br
        scratchRadii[5] = br
        scratchRadii[6] = bl
        scratchRadii[7] = bl

        scratchRect.set(left, top, right, bottom)
        targetPath.reset()
        targetPath.addRoundRect(scratchRect, scratchRadii, Path.Direction.CW)
    }
}

/**
 * Full-screen physical-edge glow overlay (placed as the top layer of the root Box, outside all
 * padding and windowInsetsPadding):
 * - Hugs all four physical screen edges in both portrait and landscape using real display corner
 *   radii from `rootWindowInsets.getRoundedCorner(...)` on API 31+ (40 dp fallback on API < 31)
 * - Always-on base outline (~35% alpha) + ~16 dp soft inward bleed (~8% peak alpha) on all 4 sides
 * - Brighter rotating SweepGradient arc on top spanning >= [minArcDegrees] (>= 2 adjacent sides)
 * - Every stroke inset by half its stroke width so nothing is clipped by the physical screen edge
 * - Zero draw-path allocations; pauses when playback is paused or screen is off
 */
@Composable
fun EdgeFlashOverlay(
    enabled: Boolean,
    isPlaying: Boolean,
    lineTriggerKey: Int,
    cornerRadiusDp: Float,
    tintColor: Color,
    modifier: Modifier = Modifier,
) {
    if (!enabled) return

    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val isResumed = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    val shouldAnimate = isPlaying && isResumed

    val density = LocalDensity.current
    val densityPx = density.density
    val view = LocalView.current

    val renderer = remember { EdgeGlowRenderer() }
    var frameTick by remember { mutableLongStateOf(0L) }
    var layoutNonce by remember { mutableIntStateOf(0) }

    // Re-read real display corner radii after view attach and orientation/layout changes
    DisposableEffect(view) {
        val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            layoutNonce++
        }
        view.addOnLayoutChangeListener(listener)
        onDispose {
            view.removeOnLayoutChangeListener(listener)
        }
    }

    LaunchedEffect(lineTriggerKey) {
        if (lineTriggerKey >= 0) {
            renderer.triggerLineBoost()
        }
    }

    LaunchedEffect(shouldAnimate, renderer) {
        if (!shouldAnimate) return@LaunchedEffect
        var lastNanos = 0L
        while (isActive) {
            withFrameNanos { nowNanos ->
                if (lastNanos != 0L) {
                    renderer.step((nowNanos - lastNanos) * 1e-9f)
                }
                lastNanos = nowNanos
                frameTick = nowNanos
            }
        }
    }

    // Do not draw while screen is off / activity stopped
    if (!isResumed) return

    val fallbackCornerRadiusPx = cornerRadiusDp * densityPx
    val displayRadii = remember(view, layoutNonce, fallbackCornerRadiusPx) {
        resolveDisplayCornerRadiiPx(view, fallbackCornerRadiusPx)
    }
    val tintRgb = tintColor.toArgb() and 0x00FFFFFF

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .testTag("edge_glow_overlay"),
    ) {
        @Suppress("UNUSED_VARIABLE")
        val tick = frameTick

        if (size.width <= 0f || size.height <= 0f) return@Canvas

        renderer.ensureGeometryAndShader(
            width = size.width,
            height = size.height,
            densityPx = densityPx,
            radii = displayRadii,
            tintRgb = tintRgb,
        )
        renderer.updateShaderRotation()

        val outerClipPath = renderer.outerClipPath
        val baseOutlinePath = renderer.baseOutlinePath
        val glowLayerPaths = renderer.glowLayerPaths
        val basePaint = renderer.baseOutlinePaint
        val sweepPaint = renderer.sweepPaint

        drawIntoCanvas { canvas ->
            val nativeCanvas = canvas.nativeCanvas

            // 1. Always-on ~16 dp soft inward bleed (~8% peak cumulative alpha) along every side
            nativeCanvas.save()
            nativeCanvas.clipPath(outerClipPath)
            for (i in BASE_INWARD_BLEED_WIDTHS_DP.indices) {
                basePaint.color = (BASE_INWARD_BLEED_ALPHAS[i] shl 24) or tintRgb
                basePaint.strokeWidth = BASE_INWARD_BLEED_WIDTHS_DP[i] * densityPx
                nativeCanvas.drawPath(outerClipPath, basePaint)
            }

            // 2. Soft ~24 dp inward bleed along the travelling arc, clipped inside physical display
            for (i in ARC_INWARD_BLEED_WIDTHS_DP.indices) {
                sweepPaint.strokeWidth = ARC_INWARD_BLEED_WIDTHS_DP[i] * densityPx
                sweepPaint.alpha = ARC_INWARD_BLEED_ALPHAS[i]
                nativeCanvas.drawPath(outerClipPath, sweepPaint)
            }
            nativeCanvas.restore()

            // 3. Always-on base outline (~35% alpha) hugging all four physical edges (inset by half width)
            basePaint.color = (BASE_OUTLINE_ALPHA shl 24) or tintRgb
            basePaint.strokeWidth = BASE_OUTLINE_STROKE_DP * densityPx
            nativeCanvas.drawPath(baseOutlinePath, basePaint)

            // 4. Travelling arc 4-layer border strokes on top (brighter), each inset by half stroke width
            for (i in GLOW_STROKE_WIDTHS_DP.indices) {
                sweepPaint.strokeWidth = GLOW_STROKE_WIDTHS_DP[i] * densityPx
                sweepPaint.alpha = GLOW_STROKE_ALPHAS[i]
                nativeCanvas.drawPath(glowLayerPaths[i], sweepPaint)
            }
        }
    }
}
