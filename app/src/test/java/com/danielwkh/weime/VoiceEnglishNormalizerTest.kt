package com.danielwkh.weime

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceEnglishNormalizerTest {
    @Test
    fun normalizesFullWidthAndMixedWidthLettersWithoutChangingCase() {
        assertEquals("ABC", VoiceEnglishNormalizer.normalize("ＡＢＣ"))
        assertEquals("WeChat", VoiceEnglishNormalizer.normalize("ＷeＣｈａｔ"))
        assertEquals("aBc", VoiceEnglishNormalizer.normalize("ａBｃ"))
    }

    @Test
    fun joinsSpelledLettersButKeepsNormalEnglishWordSpaces() {
        assertEquals("ABC", VoiceEnglishNormalizer.normalize("A B C"))
        assertEquals("IP 192.168.1.1", VoiceEnglishNormalizer.normalize("ＩＰ １９２．１６８．１．１"))
        assertEquals("Hello World", VoiceEnglishNormalizer.normalize("Ｈｅｌｌｏ Ｗｏｒｌｄ"))
        assertEquals("A B test", VoiceEnglishNormalizer.normalize("A B test"))
    }

    @Test
    fun correctsSpokenAbbreviationsWithoutTouchingLargerWords() {
        assertEquals("wtf!", VoiceEnglishNormalizer.normalize("double you tee eff!"))
        assertEquals("btw, see you", VoiceEnglishNormalizer.normalize("B T W, see you"))
        assertEquals("asap", VoiceEnglishNormalizer.normalize("as soon as possible"))
        assertEquals("btw_note", VoiceEnglishNormalizer.normalize("btw_note"))
        assertEquals("between", VoiceEnglishNormalizer.normalize("between"))
    }

    @Test
    fun supportsCustomReplacementAndMixedPunctuationBoundaries() {
        val custom = VoiceEnglishNormalizer.parseCustomReplacements(
            "addr=address\nＷＴＦ=what the fuck;btw=by the way"
        )
        assertEquals("address, what the fuck", VoiceEnglishNormalizer.normalize("addr, ＷＴＦ", custom))
        assertEquals("請輸入by the way,然後", VoiceEnglishNormalizer.normalize("請輸入btw，然後", custom))
        assertEquals("foo-bar_baz", VoiceEnglishNormalizer.normalize("ｆｏｏ-ｂａｒ_ｂａｚ"))
    }
}
