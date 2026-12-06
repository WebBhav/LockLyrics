package com.example.ui.lyrics

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private const val SPEED_LINE_COUNT = 14
private const val SPEED_LINE_DURATION_MS = 300

private class PreallocatedSpeedLines(density: Float) {
    val cosTable = FloatArray(SPEED_LINE_COUNT)
    val sinTable = FloatArray(SPEED_LINE_COUNT)
    val startFrac = FloatArray(SPEED_LINE_COUNT)
    val reachFrac = FloatArray(SPEED_LINE_COUNT)
    val peakAlpha = FloatArray(SPEED_LINE_COUNT)
    val strokePx = FloatArray(SPEED_LINE_COUNT)

    init {
        val twoPi = (2.0 * PI).toFloat()
        for (i in 0 until SPEED_LINE_COUNT) {
            // Evenly spaced around 360 degrees with slight deterministic angular variation
            val jitterDeg = ((i * 17) % 9 - 4) * 1.4f
            val angleRad = (i.toFloat() / SPEED_LINE_COUNT) * twoPi + (jitterDeg * PI.toFloat() / 180f)
            cosTable[i] = cos(angleRad)
            sinTable[i] = sin(angleRad)
            startFrac[i] = 0.08f + ((i * 5) % 4) * 0.03f
            reachFrac[i] = 0.68f + ((i * 7) % 5) * 0.06f
            // 30% to 50% alpha
            peakAlpha[i] = 0.30f + ((i * 3) % 5) * 0.05f
            strokePx[i] = (1.1f + (i % 3) * 0.45f) * density
        }
    }
}

/**
 * Optional radial speed-lines burst (OFF by default):
 * Draws 14 thin white lines radiating from `(vanishingPointX, vanishingPointY)` for 300 ms
 * after each word change, growing outward and fading out with 30-50% peak alpha.
 * All line tables are preallocated once; zero heap allocations occur in the draw path.
 * Draws nothing and allocates nothing when [enabled] is `false`.
 */
@Composable
fun SpeedLinesOverlay(
    enabled: Boolean,
    isPlaying: Boolean,
    wordTriggerKey: Int,
    vanishingPointX: Float,
    vanishingPointY: Float,
    modifier: Modifier = Modifier,
) {
    if (!enabled) return

    val density = LocalDensity.current.density
    val lines = remember(density) { PreallocatedSpeedLines(density) }
    val burstProgress = remember { Animatable(1f) }
    var lastTriggerKey by remember { mutableIntStateOf(wordTriggerKey) }

    LaunchedEffect(wordTriggerKey, isPlaying) {
        if (wordTriggerKey == lastTriggerKey) return@LaunchedEffect
        lastTriggerKey = wordTriggerKey
        if (!isPlaying || wordTriggerKey < 0) {
            burstProgress.snapTo(1f)
            return@LaunchedEffect
        }
        burstProgress.snapTo(0f)
        burstProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = SPEED_LINE_DURATION_MS,
                easing = LinearOutSlowInEasing,
            ),
        )
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val p = burstProgress.value
        if (p <= 0.001f || p >= 0.999f) return@Canvas

        val maxRadius = hypot(
            maxOf(vanishingPointX, size.width - vanishingPointX),
            maxOf(vanishingPointY, size.height - vanishingPointY),
        )
        if (maxRadius <= 1f) return@Canvas

        // Quick attack, smooth fade to 0 over the 300 ms burst
        val envelope = minOf(1f, p * 5f) * (1f - p)
        if (envelope <= 0.001f) return@Canvas

        for (i in 0 until SPEED_LINE_COUNT) {
            val baseStart = lines.startFrac[i]
            val reach = lines.reachFrac[i]
            val innerR = maxRadius * (baseStart + reach * 0.42f * p)
            val outerR = maxRadius * (baseStart + 0.05f + reach * p)
            if (outerR <= innerR) continue

            val cosA = lines.cosTable[i]
            val sinA = lines.sinTable[i]
            val x0 = vanishingPointX + cosA * innerR
            val y0 = vanishingPointY + sinA * innerR
            val x1 = vanishingPointX + cosA * outerR
            val y1 = vanishingPointY + sinA * outerR

            drawLine(
                color = Color.White.copy(alpha = lines.peakAlpha[i] * envelope),
                start = Offset(x0, y0),
                end = Offset(x1, y1),
                strokeWidth = lines.strokePx[i],
                cap = StrokeCap.Round,
            )
        }
    }
}
