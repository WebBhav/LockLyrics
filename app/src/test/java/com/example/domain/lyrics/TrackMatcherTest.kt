package com.example.domain.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackMatcherTest {

    @Test
    fun `validates duration within tolerance and rejects far or invalid durations`() {
        assertTrue(TrackMatcher.isDurationMatch(200.0, 200))
        assertTrue(TrackMatcher.isDurationMatch(202.9, 200))
        assertFalse(TrackMatcher.isDurationMatch(205.0, 200))
        assertFalse(TrackMatcher.isDurationMatch(Double.NaN, 200))
        assertFalse(TrackMatcher.isDurationMatch(null, 200))
        assertTrue(TrackMatcher.isDurationMatch(null, 0))
    }

    @Test
    fun `rejects blatantly mismatched title or artist metadata`() {
        assertTrue(
            TrackMatcher.isMetadataMatch(
                queryTitle = "Midnight Runner",
                queryArtist = "Nova Band",
                candidateTitle = "Midnight Runner (Remastered)",
                candidateArtist = "Nova Band",
            )
        )
        assertFalse(
            TrackMatcher.isMetadataMatch(
                queryTitle = "Midnight Runner",
                queryArtist = "Nova Band",
                candidateTitle = "Completely Different Song",
                candidateArtist = "Other Artist",
            )
        )
        assertFalse(
            TrackMatcher.isMetadataMatch(
                queryTitle = "Blue Sky",
                queryArtist = "Taylor Swift",
                candidateTitle = "Blue Sky",
                candidateArtist = "Metallica",
            )
        )
    }

    @Test
    fun `normalizes lines sorting chronologically and dropping negative timestamps`() {
        val raw = listOf(
            LyricLine(-500L, "Bad negative"),
            LyricLine(5_000L, "Second", words = listOf(LyricWord("Second", 5_000L, 5_000L))),
            LyricLine(2_000L, "First"),
            LyricLine(8_000L, "   "),
        )

        val cleaned = TrackMatcher.validateAndNormalizeLines(raw)

        assertEquals(2, cleaned.size)
        assertEquals("First", cleaned[0].text)
        assertEquals("Second", cleaned[1].text)
        assertEquals(5_001L, cleaned[1].words.single().endMs)
    }

    @Test
    fun `detects WORD vs LINE timing quality accurately`() {
        val lineOnly = listOf(LyricLine(1_000L, "One"), LyricLine(2_000L, "Two"))
        assertEquals(TimingQuality.LINE, TrackMatcher.detectTimingQuality(lineOnly))

        val wordTimed = listOf(
            LyricLine(1_000L, "One two", words = listOf(LyricWord("One", 1_000L, 1_400L))),
            LyricLine(2_000L, "Three four"),
        )
        assertEquals(TimingQuality.WORD, TrackMatcher.detectTimingQuality(wordTimed))
    }
}
