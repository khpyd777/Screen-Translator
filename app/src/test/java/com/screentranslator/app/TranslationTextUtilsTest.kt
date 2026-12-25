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
    fun longJapaneseChunksRespectLimitAndPreserveSurrogatePairs() {
        val text = "これは翻訳テストです。".repeat(90) + "😀終わり"
        val chunks = TranslationTextUtils.splitForTranslation(text, maxChars = 400, japanese = true)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 400 })
        assertEquals(text, chunks.joinToString(""))
        assertFalse(chunks.any { it.isNotEmpty() && it.last().isHighSurrogate() })
    }
}
