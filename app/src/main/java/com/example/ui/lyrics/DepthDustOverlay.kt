package com.example.ui.lyrics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

const val DEPTH_DUST_POOL_SIZE = 14
const val DEPTH_DUST_DURATION_MS = 400L
const val DEPTH_DUST_MAX_ALPHA = 0.35f

/**
 * Preallocated primitive-array pool for at most 14 tiny depth-dust particles (dots + a few short
 * streaks) that burst outward from the vanishing point for 400 ms whenever a word advances.
 * Zero heap allocations occur in the draw path.
 */
internal class DepthDustPool {
    val count: Int = DEPTH_DUST_POOL_SIZE
    val cosAngle = FloatArray(DEPTH_DUST_POOL_SIZE)
    val sinAngle = FloatArray(DEPTH_DUST_POOL_SIZE)
    val startFrac = FloatArray(DEPTH_DUST_POOL_SIZE)
    val travelFrac = FloatArray(DEPTH_DUST_POOL_SIZE)
    val isStreak = BooleanArray(DEPTH_DUST_POOL_SIZE)
    val dotDiameterDp = FloatArray(DEPTH_DUST_POOL_SIZE)
    val streakLengthDp = FloatArray(DEPTH_DUST_POOL_SIZE)
    val peakAlpha = FloatArray(DEPTH_DUST_POOL_SIZE)
    val delayFrac = FloatArray(DEPTH_DUST_POOL_SIZE)

    init {
        val twoPi = (2.0 * PI).toFloat()
        for (i in 0 until DEPTH_DUST_POOL_SIZE) {
            // Evenly spread around the vanishing point with subtle deterministic jitter
            val baseAngle = (i.toFloat() / DEPTH_DUST_POOL_SIZE.toFloat()) * twoPi
            val jitter = (((i * 37) % 11) - 5) * 0.045f
            val angle = baseAngle + jitter
            cosAngle[i] = cos(angle)
            sinAngle[i] = sin(angle)

            startFrac[i] = 0.025f + ((i * 19) % 7) * 0.011f
            travelFrac[i] = 0.56f + ((i * 29) % 10) * 0.042f

            // 4 short streaks (6..10 dp) mixed with 10 tiny dots (1..2.5 dp)
            val streak = (i == 2 || i == 6 || i == 9 || i == 13)
            isStreak[i] = streak
            dotDiameterDp[i] = 1.0f + ((i * 23) % 9) * 0.14f // grows up to ~1.2..2.5 dp
            streakLengthDp[i] = 6.0f + ((i * 17) % 5) * 0.85f // grows up to ~6.6..10.0 dp
            peakAlpha[i] = (0.18f + ((i * 13) % 8) * 0.024f).coerceAtMost(DEPTH_DUST_MAX_ALPHA)
            delayFrac[i] = ((i * 7) % 5) * 0.032f
        }
    }
}

/**
 * Draws at most 14 tiny depth-dust particles (dots + short streaks) bursting outward from
 * `(vanishingPointX, vanishingPointY)` over 400 ms on each word advance.
 * Driven by the shared animation clock in [KineticLyricsScreen] via [burstProgress] (`0f..1f`).
 * Draws nothing when disabled, paused, or outside an active burst.
 */
@Composable
fun DepthDustOverlay(
    enabled: Boolean,
    isPlaying: Boolean,
    burstProgress: Float,
    burstSeed: Int,
    vanishingPointX: Float,
    vanishingPointY: Float,
    paletteTint: Color,
    modifier: Modifier = Modifier,
) {
    if (!enabled || !isPlaying || burstProgress <= 0f || burstProgress >= 1f) return

    val pool = remember { DepthDustPool() }
    val particleColor = remember(paletteTint) {
        lerp(Color.White, paletteTint, 0.28f)
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .testTag("depth_dust_overlay"),
    ) {
        if (size.width <= 1f || size.height <= 1f) return@Canvas
        val p = burstProgress
        if (p <= 0f || p >= 1f) return@Canvas

        val vpX = vanishingPointX.coerceIn(0f, size.width)
        val vpY = vanishingPointY.coerceIn(0f, size.height)

        // Furthest distance from VP to any screen corner so particles travel toward edges
        val dxLeft = vpX
        val dxRight = size.width - vpX
        val dyTop = vpY
        val dyBottom = size.height - vpY
        val maxEdgeDist = hypot(
            maxOf(dxLeft, dxRight).toDouble(),
            maxOf(dyTop, dyBottom).toDouble(),
        ).toFloat().coerceAtLeast(1f)

        // Deterministic per-word angle rotation computed once per frame (zero allocations)
        val seedRotation = (burstSeed * 1.17f)
        val cosRot = cos(seedRotation)
        val sinRot = sin(seedRotation)

        val densityPx = density

        for (i in 0 until pool.count) {
            val delay = pool.delayFrac[i]
            val span = (1f - delay).coerceAtLeast(0.1f)
            val localP = ((p - delay) / span).coerceIn(0f, 1f)
            if (localP <= 0f || localP >= 1f) continue

            // Cubic ease-out radial travel from near VP outward toward edges
            val inv = 1f - localP
            val eased = 1f - inv * inv * inv

            // Smooth fade-in then fade to zero before 400 ms ends; capped at 35% alpha
            val fadeIn = (localP / 0.14f).coerceIn(0f, 1f)
            val fadeOut = inv * inv
            val alpha = (pool.peakAlpha[i] * fadeIn * fadeOut).coerceIn(0f, DEPTH_DUST_MAX_ALPHA)
            if (alpha <= 0.004f) continue

            // Rotate precomputed unit direction vector by seedRotation without extra trig calls
            val baseCos = pool.cosAngle[i]
            val baseSin = pool.sinAngle[i]
            val dirX = baseCos * cosRot - baseSin * sinRot
            val dirY = baseSin * cosRot + baseCos * sinRot

            val startR = maxEdgeDist * pool.startFrac[i]
            val endR = maxEdgeDist * pool.travelFrac[i]
            val currentR = startR + (endR - startR) * eased

            val cx = vpX + dirX * currentR
            val cy = vpY + dirY * currentR

            if (cx < -32f || cx > size.width + 32f || cy < -32f || cy > size.height + 32f) {
                continue
            }

            // Grow slightly as the particle travels closer toward the screen edges
            val growth = 0.85f + 0.30f * eased
            val colorWithAlpha = particleColor.copy(alpha = alpha)

            if (pool.isStreak[i]) {
                val streakLenPx = (pool.streakLengthDp[i] * growth).coerceIn(6f, 10f) * densityPx
                val tailR = (currentR - streakLenPx).coerceAtLeast(startR * 0.5f)
                val tx = vpX + dirX * tailR
                val ty = vpY + dirY * tailR
                drawLine(
                    color = colorWithAlpha,
                    start = Offset(tx, ty),
                    end = Offset(cx, cy),
                    strokeWidth = (1.35f * densityPx),
                    cap = StrokeCap.Round,
                )
            } else {
                val radiusPx = ((pool.dotDiameterDp[i] * growth).coerceIn(1f, 2.5f) * 0.5f) * densityPx
                drawCircle(
                    color = colorWithAlpha,
                    radius = radiusPx,
                    center = Offset(cx, cy),
                )
            }
        }
    }
}
