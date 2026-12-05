package com.example.service

import com.example.data.lyrics.LyricsResult
import com.example.data.model.NowPlaying
import com.example.domain.lyrics.LyricLine
import com.example.domain.sync.SyncState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class LyricsNotificationFormatterTest {

    private val track = NowPlaying(
        packageName = "com.spotify.music",
        title = "Blinding Lights",
        artist = "The Weeknd",
        durationMs = 200_000L,
        isPlaying = true,
    )

    private val lines = listOf(
        LyricLine(10_000L, "I've been tryna call"),
        LyricLine(14_000L, "I've been on my own for long enough"),
        LyricLine(18_000L, "Maybe you can show me how to love"),
    )

    @Test
    fun `formats current line as title, next line as text, and song as subtext`() {
        val state = SyncState(
            nowPlaying = track,
            lyricsResult = LyricsResult.Synced(lines, "", false),
            lines = lines,
            currentIndex = 0,
            estimatedPositionMs = 11_000L,
        )

        val content = LyricsNotificationFormatter.format(state)

        assertEquals("I've been tryna call", content.title)
        assertEquals("I've been on my own for long enough", content.text)
        assertEquals("Blinding Lights · The Weeknd", content.subText)
    }

    @Test
    fun `stays equal when position ticks within the same lyric line`() {
        val tick1 = SyncState(
            nowPlaying = track,
            lyricsResult = LyricsResult.Synced(lines, "", false),
            lines = lines,
            currentIndex = 1,
            estimatedPositionMs = 14_200L,
        )
        val tick2 = tick1.copy(estimatedPositionMs = 16_900L)
        val nextLineTick = tick1.copy(currentIndex = 2, estimatedPositionMs = 18_100L)

        assertEquals(
            LyricsNotificationFormatter.format(tick1),
            LyricsNotificationFormatter.format(tick2),
        )
        assertNotEquals(
            LyricsNotificationFormatter.format(tick1),
            LyricsNotificationFormatter.format(nextLineTick),
        )
    }

    @Test
    fun `handles intro before first line and final line cleanly`() {
        val introState = SyncState(
            nowPlaying = track,
            lyricsResult = LyricsResult.Synced(lines, "", false),
            lines = lines,
            currentIndex = -1,
        )
        val introContent = LyricsNotificationFormatter.format(introState)
        assertEquals("♪ …", introContent.title)
        assertEquals("I've been tryna call", introContent.text)

        val finalState = introState.copy(currentIndex = 2)
        val finalContent = LyricsNotificationFormatter.format(finalState)
        assertEquals("Maybe you can show me how to love", finalContent.title)
        assertEquals("♪", finalContent.text)
    }

    @Test
    fun `formats not found and instrumental states gracefully`() {
        val notFound = SyncState(
            nowPlaying = track,
            lyricsResult = LyricsResult.NotFound(instrumental = false, fromCache = true),
        )
        assertEquals("No lyrics found", LyricsNotificationFormatter.format(notFound).text)

        val instrumental = SyncState(
            nowPlaying = track,
            lyricsResult = LyricsResult.NotFound(instrumental = true, fromCache = true),
        )
        assertEquals("Instrumental track", LyricsNotificationFormatter.format(instrumental).text)
    }
}
