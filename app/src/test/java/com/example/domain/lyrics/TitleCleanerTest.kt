package com.example.domain.lyrics

import org.junit.Assert.assertEquals
import org.junit.Test

class TitleCleanerTest {

    @Test
    fun `strips official video and lyrics parentheticals`() {
        assertEquals("Blinding Lights", TitleCleaner.cleanTitle("Blinding Lights (Official Video)"))
        assertEquals("Blinding Lights", TitleCleaner.cleanTitle("Blinding Lights (Official Music Video)"))
        assertEquals("Yellow", TitleCleaner.cleanTitle("Yellow (Lyrics)"))
        assertEquals("Yellow", TitleCleaner.cleanTitle("Yellow [Official Lyric Video]"))
        assertEquals("Levitating", TitleCleaner.cleanTitle("Levitating (Official Audio) [HD]"))
    }

    @Test
    fun `strips remastered and edition tags`() {
        assertEquals("Bohemian Rhapsody", TitleCleaner.cleanTitle("Bohemian Rhapsody [Remastered]"))
        assertEquals("Bohemian Rhapsody", TitleCleaner.cleanTitle("Bohemian Rhapsody (Remastered 2011)"))
        assertEquals("Come Together", TitleCleaner.cleanTitle("Come Together (2009 Remaster)"))
        assertEquals("Hotel California", TitleCleaner.cleanTitle("Hotel California - 2013 Remaster"))
        assertEquals("Dreams", TitleCleaner.cleanTitle("Dreams (Deluxe Edition)"))
    }

    @Test
    fun `strips feat and ft clauses`() {
        assertEquals("Starboy", TitleCleaner.cleanTitle("Starboy (feat. Daft Punk)"))
        assertEquals("Sunflower", TitleCleaner.cleanTitle("Sunflower [ft. Swae Lee]"))
        assertEquals("Stay", TitleCleaner.cleanTitle("Stay feat. Justin Bieber"))
        assertEquals("See You Again", TitleCleaner.cleanTitle("See You Again ft. Charlie Puth (Official Video)"))
        assertEquals("Peaches", TitleCleaner.cleanTitle("Peaches (featuring Daniel Caesar & Giveon)"))
    }

    @Test
    fun `strips YouTube Topic suffix and VEVO from artist`() {
        assertEquals("Daft Punk", TitleCleaner.cleanArtist("Daft Punk - Topic"))
        assertEquals("The Weeknd", TitleCleaner.cleanArtist("The Weeknd – Topic"))
        assertEquals("Taylor Swift", TitleCleaner.cleanArtist("Taylor SwiftVEVO"))
        assertEquals("Coldplay", TitleCleaner.cleanArtist("Coldplay feat. Beyonce"))
    }

    @Test
    fun `builds consistent normalized cache keys across noisy variants`() {
        val keyA = TitleCleaner.buildCacheKey(
            title = "Café Del Mar (Official Video) (Remastered 2011)",
            artist = "Energy 52 - Topic",
            durationSec = 230,
        )
        val keyB = TitleCleaner.buildCacheKey(
            title = "Cafe del Mar",
            artist = "energy 52",
            durationSec = 230,
        )
        assertEquals("cafe del mar|energy 52|230", keyA)
        assertEquals(keyA, keyB)
    }

    @Test
    fun `preserves legitimate title if cleaning would empty it`() {
        assertEquals("(Official Video)", TitleCleaner.cleanTitle("(Official Video)"))
    }
}
