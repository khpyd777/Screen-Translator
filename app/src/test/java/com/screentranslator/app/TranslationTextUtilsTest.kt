package com.screentranslator.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationTextUtilsTest {
    @Test
    fun englishSplitterKeepsDecimalsAbbreviationsAndInitials() {
        val text = "Dr. Smith paid 3.14 dollars. Mr. Jones agreed. J. Brown left!"
        val parts = TranslationTextUtils.splitEnglishTextByPunctuation(text).map { it.first }
        assertEquals(
            listOf("Dr. Smith paid 3.14 dollars.", "Mr. Jones agreed.", "J. Brown left!"),
            parts
        )
        assertFalse(TranslationTextUtils.isEnglishSentenceTerminatorAt("He met Dr.", "He met Dr.".lastIndex))
    }

    @Test
    fun englishSplitterStillSeparatesNormalSentences() {
        val parts = TranslationTextUtils.splitEnglishTextByPunctuation(
            "First sentence. Second sentence! Third sentence?"
        ).map { it.first }
        assertEquals(
            listOf("First sentence.", "Second sentence!", "Third sentence?"),
            parts
        )
    }

    @Test
    fun longEnglishChunksRespectLimitAndPreserveSource() {
        val text = ("This is a complete sentence. ").repeat(80)
        val chunks = TranslationTextUtils.splitForTranslation(text, maxChars = 400, japanese = false)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 400 })
        assertEquals(text, chunks.joinToString(""))
    }

    @Test
    fun japaneseChunkerDoesNotSplitAsciiDecimalPoints() {
        val text = "価格は3.14です。".repeat(20)
        val chunks = TranslationTextUtils.splitForTranslation(text, maxChars = 32, japanese = true)
        assertTrue(chunks.all { it.length <= 32 })
        assertEquals(text, chunks.joinToString(""))
        var offset = 0
        chunks.dropLast(1).forEach { chunk ->
            offset += chunk.length
            assertFalse(offset > 0 && offset < text.length &&
                text[offset - 1] == '.' && text[offset].isDigit())
        }
    }

    @Test
    fun longJapaneseChunksRespectLimitAndPreserveSurrogatePairs() {
        val text = "これは翻訳テストです。".repeat(90) + "😀終わり"
        val chunks = TranslationTextUtils.splitForTranslation(text, maxChars = 400, japanese = true)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 400 })
        assertEquals(text, chunks.joinToString(""))
        assertFalse(chunks.any { it.isNotEmpty() && it.last().isHighSurrogate() })
    }

    @Test
    fun translationLabelWidthNeverExtendsPastRightEdge() {
        assertEquals(80, TranslationTextUtils.availableLabelWidth(20, 100, 80))
        assertEquals(5, TranslationTextUtils.availableLabelWidth(95, 100, 40))
        assertEquals(1, TranslationTextUtils.availableLabelWidth(120, 100, 40))
    }

    @Test
    fun translationCacheKeyNormalizesWhitespaceButKeepsLanguageAndCaseSeparate() {
        assertEquals(
            TranslationTextUtils.translationCacheKey("  Hello\\n world  ", false),
            TranslationTextUtils.translationCacheKey("Hello   world", false)
        )
        assertFalse(
            TranslationTextUtils.translationCacheKey("Hello world", false) ==
                TranslationTextUtils.translationCacheKey("Hello world", true)
        )
        assertFalse(
            TranslationTextUtils.translationCacheKey("Hello", false) ==
                TranslationTextUtils.translationCacheKey("hello", false)
        )
    }

    @Test
    fun dynamicConcurrencyMovesBetweenFourAndEight() {
        val policy = TranslationConcurrencyPolicy(initial = 6)
        repeat(3) { policy.recordResult(success = true, elapsedMs = 500) }
        assertEquals(7, policy.currentLimit())
        repeat(6) { policy.recordResult(success = true, elapsedMs = 400) }
        assertEquals(8, policy.currentLimit())

        repeat(10) { policy.recordResult(success = false, elapsedMs = 5_000) }
        assertEquals(4, policy.currentLimit())
    }
}
