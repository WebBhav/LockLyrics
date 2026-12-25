package com.example.domain.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TtmlParserTest {

    @Test
    fun `parses word and syllable timed ttml merging adjacent syllables into words`() {
        val ttml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body>
                <div>
                  <p begin="00:12.000" end="00:15.000">
                    <span begin="00:12.000" end="00:12.400">Hel</span><span begin="00:12.400" end="00:12.900">lo</span>
                    <span begin="00:13.000" end="00:13.800">world</span>
                    <span begin="00:14.000" end="00:14.800" ttm:role="x-translation">ignored</span>
                  </p>
                </div>
              </body>
            </tt>
        """.trimIndent()

        val parsed = TtmlParser.parse(ttml)

        assertEquals(TimingQuality.WORD, parsed.timingQuality)
        assertEquals(LyricsFormat.TTML, parsed.format)
        assertEquals(1, parsed.lines.size)
        val line = parsed.lines.single()
        assertEquals("Hello world", line.text)
        assertEquals(2, line.words.size)
        assertEquals(LyricWord("Hello", 12_000L, 12_900L), line.words[0])
        assertEquals(LyricWord("world", 13_000L, 13_800L), line.words[1])
    }

    @Test
    fun `parses line-only ttml without spans as line quality`() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body>
                <p begin="00:05.500" end="00:08.000">Simple line one</p>
                <p begin="00:09.000" end="00:11.000">Simple line two</p>
              </body>
            </tt>
        """.trimIndent()

        val parsed = TtmlParser.parse(ttml)

        assertEquals(TimingQuality.LINE, parsed.timingQuality)
        assertEquals(2, parsed.lines.size)
        assertEquals(5_500L, parsed.lines[0].timeMs)
        assertEquals("Simple line one", parsed.lines[0].text)
        assertTrue(parsed.lines[0].words.isEmpty())
    }

    @Test
    fun `parses clock and offset time formats`() {
        assertEquals(3_661_250L, TtmlParser.parseTimeToMs("1:01:01.25"))
        assertEquals(65_500L, TtmlParser.parseTimeToMs("01:05.5"))
        assertEquals(12_300L, TtmlParser.parseTimeToMs("12.3s"))
        assertEquals(450L, TtmlParser.parseTimeToMs("450ms"))
        assertEquals(null, TtmlParser.parseTimeToMs("bad"))
        assertEquals(null, TtmlParser.parseTimeToMs("-5s"))
    }

    @Test
    fun `rejects malformed xml and dtd declarations safely`() {
        val broken = "<tt><body><p begin=\"00:01.000\">unclosed"
        assertEquals(TimingQuality.NONE, TtmlParser.parse(broken).timingQuality)

        val xxe = """
            <!DOCTYPE foo [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
            <tt><body><p begin="00:01.000">&xxe;</p></body></tt>
        """.trimIndent()
        assertEquals(TimingQuality.NONE, TtmlParser.parse(xxe).timingQuality)
    }
}
