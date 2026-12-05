package com.example.domain.sync

import com.example.data.model.NowPlaying
import com.example.domain.lyrics.LyricLine
import org.junit.Assert.assertEquals
import org.junit.Test

class SyncEngineTest {

    private val sampleLines = listOf(
        LyricLine(5_000L, "Line 0"),
        LyricLine(10_000L, "Line 1"),
        LyricLine(15_500L, "Line 2"),
        LyricLine(22_000L, "Line 3"),
    )

    @Test
    fun `binary search returns -1 when empty or before first line`() {
        assertEquals(-1, SyncEngine.findCurrentLineIndex(emptyList(), 5_000L))
        assertEquals(-1, SyncEngine.findCurrentLineIndex(sampleLines, 0L))
        assertEquals(-1, SyncEngine.findCurrentLineIndex(sampleLines, 4_999L))
    }

    @Test
    fun `binary search matches exact timestamps and intermediate positions`() {
        assertEquals(0, SyncEngine.findCurrentLineIndex(sampleLines, 5_000L))
        assertEquals(0, SyncEngine.findCurrentLineIndex(sampleLines, 9_999L))
        assertEquals(1, SyncEngine.findCurrentLineIndex(sampleLines, 10_000L))
        assertEquals(1, SyncEngine.findCurrentLineIndex(sampleLines, 15_499L))
        assertEquals(2, SyncEngine.findCurrentLineIndex(sampleLines, 15_500L))
        assertEquals(3, SyncEngine.findCurrentLineIndex(sampleLines, 22_000L))
        assertEquals(3, SyncEngine.findCurrentLineIndex(sampleLines, 99_000L))
    }

    @Test
    fun `binary search advances to latest index on duplicate timestamps`() {
        val dupes = listOf(
            LyricLine(10_000L, "First"),
            LyricLine(10_000L, "Second"),
            LyricLine(20_000L, "Third"),
        )
        assertEquals(1, SyncEngine.findCurrentLineIndex(dupes, 10_000L))
    }

    @Test
    fun `estimatePositionMs advances by elapsedRealtime times playbackSpeed while playing`() {
        val track = NowPlaying(
            title = "Song",
            artist = "Artist",
            durationMs = 200_000L,
            isPlaying = true,
            positionMs = 10_000L,
            lastPositionUpdateTime = 1_000L,
            playbackSpeed = 1.5f,
        )
        assertEquals(13_000L, SyncEngine.estimatePositionMs(track, nowElapsedRealtime = 3_000L))
    }

    @Test
    fun `estimatePositionMs stays static when paused and clamps to track duration`() {
        val paused = NowPlaying(
            title = "Song",
            durationMs = 200_000L,
            isPlaying = false,
            positionMs = 42_000L,
            lastPositionUpdateTime = 1_000L,
            playbackSpeed = 1.0f,
        )
        assertEquals(42_000L, SyncEngine.estimatePositionMs(paused, nowElapsedRealtime = 50_000L))

        val nearEnd = paused.copy(isPlaying = true, positionMs = 198_000L, lastPositionUpdateTime = 1_000L)
        assertEquals(200_000L, SyncEngine.estimatePositionMs(nearEnd, nowElapsedRealtime = 20_000L))
    }
}
