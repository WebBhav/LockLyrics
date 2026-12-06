package com.example.domain.lyrics

enum class PunctuationMode {
    MINIMAL,
    NONE,
    ORIGINAL,
}

/**
 * Pure Kotlin lyric text sanitizer applied in one place (inside [com.example.domain.sync.SyncEngine])
 * before word timing, full-lines rendering, in-app preview, and lyric notifications, while the Room
 * cache retains the original raw text.
 */
object LyricSanitizer {

    // Inline [tag] or {tag} content that looks like a section/stage/metadata tag
    private val inlineTagKeywords = setOf(
        "chorus",
        "pre-chorus",
        "prechorus",
        "post-chorus",
        "postchorus",
        "verse",
        "bridge",
        "intro",
        "outro",
        "hook",
        "refrain",
        "instrumental",
        "interlude",
        "solo",
        "breakdown",
        "spoken",
        "repeat",
        "music",
        "ad-lib",
        "adlib",
        "ad-libs",
        "adlibs",
        "backing",
        "vocals",
        "choir",
        "applause",
        "laughter",
        "crowd",
        "fade",
        "coda",
        "drop",
        "rap",
        "guitar",
        "piano",
        "drums",
        "bass",
        "synth",
        "violin",
        "sax",
        "saxophone",
        "trumpet",
        "part",
        "both",
        "all",
    )

    // Lazy, ICU-safe regexes wrapped in runCatching so initialization can never throw on any device
    private val repeatMultiplierRegex: Regex? by lazy {
        runCatching { Regex("""^(?:x\d+|\d+x)$""", RegexOption.IGNORE_CASE) }.getOrNull()
    }
    private val tagTokenSplitRegex: Regex? by lazy {
        runCatching { Regex("""[\s\-_\/&]+""") }.getOrNull()
    }
    private val multiSpaceRegex: Regex? by lazy {
        runCatching { Regex("""\s+""") }.getOrNull()
    }
    private val spaceBeforeKeptPunctRegex: Regex? by lazy {
        runCatching { Regex("""\s+([,\?!])""") }.getOrNull()
    }

    private val fallbackStripChars = setOf(
        ';', ':', '*', '#', '_', '~', '|', '/', '\\',
        '(', ')', '[', ']', '{', '}', '<', '>',
    )

    fun clean(line: String, mode: PunctuationMode = PunctuationMode.MINIMAL): String? {
        if (mode == PunctuationMode.ORIGINAL) return line

        val trimmed = line.trim()
        if (trimmed.isEmpty()) return null

        val repeatRegex = repeatMultiplierRegex
        val splitRegex = tagTokenSplitRegex
        val spacesRegex = multiSpaceRegex
        val punctSpaceRegex = spaceBeforeKeptPunctRegex
        if (repeatRegex == null || splitRegex == null || spacesRegex == null || punctSpaceRegex == null) {
            return fallbackClean(trimmed)
        }

        return runCatching {
            // Rule 1: Drop lines that are solely section/stage tags in [] or {} (manual scanner, no complex regex)
            if (isOnlyBracketTagLine(trimmed)) return@runCatching null

            // Rule 2: Strip inline [...] or {...} spans that look like tags, then remove all bracket chars
            var working = stripInlineBracketTags(trimmed, repeatRegex, splitRegex)

            working = working
                .replace('(', ' ')
                .replace(')', ' ')
                .replace('[', ' ')
                .replace(']', ' ')
                .replace('{', ' ')
                .replace('}', ' ')
                .replace('<', ' ')
                .replace('>', ' ')

            // Rule 3, 4 & 5: Code-point filter removing emojis, symbols, periods, quotes, etc.
            val filtered = filterCodePoints(
                input = working,
                keepMinimalPunctuation = (mode == PunctuationMode.MINIMAL),
            )

            // Enforce apostrophe & intra-word hyphen rules, collapse whitespace, trim
            val cleaned = normalizeApostrophesAndHyphens(filtered)
                .replace(spacesRegex, " ")
                .replace(punctSpaceRegex, "$1")
                .trim()

            // Rule 6: Return null if nothing meaningful (no letter or digit) remains
            if (cleaned.isEmpty() || !containsLetterOrDigit(cleaned)) null else cleaned
        }.getOrElse {
            fallbackClean(trimmed)
        }
    }

