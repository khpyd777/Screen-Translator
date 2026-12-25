package com.screentranslator.app

/** Pure text helpers shared by OCR segmentation and the online translation engine. */
internal object TranslationTextUtils {
    private val cacheWhitespacePattern = Regex("\\s+")
    private val abbreviations = setOf(
        "mr", "mrs", "ms", "miss", "dr", "prof", "rev", "hon",
        "sr", "jr", "st", "vs", "etc", "e.g", "i.e", "a.m", "p.m",
        "no", "fig", "inc", "ltd", "co", "dept", "est"
    )

    fun isEnglishSentenceTerminatorAt(text: String, index: Int): Boolean {
        if (index !in text.indices) return false
        return when (text[index]) {
            '!', '?' -> true
            '.' -> {
                val previous = text.getOrNull(index - 1)
                val next = text.getOrNull(index + 1)
                if (previous?.isDigit() == true && next?.isDigit() == true) return false
                if (next == '.') return false

                val token = text.substring(0, index)
                    .takeLastWhile { it.isLetter() || it == '.' }
                    .lowercase()
                    .trimEnd('.')
                val finalInitial = token.substringAfterLast('.')
                if (token in abbreviations) false
                else if (finalInitial.length == 1 && finalInitial[0].isLetter()) false
                else true
            }
            else -> false
        }
    }

    fun hasEnglishSentenceTerminator(text: String): Boolean =
        text.indices.any { isEnglishSentenceTerminatorAt(text, it) }

    fun countEnglishSentenceTerminators(text: String): Int =
        text.indices.count { isEnglishSentenceTerminatorAt(text, it) }

    fun splitEnglishTextByPunctuation(text: String): List<Triple<String, Int, Int>> {
        if (text.isBlank()) return emptyList()
        val result = mutableListOf<Triple<String, Int, Int>>()
        var start = 0
        text.forEachIndexed { index, _ ->
            if (isEnglishSentenceTerminatorAt(text, index)) {
                val end = index + 1
                val part = text.substring(start, end).trim()
                if (part.isNotBlank()) result += Triple(part, start, end)
                start = end
            }
        }
        if (start < text.length) {
            val part = text.substring(start).trim()
            if (part.isNotBlank()) result += Triple(part, start, text.length)
        }
        if (result.isEmpty()) result += Triple(text, 0, text.length)
        return result
    }

    /** Normalize whitespace only; language-specific casing and punctuation stay intact. */
    fun normalizeForCache(text: String): String =
        text.trim().replace(cacheWhitespacePattern, " ")

    fun translationCacheKey(text: String, japanese: Boolean): String =
        (if (japanese) "ja:" else "en:") + normalizeForCache(text)

    /**
     * Stable overlay identity: source text + language + occurrence, never OCR coordinates.
     * The occurrence distinguishes repeated identical labels on the same screen.
     */
    fun translationViewKey(text: String, japanese: Boolean, occurrence: Int): String =
        translationCacheKey(text, japanese) + "#view:" + occurrence.coerceAtLeast(0)

    /**
     * Full-screen OCR uses ML Kit's text-block line layout to distinguish prose paragraphs
     * from short multi-line headings or isolated interface labels.
     */
    fun isParagraphLayout(
        text: String,
        lineCount: Int,
        japanese: Boolean,
        lineTexts: List<String> = emptyList()
    ): Boolean {
        if (lineCount < 2) return false
        val normalized = normalizeForCache(text)
        val meaningfulCharacters = normalized.count { it.isLetterOrDigit() }
        if (lineTexts.isNotEmpty()) {
            // A prose paragraph normally has at least two substantial text rows.
            // This prevents a stack/row of short game-menu labels being merged together.
            val minimumLineLength = if (japanese) 10 else 12
            val substantialLines = lineTexts.count { line ->
                line.count { it.isLetterOrDigit() } >= minimumLineLength
            }
            if (substantialLines < 2) return false
        }
        if (japanese) return meaningfulCharacters >= 20

        val words = normalized.split(' ')
            .count { token -> token.any { it.isLetterOrDigit() } }
        return (meaningfulCharacters >= 34 && words >= 6) ||
            (lineCount >= 3 && meaningfulCharacters >= 24 && words >= 4)
    }

