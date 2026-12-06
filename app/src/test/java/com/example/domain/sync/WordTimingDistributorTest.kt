package com.example.domain.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WordTimingDistributorTest {

    @Test
    fun `distributes line duration proportionally to character count with contiguous bounds`() {
        val words = WordTimingDistributor.distributeWords(
            lineText = "Go dancing tonight",
            lineStartMs = 10_000L,
            lineEndMs = 14_000L,
        )

        assertEquals(3, words.size)
        assertEquals(10_000L, words.first().startMs)
        assertEquals(14_000L, words.last().endMs)

        // Adjacent words are strictly contiguous with zero gaps
        for (i in 0 until words.lastIndex) {
            assertEquals(words[i].endMs, words[i + 1].startMs)
        }

        // "Go" (2 chars) < "dancing" (7 chars) == "tonight" (7 chars)
        assertTrue(words[0].durationMs < words[1].durationMs)
        assertEquals(words[1].durationMs, words[2].durationMs)
        assertEquals(4_000L, words.sumOf { it.durationMs })
    }

    @Test
    fun `adds pause weight for punctuation so punctuated words hold longer`() {
        val words = WordTimingDistributor.distributeWords(
            lineText = "wait, wait. wait",
            lineStartMs = 0L,
            lineEndMs = 3_000L,
        )

        assertEquals(3, words.size)
        // "wait." (4 + 2.5 = 6.5) > "wait," (4 + 1.5 = 5.5) > "wait" (4.0)
        assertTrue(words[1].durationMs > words[0].durationMs)
        assertTrue(words[0].durationMs > words[2].durationMs)
    }

    @Test
    fun `single word spans entire line duration`() {
        val words = WordTimingDistributor.distributeWords(
            lineText = "Hallelujah",
            lineStartMs = 5_000L,
            lineEndMs = 8_500L,
        )

        assertEquals(1, words.size)
        assertEquals(TimedWord(0, "Hallelujah", 5_000L, 8_500L), words.single())
    }

    @Test
    fun `recognizes instrumental markers and returns empty list`() {
        assertTrue(WordTimingDistributor.isInstrumentalLine(""))
        assertTrue(WordTimingDistributor.isInstrumentalLine("♪"))
        assertTrue(WordTimingDistributor.isInstrumentalLine("..."))
        assertTrue(WordTimingDistributor.isInstrumentalLine("(Instrumental)"))
        assertFalse(WordTimingDistributor.isInstrumentalLine("Dancing in the dark"))

        assertTrue(
            WordTimingDistributor.distributeWords("♪", 10_000L, 20_000L).isEmpty()
        )
    }

    @Test
    fun `findActiveWordIndex resolves boundaries and returns -1 outside range`() {
        val words = WordTimingDistributor.distributeWords(
            lineText = "One two three",
            lineStartMs = 1_000L,
            lineEndMs = 4_000L,
        )

        assertEquals(-1, WordTimingDistributor.findActiveWordIndex(words, 999L))
        assertEquals(0, WordTimingDistributor.findActiveWordIndex(words, 1_000L))
        assertEquals(1, WordTimingDistributor.findActiveWordIndex(words, words[1].startMs))
        assertEquals(2, WordTimingDistributor.findActiveWordIndex(words, words[2].startMs))
        assertEquals(2, WordTimingDistributor.findActiveWordIndex(words, 3_999L))
        assertEquals(-1, WordTimingDistributor.findActiveWordIndex(words, 4_000L))
    }

    @Test
    fun `computeLineEndMs preserves normal spacing and caps huge instrumental gaps`() {
        val normalEnd = WordTimingDistributor.computeLineEndMs(
            lineText = "Hello world",
            lineStartMs = 10_000L,
            nextLineStartMs = 14_500L,
            trackDurationMs = 180_000L,
        )
        assertEquals(14_500L, normalEnd)

        val instrumentalGapEnd = WordTimingDistributor.computeLineEndMs(
            lineText = "Hello world",
            lineStartMs = 10_000L,
            nextLineStartMs = 45_000L, // 35s instrumental break
            trackDurationMs = 180_000L,
        )
        assertTrue(instrumentalGapEnd in 12_000L..19_000L)
        assertTrue(instrumentalGapEnd < 45_000L)
    }

    @Test
    fun `computes timing from cleaned words with pause weight for commas question and exclamation marks`() {
        val rawLine = "(Wait, really? Go!) ♪"
        val cleaned = com.example.domain.lyrics.LyricSanitizer.clean(rawLine)
        assertEquals("Wait, really? Go!", cleaned)

        val words = WordTimingDistributor.distributeWords(
            lineText = cleaned!!,
            lineStartMs = 0L,
            lineEndMs = 3_000L,
        )

        assertEquals(listOf("Wait,", "really?", "Go!"), words.map { it.text })
        assertEquals(0L, words.first().startMs)
        assertEquals(3_000L, words.last().endMs)
        assertEquals(3_000L, words.sumOf { it.durationMs })
        // "really?" (7 + 2.5) > "Wait," (5 + 1.5) > "Go!" (3 + 2.5)
        assertTrue(words[1].durationMs > words[0].durationMs)
        assertTrue(words[0].durationMs > words[2].durationMs)
    }
}
