package com.example.data.model

import android.graphics.Bitmap
import android.os.SystemClock

data class NowPlaying(
    val packageName: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0L,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val lastPositionUpdateTime: Long = 0L,
    val playbackSpeed: Float = 1f,
    val albumArt: Bitmap? = null,
    val isrc: String = "",
) {
    val hasTrack: Boolean
        get() = title.isNotBlank()

    /**
     * Estimates the current playback position in milliseconds using elapsedRealtime delta.
     */
    fun estimatedPositionMs(nowElapsedRealtime: Long = SystemClock.elapsedRealtime()): Long {
        if (!hasTrack) return 0L
        val raw = if (isPlaying && lastPositionUpdateTime > 0L) {
            val elapsedMs = (nowElapsedRealtime - lastPositionUpdateTime).coerceAtLeast(0L)
            val speed = if (playbackSpeed > 0f) playbackSpeed else 1f
            positionMs + (elapsedMs * speed).toLong()
        } else {
            positionMs
        }
        val clampedLow = raw.coerceAtLeast(0L)
        return if (durationMs > 0L) clampedLow.coerceAtMost(durationMs) else clampedLow
    }

    companion object {
        val Empty = NowPlaying()
    }
}
