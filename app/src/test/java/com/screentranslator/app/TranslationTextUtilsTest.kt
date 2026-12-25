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
    fun recognitionContentSignatureIgnoresOrderAndWhitespacePositionNoise() {
        val beforeScroll = listOf("Hello world" to false, "こんにちは" to true)
        val afterScroll = listOf(" こんにちは " to true, "Hello\nworld" to false)

        assertEquals(
            TranslationTextUtils.recognitionContentSignature(beforeScroll),
            TranslationTextUtils.recognitionContentSignature(afterScroll)
        )
    }

    @Test
    fun recognitionContentSignatureDetectsChangedTextLanguageAndDuplicateCount() {
        val original = TranslationTextUtils.recognitionContentSignature(
            listOf("Hello" to false, "こんにちは" to true)
        )
        assertFalse(original == TranslationTextUtils.recognitionContentSignature(
            listOf("Hello there" to false, "こんにちは" to true)
        ))
        assertFalse(original == TranslationTextUtils.recognitionContentSignature(
            listOf("Hello" to true, "こんにちは" to true)
        ))
        assertFalse(original == TranslationTextUtils.recognitionContentSignature(
            listOf("Hello" to false, "Hello" to false, "こんにちは" to true)
        ))
    }

    @Test
    fun fullScreenLayoutRecognizesLongMultiLineEnglishParagraphs() {
        val paragraph = "Anna was walking while she was playing on her mobile phone and suddenly it fell on the ground."
        assertTrue(TranslationTextUtils.isParagraphLayout(paragraph, 3, japanese = false))
        assertTrue(
            TranslationTextUtils.isParagraphLayout(
                paragraph,
                3,
                japanese = false,
                lineTexts = listOf(
                    "Anna was walking while she",
                    "was playing on her mobile phone",
                    "and suddenly it fell on the ground"
                )
            )
        )
    }

    @Test
    fun fullScreenLayoutKeepsShortMultiLineMenuTitleAndSingleWordsSeparate() {
        assertFalse(
            TranslationTextUtils.isParagraphLayout("STELLAR OVERDRIVE", 2, japanese = false)
        )
        assertFalse(
            TranslationTextUtils.isParagraphLayout("START", 1, japanese = false)
        )
        assertFalse(
            TranslationTextUtils.isParagraphLayout("OPTIONS DIGICAM REPLAY CREDITS", 1, japanese = false)
        )
        assertFalse(
            TranslationTextUtils.isParagraphLayout(
                "OPTIONS DIGICAM REPLAY CREDITS",
                4,
                japanese = false,
                lineTexts = listOf("OPTIONS", "DIGICAM", "REPLAY", "CREDITS")
            )
        )
    }

    @Test
    fun fullScreenLayoutRecognizesLongMultiLineJapaneseParagraphs() {
        val paragraph = "彼女は携帯電話を見ながら歩いていて、突然携帯電話を地面に落としてしまいました。"
        assertTrue(TranslationTextUtils.isParagraphLayout(paragraph, 2, japanese = true))
        assertTrue(
            TranslationTextUtils.isParagraphLayout(
                paragraph,
                2,
                japanese = true,
                lineTexts = listOf(
                    "彼女は携帯電話を見ながら歩いていて",
                    "突然携帯電話を地面に落としてしまいました"
                )
            )
        )
    }

    @Test
    fun paragraphContextMatchesCroppedPartButRejectsShortMenuLabels() {
        val full = "Anna was walking while she was playing on her mobile phone and suddenly it fell."
        assertTrue(
            TranslationTextUtils.matchesParagraphContext(
                "Anna was walking while she was playing",
                full
            )
        )
        assertFalse(
            TranslationTextUtils.matchesParagraphContext("START", full)
        )
    }

    @Test
    fun translationViewKeyUsesNormalizedSourceAndOccurrenceInsteadOfCoordinates() {
        val firstPass = TranslationTextUtils.translationViewKey("  Start\n Game  ", false, 0)
        val shiftedPass = TranslationTextUtils.translationViewKey("Start   Game", false, 0)
        val repeatedLabel = TranslationTextUtils.translationViewKey("Start Game", false, 1)
        val japaneseLabel = TranslationTextUtils.translationViewKey("Start Game", true, 0)

        assertEquals(firstPass, shiftedPass)
        assertFalse(firstPass == repeatedLabel)
        assertFalse(firstPass == japaneseLabel)
    }

    @Test
    fun translationCacheKeyNormalizesWhitespaceButKeepsLanguageAndCaseSeparate() {
        assertEquals(
            TranslationTextUtils.translationCacheKey("  Hello\n world  ", false),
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
    fun selectedEnglishModeRejectsJapaneseAndOtherWritingSystems() {
        assertTrue(TranslationTextUtils.matchesSelectedSourceLanguage("Hello, world!", japanese = false))
        assertTrue(TranslationTextUtils.matchesSelectedSourceLanguage("I", japanese = false))
        assertFalse(TranslationTextUtils.matchesSelectedSourceLanguage("こんにちは", japanese = false))
        assertFalse(TranslationTextUtils.matchesSelectedSourceLanguage("Hello 日本語", japanese = false))
        assertFalse(TranslationTextUtils.matchesSelectedSourceLanguage("Привет", japanese = false))
        assertFalse(TranslationTextUtils.matchesSelectedSourceLanguage("1234 %", japanese = false))
    }

    @Test
    fun selectedJapaneseModeRequiresKanaAndRejectsUnrelatedScripts() {
        assertTrue(TranslationTextUtils.matchesSelectedSourceLanguage("これは日本語です", japanese = true))
        assertTrue(TranslationTextUtils.matchesSelectedSourceLanguage("このGameは面白い", japanese = true))
        assertFalse(TranslationTextUtils.matchesSelectedSourceLanguage("Hello world", japanese = true))
        assertFalse(TranslationTextUtils.matchesSelectedSourceLanguage("这是中文", japanese = true))
        assertFalse(TranslationTextUtils.matchesSelectedSourceLanguage("設定", japanese = true))
        assertFalse(TranslationTextUtils.matchesSelectedSourceLanguage("こんにちは Привет", japanese = true))
    }

    @Test
    fun selectedLanguageFilteringIsAppliedToEachLineOfMixedParagraphs() {
        val lines = listOf(
            "Hello world",
            "こんにちは日本語",
            "Welcome こんにちは"
        )
        assertEquals(
            listOf("Hello world"),
            lines.filter { TranslationTextUtils.matchesSelectedSourceLanguage(it, japanese = false) }
        )
        assertEquals(
            listOf("こんにちは日本語", "Welcome こんにちは"),
            lines.filter { TranslationTextUtils.matchesSelectedSourceLanguage(it, japanese = true) }
        )
    }

}
