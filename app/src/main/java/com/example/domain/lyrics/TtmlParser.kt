package com.example.domain.lyrics

import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource

/**
 * Clean-room, XXE-hardened TTML parser supporting line-level (`<p begin="..." end="...">`) and
 * word/syllable-level (`<span begin="..." end="...">`) timestamps compatible with Apple-style
 * TTML payloads.
 *
 * Uses standard JVM `DocumentBuilderFactory` with external entities/DTDs strictly disabled so
 * it runs identically in Android runtime and desktop JVM unit tests without Robolectric.
 */
object TtmlParser {

    private val clockRegex: Regex? by lazy {
        runCatching { Regex("""^(?:(\d+):)?(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?$""") }.getOrNull()
    }

    private val offsetSecondsRegex: Regex? by lazy {
        runCatching { Regex("""^(\d+(?:\.\d{1,6})?)(ms|s)$""", RegexOption.IGNORE_CASE) }.getOrNull()
    }

    private val bareSecondsRegex: Regex? by lazy {
        runCatching { Regex("""^(\d+(?:\.\d{1,6})?)$""") }.getOrNull()
    }

    fun parse(ttmlContent: String): ParsedLyrics {
        if (ttmlContent.isBlank() || ttmlContent.length > MAX_TTML_LENGTH_CHARS) {
            return ParsedLyrics(emptyList(), TimingQuality.NONE, LyricsFormat.TTML)
        }

        val document = runCatching {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                isExpandEntityReferences = false
                setFeatureSafe("http://apache.org/xml/features/disallow-doctype-decl", true)
                setFeatureSafe("http://xml.org/sax/features/external-general-entities", false)
                setFeatureSafe("http://xml.org/sax/features/external-parameter-entities", false)
                setFeatureSafe("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
                runCatching { isXIncludeAware = false }
            }
            factory.newDocumentBuilder().parse(InputSource(StringReader(ttmlContent.trim())))
        }.getOrNull() ?: return ParsedLyrics(emptyList(), TimingQuality.NONE, LyricsFormat.TTML)

        val paragraphs = document.getElementsByTagNameNS("*", "p")
        val targetNodes = if (paragraphs.length > 0) paragraphs else document.getElementsByTagName("p")

        val lines = mutableListOf<LyricLine>()
        var sawRealWords = false

        for (i in 0 until targetNodes.length) {
            val node = targetNodes.item(i) as? Element ?: continue
            val pBeginMs = parseTimeToMs(node.getAttribute("begin"))
            val pEndMs = parseTimeToMs(node.getAttribute("end"))

            val wordSpans = collectWordSpans(node)
            if (wordSpans.isNotEmpty()) {
                sawRealWords = true
                val mergedWords = mergeSyllableSpansIntoWords(wordSpans)
                if (mergedWords.isEmpty()) continue
                val lineStart = pBeginMs ?: mergedWords.first().startMs
                val lineEnd = pEndMs?.takeIf { it > lineStart } ?: mergedWords.last().endMs
                val lineText = mergedWords.joinToString(" ") { it.text }.trim()
                if (lineText.isEmpty()) continue
                lines.add(
                    LyricLine(
                        timeMs = lineStart,
                        text = lineText,
                        endTimeMs = lineEnd,
                        words = mergedWords,
                    )
                )
            } else {
                val rawText = node.textContent.orEmpty()
                    .replace('\n', ' ')
                    .replace('\r', ' ')
                    .trim()
                    .replace(Regex("\\s+"), " ")
                if (rawText.isEmpty() || pBeginMs == null) continue
                lines.add(
                    LyricLine(
                        timeMs = pBeginMs,
                        text = rawText,
                        endTimeMs = pEndMs?.takeIf { it > pBeginMs },
                    )
                )
            }
        }

        if (lines.isEmpty()) {
            return ParsedLyrics(emptyList(), TimingQuality.NONE, LyricsFormat.TTML)
        }

        val rootTiming = document.documentElement?.let { root ->
            root.getAttributeNS("*", "timing")
                .ifBlank { root.getAttribute("lrc:timing") }
                .ifBlank { root.getAttribute("itunes:timing") }
                .lowercase()
        }.orEmpty()

        val sorted = lines.sortedBy { it.timeMs }
        val hasWordSpans = sawRealWords && sorted.any { it.words.isNotEmpty() }
        val quality = when {
            hasWordSpans && rootTiming != "line" -> TimingQuality.WORD
            hasWordSpans && sorted.any { it.words.size > 1 } -> TimingQuality.WORD
            else -> TimingQuality.LINE
        }

        return ParsedLyrics(
            lines = sorted,
            timingQuality = quality,
            format = LyricsFormat.TTML,
        )
    }

    private data class SpanToken(
        val text: String,
        val startMs: Long,
        val endMs: Long,
        val joinedToNext: Boolean,
    )

    private fun collectWordSpans(paragraph: Element): List<SpanToken> {
        val tokens = mutableListOf<SpanToken>()
        val children = paragraph.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i)
            if (child.nodeType != Node.ELEMENT_NODE) continue
            val elem = child as Element
            val local = (elem.localName ?: elem.tagName).lowercase()
            if (local != "span") continue

