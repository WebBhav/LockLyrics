package com.example.domain.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcParserTest {

    @Test
    fun `parses standard centisecond and millisecond timestamps`() {
        val lrc = """
            [ti:Sample Track]
            [ar:Sample Artist]
            [00:12.34] First line
            [01:05.678] Second line
            [02:00] Whole second line
        """.trimIndent()

        val result = LrcParser.parse(lrc)

        assertEquals(
            listOf(
                LyricLine(12_340L, "First line"),
                LyricLine(65_678L, "Second line"),
                LyricLine(120_000L, "Whole second line"),
            ),
            result,
        )
    }

    @Test
    fun `expands multiple timestamps on one line and sorts chronologically`() {
        val lrc = """
            [00:45.00][01:30.50] Repeating chorus
            [00:10.00] Opening verse
            [01:00.25] Second verse
        """.trimIndent()

        val result = LrcParser.parse(lrc)

        assertEquals(
            listOf(
                LyricLine(10_000L, "Opening verse"),
                LyricLine(45_000L, "Repeating chorus"),
                LyricLine(60_250L, "Second verse"),
                LyricLine(90_500L, "Repeating chorus"),
            ),
            result,
        )
    }

    @Test
    fun `handles single-digit tenths and colon fractional separator`() {
        val lrc = """
            [00:05.5] Half second
            [00:08:25] Colon centiseconds
        """.trimIndent()

        val result = LrcParser.parse(lrc)

        assertEquals(
            listOf(
                LyricLine(5_500L, "Half second"),
                LyricLine(8_250L, "Colon centiseconds"),
            ),
            result,
        )
    }

    @Test
    fun `applies global LRC offset header tag and clamps to zero`() {
        val lrc = """
            [offset:500]
            [00:00.20] Clamped start
            [00:10.00] Shifted earlier
        """.trimIndent()

        val result = LrcParser.parse(lrc)

        assertEquals(
            listOf(
                LyricLine(0L, "Clamped start"),
                LyricLine(9_500L, "Shifted earlier"),
            ),
            result,
        )
    }

    @Test
    fun `ignores blank lines and invalid timestamps`() {
        val lrc = """
            [00:10.00]
            [00:99.00] Invalid seconds
            Not a timestamp line
            [00:15.00] Valid lyric
        """.trimIndent()

        val result = LrcParser.parse(lrc)

        assertEquals(listOf(LyricLine(15_000L, "Valid lyric")), result)
        assertTrue(LrcParser.parse("").isEmpty())
    }
}
