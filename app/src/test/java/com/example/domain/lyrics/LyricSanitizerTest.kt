package com.example.domain.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LyricSanitizerTest {

    @Test
    fun `drops section and stage tag lines in square or curly brackets`() {
        assertNull(LyricSanitizer.clean("[Chorus]"))
        assertNull(LyricSanitizer.clean("[Verse 1]"))
        assertNull(LyricSanitizer.clean("[Instrumental]"))
        assertNull(LyricSanitizer.clean("{Bridge}"))
        assertNull(LyricSanitizer.clean("  [Pre-Chorus]  "))
    }

    @Test
    fun `keeps backing vocal text inside parentheses while removing parentheses`() {
        assertEquals("ooh, ooh", LyricSanitizer.clean("(ooh, ooh)"))
        assertEquals("yeah, yeah", LyricSanitizer.clean("  (yeah, yeah)  "))
    }

    @Test
    fun `strips semicolons quotes and periods in minimal mode`() {
        assertEquals("Hello world", LyricSanitizer.clean("Hello; world"))
        assertEquals("He said hi", LyricSanitizer.clean("He said \"hi\"."))
        assertEquals("Wait, really?", LyricSanitizer.clean("Wait, really?"))
        assertEquals("Hold on!", LyricSanitizer.clean("Hold on!"))
    }

    @Test
    fun `preserves apostrophes including contractions and colloquial edges`() {
        assertEquals("thinkin' 'bout you", LyricSanitizer.clean("thinkin' 'bout you"))
        assertEquals("I'm fine", LyricSanitizer.clean("I\u2019m fine"))
        assertEquals("don't stop", LyricSanitizer.clean("don\u2019t stop"))
    }

    @Test
    fun `keeps intra-word hyphens and drops standalone dashes`() {
        assertEquals("well-known song", LyricSanitizer.clean("well-known - song"))
        assertEquals("night and day", LyricSanitizer.clean("night—and–day"))
    }

    @Test
    fun `strips music notes symbols and emojis`() {
        assertEquals("la la", LyricSanitizer.clean("♪ la la ♪"))
        assertEquals("Shine bright", LyricSanitizer.clean("Shine ✨ bright 🔥❤️"))
        assertNull(LyricSanitizer.clean("🎵🎶"))
        assertNull(LyricSanitizer.clean("..."))
        assertNull(LyricSanitizer.clean("…"))
    }

    @Test
    fun `strips inline bracket tags while keeping surrounding lyrics`() {
        assertEquals("Keep dancing", LyricSanitizer.clean("[Chorus] Keep dancing [x2]"))
    }

    @Test
    fun `none mode strips commas question marks and exclamation marks too`() {
        assertEquals("ooh ooh", LyricSanitizer.clean("(ooh, ooh!)", PunctuationMode.NONE))
        assertEquals("Wait really", LyricSanitizer.clean("Wait, really?", PunctuationMode.NONE))
        assertEquals("I'm fine", LyricSanitizer.clean("I\u2019m fine!", PunctuationMode.NONE))
        assertNull(LyricSanitizer.clean("[Chorus]", PunctuationMode.NONE))
    }

    @Test
    fun `original mode leaves line completely untouched`() {
        assertEquals("[Chorus]", LyricSanitizer.clean("[Chorus]", PunctuationMode.ORIGINAL))
        assertEquals("Hello; world.", LyricSanitizer.clean("Hello; world.", PunctuationMode.ORIGINAL))
        assertEquals("♪ la la ♪", LyricSanitizer.clean("♪ la la ♪", PunctuationMode.ORIGINAL))
    }

    @Test
    fun `exercises every lazy regex and manual scanner path across 15 diverse sample lines`() {
        // NOTE: Desktop JVM unit tests use java.util.regex on OpenJDK, which is more permissive
        // than Android's ICU regex engine and will NOT catch ICU-only PatternSyntaxException errors
        // (such as unescaped ']' or '}' literals). Keep every regex strictly ICU-escaped and lazy.
        val sanitizer = LyricSanitizer

        val samples: List<Pair<String, String?>> = listOf(
            "[Chorus]" to null,
            "[Verse 2] {Pre-Chorus}" to null,
            "[x2] Running through the night [3x]" to "Running through the night",
            "[Guitar_Solo/Outro & Choir] Oh yeah!" to "Oh yeah!",
            "[non-tag phrase] stays visible" to "non-tag phrase stays visible",
            "(ooh, ooh)" to "ooh, ooh",
            "Hello;   world   !" to "Hello world!",
            "Wait   ,   are   you   sure   ?" to "Wait, are you sure?",
            "He said \"hi\"." to "He said hi",
            "thinkin' 'bout you" to "thinkin' 'bout you",
            "I\u2019m fine, don\u2019t worry" to "I'm fine, don't worry",
            "well-known - melody—plays" to "well-known melody plays",
            "♪ la la ♪ ✨🔥" to "la la",
            "..." to null,
            "   [Spoken: Singer]   Take my hand   " to "Take my hand",
        )

        for ((input, expected) in samples) {
            assertEquals("Mismatch for input: $input", expected, sanitizer.clean(input, PunctuationMode.MINIMAL))
        }

        // Also exercise the regex-free fallback cleaner directly
        assertEquals("Hello world", sanitizer.fallbackClean("(Hello; [world]: *#_|/\\~)"))
        assertNull(sanitizer.fallbackClean("[*#;:]"))
    }
}