    /**
     * Simple, regex-free fallback cleaner used only if regex compilation or matching ever fails.
     * Removes `; : * # _ ~ | / \` and brackets, collapsing runs of whitespace.
     */
    internal fun fallbackClean(line: String): String? {
        val sb = StringBuilder(line.length)
        var lastWasSpace = true
        for (ch in line) {
            when {
                ch in fallbackStripChars || ch.isWhitespace() -> {
                    if (!lastWasSpace) {
                        sb.append(' ')
                        lastWasSpace = true
                    }
                }
                else -> {
                    sb.append(ch)
                    lastWasSpace = false
                }
            }
        }
        val cleaned = sb.toString().trim()
        return if (cleaned.isEmpty() || !containsLetterOrDigit(cleaned)) null else cleaned
    }

    /**
     * Manual scanner checking whether [trimmed] consists solely of `[...]` or `{...}` tag blocks
     * (optionally separated by whitespace or trailing connector punctuation like `. , : ; ! - – —`).
     */
    private fun isOnlyBracketTagLine(trimmed: String): Boolean {
        var i = 0
        val n = trimmed.length
        var sawBracketGroup = false

        while (i < n) {
            while (i < n && trimmed[i].isWhitespace()) i++
            if (i >= n) break

            val open = trimmed[i]
            val close = when (open) {
                '[' -> ']'
                '{' -> '}'
                else -> return false
            }

            val closeIndex = trimmed.indexOf(close, startIndex = i + 1)
            if (closeIndex < 0) return false

            sawBracketGroup = true
            i = closeIndex + 1

            while (i < n && trimmed[i].isWhitespace()) i++
            if (i < n && isTagSeparatorPunctuation(trimmed[i])) {
                i++
            }
        }

        return sawBracketGroup
    }

    private fun isTagSeparatorPunctuation(ch: Char): Boolean {
        return ch == '.' || ch == ',' || ch == ':' || ch == ';' ||
            ch == '!' || ch == '-' || ch == '–' || ch == '—'
    }

    /**
     * Manual loop replacing `[...]` and `{...}` spans: drops spans that look like section/stage
     * tags and unwraps non-tag spans while keeping their inner text.
     */
    private fun stripInlineBracketTags(
        text: String,
        repeatRegex: Regex,
        splitRegex: Regex,
    ): String {
        val sb = StringBuilder(text.length)
        var i = 0
        val n = text.length

        while (i < n) {
            val ch = text[i]
            if (ch == '[' || ch == '{') {
                val closeChar = if (ch == '[') ']' else '}'
                val closeIdx = text.indexOf(closeChar, startIndex = i + 1)
                if (closeIdx > i) {
                    val inner = text.substring(i + 1, closeIdx).trim()
                    if (looksLikeBracketTag(inner, repeatRegex, splitRegex)) {
                        sb.append(' ')
                    } else {
                        sb.append(' ').append(inner).append(' ')
                    }
                    i = closeIdx + 1
                    continue
                }
            }
            sb.append(ch)
            i++
        }

        return sb.toString()
    }

    private fun looksLikeBracketTag(
        inner: String,
        repeatRegex: Regex,
        splitRegex: Regex,
    ): Boolean {
        if (inner.isEmpty()) return true
        if (inner.contains(':')) return true
        val lower = inner.lowercase()
        if (repeatRegex.matches(lower)) return true
        val tokens = lower.split(splitRegex).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return true
        return tokens.any { token ->
            val bare = token.trimEnd('0', '1', '2', '3', '4', '5', '6', '7', '8', '9')
            token in inlineTagKeywords || bare in inlineTagKeywords || repeatRegex.matches(token)
        }
    }

