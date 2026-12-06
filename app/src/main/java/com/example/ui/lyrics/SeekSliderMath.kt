package com.example.ui.lyrics

import kotlin.math.abs
import kotlin.math.roundToLong

const val SEEK_SLIDER_TICK_INTERVAL_MS = 250L
const val SEEK_TARGET_TOLERANCE_MS = 1_500L
const val SEEK_TARGET_HOLD_TIMEOUT_MS = 800L

/**
 * Formats a playback timestamp in milliseconds as `m:ss` (e.g. `0 -> "0:00"`, `65_000 -> "1:05"`,
 * `3_600_000 -> "60:00"`). Negative values are clamped to `"0:00"`.
 */
fun formatTime(ms: Long): String {
    val safeMs = ms.coerceAtLeast(0L)
    val totalSeconds = safeMs / 1_000L
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    val secPart = if (seconds < 10L) "0$seconds" else seconds.toString()
    return "$minutes:$secPart"
}

/**
 * Converts a normalized slider fraction (`0f..1f`) into a clamped playback position in milliseconds
 * within `0L..durationMs`. Returns `0L` if [durationMs] is non-positive or [fraction] is NaN.
 */
fun fractionToPositionMs(fraction: Float, durationMs: Long): Long {
    if (durationMs <= 0L || fraction.isNaN()) return 0L
    val clamped = fraction.coerceIn(0f, 1f)
    return (clamped.toDouble() * durationMs.toDouble())
        .roundToLong()
        .coerceIn(0L, durationMs)
}

/**
 * Converts a playback position in milliseconds into a clamped normalized slider fraction (`0f..1f`).
 * Returns `0f` if [durationMs] is non-positive.
 */
fun positionToFraction(positionMs: Long, durationMs: Long): Float {
    if (durationMs <= 0L) return 0f
    val clampedPos = positionMs.coerceIn(0L, durationMs)
    return (clampedPos.toDouble() / durationMs.toDouble())
        .toFloat()
        .coerceIn(0f, 1f)
}

/**
 * Decides whether the seek slider should keep displaying [targetPositionMs] after a user seek so
 * the thumb does not snap back to the stale pre-seek position while the media player catches up.
 *
 * Returns `true` only while [elapsedSinceSeekMs] is within `[0, holdTimeoutMs)` AND the player's
 * [reportedPositionMs] is still further than [toleranceMs] away from [targetPositionMs].
 */
fun shouldHoldSeekTarget(
    targetPositionMs: Long,
    reportedPositionMs: Long,
    elapsedSinceSeekMs: Long,
    toleranceMs: Long = SEEK_TARGET_TOLERANCE_MS,
    holdTimeoutMs: Long = SEEK_TARGET_HOLD_TIMEOUT_MS,
): Boolean {
    if (elapsedSinceSeekMs < 0L || elapsedSinceSeekMs >= holdTimeoutMs) return false
    return abs(reportedPositionMs - targetPositionMs) > toleranceMs
}
