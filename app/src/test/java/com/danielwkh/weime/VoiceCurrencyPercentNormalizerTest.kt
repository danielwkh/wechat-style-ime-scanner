package com.danielwkh.weime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceCurrencyPercentNormalizerTest {
    @Test
    fun normalizesCommonCurrenciesAndDecimals() {
        assertEquals("120元", VoiceCurrencyNormalizer.normalize("一百二十元"))
        assertEquals("120.5元", VoiceCurrencyNormalizer.normalize("一百二十點五元"))
        assertEquals("120元", VoiceCurrencyNormalizer.normalize("120元"))
        assertEquals("HK$100", VoiceCurrencyNormalizer.normalize("港幣一百元"))
        assertEquals("¥88", VoiceCurrencyNormalizer.normalize("人民幣八十八元"))
        assertNull(VoiceCurrencyNormalizer.normalize("買三個蘋果"))
        assertNull(VoiceCurrencyNormalizer.normalize("一百二十公斤"))
    }

    @Test
    fun normalizesPercentFormsWithoutChangingMixedSentences() {
        assertEquals("3.5%", VoicePercentNormalizer.normalize("百分之三點五"))
        assertEquals("100%", VoicePercentNormalizer.normalize("百分之百"))
        assertEquals("12.5%", VoicePercentNormalizer.normalize("十二點五百分比"))
        assertEquals("3.5%", VoicePercentNormalizer.normalize("3.5%"))
        assertNull(VoicePercentNormalizer.normalize("完成三點五個"))
    }
}