    /**
     * Match the cropped OCR text to a full-screen paragraph even when one pass has
     * slightly different whitespace or punctuation. Very short labels never match.
     */
    fun matchesParagraphContext(croppedText: String, fullScreenText: String): Boolean {
        fun compact(value: String): String =
            value.lowercase().filter { it.isLetterOrDigit() }

        val cropped = compact(croppedText)
        val fullScreen = compact(fullScreenText)
        if (cropped.length < 12 || fullScreen.length < 16) return false
        return cropped == fullScreen ||
            fullScreen.contains(cropped) ||
            cropped.contains(fullScreen)
    }

    /**
     * Accept OCR text only when its writing system matches the source-language choice.
     *
     * English mode accepts Latin-script letters only. Japanese mode requires at least
     * one Hiragana/Katakana character (the distinguishing signal that Han-only Chinese
     * text does not provide), while allowing Kanji and embedded Latin words in the same
     * Japanese passage. Other alphabetic scripts are rejected in both modes.
     */
    fun matchesSelectedSourceLanguage(text: String, japanese: Boolean): Boolean {
        val letters = text.filter { it.isLetter() }
        if (letters.isEmpty()) return false

        val scripts = letters.map { Character.UnicodeScript.of(it.code) }
        if (!japanese) {
            return scripts.all { it == Character.UnicodeScript.LATIN }
        }

        val hasKana = text.any { char ->
            char.code in 0x3040..0x309F ||
                char.code in 0x30A0..0x30FF ||
                char.code == 0x30FC
        }
        val allowedJapaneseScripts = setOf(
            Character.UnicodeScript.LATIN,
            Character.UnicodeScript.HAN,
            Character.UnicodeScript.HIRAGANA,
            Character.UnicodeScript.KATAKANA
        )
        return hasKana && scripts.all { it in allowedJapaneseScripts }
    }

    /**
     * Identify a recognized page by language and text only. Sorting removes OCR
     * position/order noise; retaining duplicates still detects added/removed copies.
     */
    fun recognitionContentSignature(items: List<Pair<String, Boolean>>): String =
        items.map { (text, japanese) -> translationCacheKey(text, japanese) }
            .sorted()
            .joinToString(separator = "|") { "${it.length}:$it" }

    /**
     * Keep a translation label inside the visible output area, even when OCR detects
     * source text close to the right edge of the free frame.
     */
    fun availableLabelWidth(left: Int, outputWidth: Int, requestedWidth: Int): Int {
        val remaining = (outputWidth - left).coerceAtLeast(1)
        return requestedWidth.coerceAtLeast(1).coerceAtMost(remaining)
    }

    /**
     * Split long requests at sentence punctuation first, then word/phrase boundaries.
     * Every piece stays below maxChars and joining the pieces reproduces the source.
     */
    fun splitForTranslation(
        text: String,
        maxChars: Int = 400,
        japanese: Boolean
    ): List<String> {
        if (text.length <= maxChars) return listOf(text)
        require(maxChars >= 32) { "maxChars must be at least 32" }

        val chunks = mutableListOf<String>()
        var start = 0
        while (start < text.length) {
            var end = (start + maxChars).coerceAtMost(text.length)
            if (end < text.length) {
                val minPreferred = start + (maxChars * 0.45f).toInt()
                var sentenceBoundary = -1
                var phraseBoundary = -1
                for (index in start until end) {
                    val char = text[index]
                    val sentenceEnd = if (japanese) {
                        char == '。' || char == '！' || char == '？' || char == '!' ||
                            char == '?' || char == '．' ||
                            (char == '.' && isEnglishSentenceTerminatorAt(text, index)) ||
                            char == '；' || char == ';'
                    } else {
                        isEnglishSentenceTerminatorAt(text, index) || char == ';'
                    }
                    if (sentenceEnd) sentenceBoundary = index + 1
                    if (japanese) {
                        if (char == '、' || char == '，' || char == ',') phraseBoundary = index + 1
                    } else if (char.isWhitespace()) {
                        phraseBoundary = index + 1
                    }
                }
                end = when {
                    sentenceBoundary >= minPreferred -> sentenceBoundary
                    phraseBoundary >= minPreferred -> phraseBoundary
                    else -> end
                }
                if (end > start && end < text.length &&
                    text[end - 1].isHighSurrogate() && text[end].isLowSurrogate()
                ) end -= 1
            }
            if (end <= start) end = (start + maxChars).coerceAtMost(text.length)
            chunks += text.substring(start, end)
            start = end
        }
        return chunks
    }
}
