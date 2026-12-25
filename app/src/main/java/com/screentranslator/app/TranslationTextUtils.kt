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