    private fun filterCodePoints(input: String, keepMinimalPunctuation: Boolean): String {
        val sb = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val cp = input.codePointAt(i)
            val charCount = Character.charCount(cp)
            i += charCount

            when {
                // Convert curly apostrophes to straight '
                cp == '\''.code ||
                    cp == '\u2019'.code || // right single quotation mark ’
                    cp == '\u2018'.code || // left single quotation mark ‘
                    cp == '\u02BC'.code || // modifier letter apostrophe ʼ
                    cp == '\u201B'.code -> {
                    sb.append('\'')
                }

                // Keep ASCII hyphen temporarily so intra-word hyphens can be preserved
                cp == '-'.code -> sb.append('-')

                // Keep , ? ! only in MINIMAL mode
                keepMinimalPunctuation && (cp == ','.code || cp == '?'.code || cp == '!'.code) -> {
                    sb.appendCodePoint(cp)
                }

                // Whitespace normalized to space
                Character.isWhitespace(cp) -> sb.append(' ')

                // Letters and digits
                Character.isLetter(cp) || Character.isDigit(cp) -> sb.appendCodePoint(cp)

                // Combining diacritical marks for accented letters (skip emoji variation selectors / ZWJ)
                isDiacriticMark(cp) -> {
                    if (sb.isNotEmpty()) sb.appendCodePoint(cp)
                }

                // Separator-like punctuation that may join two words without spaces -> replace with space
                cp == '\u2014'.code || // em-dash —
                    cp == '\u2013'.code || // en-dash –
                    cp == '\u2026'.code || // ellipsis …
                    cp == '/'.code ||
                    cp == '\\'.code ||
                    cp == '|'.code ||
                    cp == ';'.code ||
                    cp == ':'.code ||
                    cp == '_'.code ||
                    cp == '~'.code -> {
                    sb.append(' ')
                }

                // Everything else (periods, quotes, *, #, music notes, ALL emojis & symbols) is dropped
                else -> Unit
            }
        }
        return sb.toString()
    }

    private fun isDiacriticMark(cp: Int): Boolean {
        // Explicitly exclude emoji variation selectors (U+FE00..U+FE0F, U+E0100..U+E01EF) and keycap U+20E3
        if (cp in 0xFE00..0xFE0F || cp in 0xE0100..0xE01EF || cp == 0x20E3) return false
        val type = Character.getType(cp)
        return type == Character.NON_SPACING_MARK.toInt() ||
            type == Character.COMBINING_SPACING_MARK.toInt()
    }

    private fun normalizeApostrophesAndHyphens(input: String): String {
        val sb = StringBuilder(input.length)
        for (idx in input.indices) {
            val ch = input[idx]
            when (ch) {
                '\'' -> {
                    val prevWord = idx > 0 && isWordChar(input[idx - 1])
                    val nextWord = idx + 1 < input.length && isWordChar(input[idx + 1])
                    // Keep apostrophes inside or at the edge of words (thinkin', 'bout, I'm)
                    if (prevWord || nextWord) {
                        sb.append('\'')
                    } else {
                        sb.append(' ')
                    }
                }
                '-' -> {
                    val prevWord = idx > 0 && isWordChar(input[idx - 1])
                    val nextWord = idx + 1 < input.length && isWordChar(input[idx + 1])
                    // Keep hyphens strictly inside words (e.g. well-known)
                    if (prevWord && nextWord) {
                        sb.append('-')
                    } else {
                        sb.append(' ')
                    }
                }
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun isWordChar(ch: Char): Boolean {
        return ch.isLetterOrDigit()
    }

    private fun containsLetterOrDigit(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (Character.isLetterOrDigit(cp)) return true
            i += Character.charCount(cp)
        }
        return false
    }
}
