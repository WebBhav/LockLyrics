package com.example.domain.sync

import com.example.domain.lyrics.LyricLine

/**
 * Computes exact player seek timestamps when stepping to the previous or next lyric line,
 * compensating for the active song's timing offset (`targetLine.timeMs - songOffsetMs`).
 */
object LyricLineNavigator {

    /**
     * Returns the player position (ms) to seek to for the previous lyric line, or `null` if unavailable.
     */
    fun previousLineSeekTargetMs(
        lines: List<LyricLine>,
        currentIndex: Int,
        songOffsetMs: Int,
    ): Long? {
        if (lines.isEmpty()) return null
        val targetIndex = when {
            currentIndex > 0 -> currentIndex - 1
            currentIndex == 0 -> 0
            else -> return null
        }
        return (lines[targetIndex].timeMs - songOffsetMs).coerceAtLeast(0L)
    }

    /**
     * Returns the player position (ms) to seek to for the next lyric line, or `null` if already
     * at or past the last line.
     */
    fun nextLineSeekTargetMs(
        lines: List<LyricLine>,
        currentIndex: Int,
        songOffsetMs: Int,
    ): Long? {
        if (lines.isEmpty()) return null
        val targetIndex = if (currentIndex < 0) 0 else currentIndex + 1
        val targetLine = lines.getOrNull(targetIndex) ?: return null
        return (targetLine.timeMs - songOffsetMs).coerceAtLeast(0L)
    }
}