            // Ignore background translation/transliteration roles if marked explicitly
            val role = elem.getAttributeNS("*", "role")
                .ifBlank { elem.getAttribute("ttm:role") }
                .lowercase()
            if (role == "x-translation" || role == "x-roman") continue

            val startMs = parseTimeToMs(elem.getAttribute("begin")) ?: continue
            val endMs = parseTimeToMs(elem.getAttribute("end"))?.takeIf { it > startMs }
                ?: (startMs + DEFAULT_SPAN_DURATION_MS)
            val rawText = elem.textContent.orEmpty()
            val cleaned = rawText.replace('\n', ' ').replace('\r', ' ').trim()
            if (cleaned.isEmpty()) continue

            // If the next sibling is non-blank whitespace text, this span ends a word;
            // if the next sibling is immediately another <span> with no whitespace between them,
            // treat them as syllables of the same word.
            val nextSibling = elem.nextSibling
            val joinedToNext = when {
                rawText.endsWith(" ") || rawText.endsWith("\t") -> false
                nextSibling == null -> false
                nextSibling.nodeType == Node.TEXT_NODE -> {
                    val gap = nextSibling.textContent.orEmpty()
                    gap.isEmpty()
                }
                nextSibling.nodeType == Node.ELEMENT_NODE -> {
                    val nextElem = nextSibling as Element
                    val nextLocal = (nextElem.localName ?: nextElem.tagName).lowercase()
                    nextLocal == "span"
                }
                else -> false
            }

            tokens.add(
                SpanToken(
                    text = cleaned,
                    startMs = startMs,
                    endMs = endMs,
                    joinedToNext = joinedToNext,
                )
            )
        }
        return tokens.sortedBy { it.startMs }
    }

    private fun mergeSyllableSpansIntoWords(spans: List<SpanToken>): List<LyricWord> {
        if (spans.isEmpty()) return emptyList()
        val result = mutableListOf<LyricWord>()
        var bufferText = StringBuilder()
        var bufferStart = -1L
        var bufferEnd = -1L

        for (span in spans) {
            if (bufferStart < 0L) {
                bufferStart = span.startMs
                bufferEnd = span.endMs
                bufferText.append(span.text)
            } else {
                bufferText.append(span.text)
                if (span.endMs > bufferEnd) bufferEnd = span.endMs
            }

            if (!span.joinedToNext) {
                val wordText = bufferText.toString().trim()
                if (wordText.isNotEmpty()) {
                    result.add(
                        LyricWord(
                            text = wordText,
                            startMs = bufferStart.coerceAtLeast(0L),
                            endMs = bufferEnd.coerceAtLeast(bufferStart + 1L),
                        )
                    )
                }
                bufferText = StringBuilder()
                bufferStart = -1L
                bufferEnd = -1L
            }
        }

        if (bufferStart >= 0L) {
            val wordText = bufferText.toString().trim()
            if (wordText.isNotEmpty()) {
                result.add(
                    LyricWord(
                        text = wordText,
                        startMs = bufferStart.coerceAtLeast(0L),
                        endMs = bufferEnd.coerceAtLeast(bufferStart + 1L),
                    )
                )
            }
        }
        return result
    }

    internal fun parseTimeToMs(raw: String?): Long? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val clock = clockRegex?.matchEntire(trimmed)
        if (clock != null) {
            val hours = clock.groupValues[1].toLongOrNull() ?: 0L
            val minutes = clock.groupValues[2].toLongOrNull() ?: return null
            val seconds = clock.groupValues[3].toLongOrNull() ?: return null
            if (seconds >= 60L || minutes >= 60L && hours > 0L) return null
            val fracRaw = clock.groupValues[4]
            val fracMs = when (fracRaw.length) {
                0 -> 0L
                1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                else -> fracRaw.take(3).toLongOrNull() ?: 0L
            }
            return (hours * 3_600_000L) + (minutes * 60_000L) + (seconds * 1_000L) + fracMs
        }

        val offset = offsetSecondsRegex?.matchEntire(trimmed)
        if (offset != null) {
            val value = offset.groupValues[1].toDoubleOrNull() ?: return null
            if (value < 0.0 || value.isNaN() || value.isInfinite()) return null
            val unit = offset.groupValues[2].lowercase()
            return if (unit == "ms") value.toLong() else (value * 1_000.0).toLong()
        }

        // lrc.red and BetterLyrics TTML commonly emit bare decimal seconds (e.g. "14.865")
        val bare = bareSecondsRegex?.matchEntire(trimmed)
        if (bare != null) {
            val value = bare.groupValues[1].toDoubleOrNull() ?: return null
            if (value < 0.0 || value.isNaN() || value.isInfinite()) return null
            return (value * 1_000.0).toLong()
        }

        return null
    }

    private fun DocumentBuilderFactory.setFeatureSafe(name: String, value: Boolean) {
        runCatching { setFeature(name, value) }
    }

    private const val DEFAULT_SPAN_DURATION_MS = 350L
    private const val MAX_TTML_LENGTH_CHARS = 1_000_000
}
