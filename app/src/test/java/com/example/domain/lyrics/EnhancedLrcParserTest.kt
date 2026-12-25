package com.example.domain.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EnhancedLrcParserTest {

    @Test
    fun `parses enhanced lrc word timestamps accurately`() {
        val enhanced = """
            [00:10.00]<00:10.00>Hello <00:10.50>world <00:11.20>tonight<00:12.00>
            [00:13.00]<00:13.00>Keep <00:13.40>singing
        """.trimIndent()

        val parsed = EnhancedLrcParser.parse(enhanced)

        assertEquals(TimingQuality.WORD, parsed.timingQuality)
        assertEquals(LyricsFormat.ENHANCED_LRC, parsed.format)
        assertEquals(2, parsed.lines.size)

        val line1 = parsed.lines[0]
        assertEquals(10_000L, line1.timeMs)
        assertEquals("Hello world tonight", line1.text)
        assertEquals(3, line1.words.size)
        assertEquals(LyricWord("Hello", 10_000L, 10_500L), line1.words[0])
        assertEquals(LyricWord("world", 10_500L, 11_200L), line1.words[1])
        assertEquals(LyricWord("tonight", 11_200L, 12_000L), line1.words[2])

        val line2 = parsed.lines[1]
        assertEquals(2, line2.words.size)
        assertEquals(13_000L, line2.words[0].startMs)
        assertEquals(13_400L, line2.words[0].endMs)
    }

    @Test
    fun `falls back to line quality for standard lrc without word tags`() {
        val standard = """
            [00:05.00] First line here
            [00:09.50] Second line here
        """.trimIndent()

        val parsed = EnhancedLrcParser.parse(standard)

        assertEquals(TimingQuality.LINE, parsed.timingQuality)
        assertEquals(LyricsFormat.LRC, parsed.format)
        assertEquals(2, parsed.lines.size)
        assertTrue(parsed.lines.all { it.words.isEmpty() })
    }

    @Test
    fun `round trips real word timestamps through encode and parse`() {
        val original = listOf(
            LyricLine(
                timeMs = 5_000L,
                text = "One two three",
                endTimeMs = 6_800L,
                words = listOf(
                    LyricWord("One", 5_000L, 5_600L),
                    LyricWord("two", 5_600L, 6_100L),
                    LyricWord("three", 6_100L, 6_800L),
                ),
            ),
        )

        val encoded = EnhancedLrcParser.encode(original)
        val decoded = EnhancedLrcParser.parse(encoded)

        assertEquals(TimingQuality.WORD, decoded.timingQuality)
        assertEquals(1, decoded.lines.size)
        assertEquals(original[0].words, decoded.lines[0].words)
    }

    @Test
    fun `applies offset header tag to both line and word timestamps`() {
        val enhanced = """
            [offset:200]
            [00:01.00]<00:01.00>Early <00:01.50>bird<00:02.00>
        """.trimIndent()

        val parsed = EnhancedLrcParser.parse(enhanced)

        assertEquals(800L, parsed.lines.single().timeMs)
        assertEquals(800L, parsed.lines.single().words[0].startMs)
        assertEquals(1_300L, parsed.lines.single().words[1].startMs)
    }

    @Test
    fun `handles blank and malformed input safely`() {
        assertEquals(TimingQuality.NONE, EnhancedLrcParser.parse("").timingQuality)
        assertEquals(TimingQuality.NONE, EnhancedLrcParser.parse("[00:99.00]<00:99.00>bad").timingQuality)
    }
}
