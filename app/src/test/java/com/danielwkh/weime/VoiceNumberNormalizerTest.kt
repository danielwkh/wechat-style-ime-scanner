package com.danielwkh.weime

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceNumberNormalizerTest {
    @Test
    fun convertsDigitByDigitChineseNumber() {
        assertEquals("123", VoiceNumberNormalizer.normalize("一二三"))
        assertEquals("007", VoiceNumberNormalizer.normalize("零零七"))
        assertEquals("123", VoiceNumberNormalizer.normalize("一\t二\n三"))
        assertEquals("123", VoiceNumberNormalizer.normalize("一二三。"))
        assertEquals("016", VoiceNumberNormalizer.normalize("洞幺六"))
    }

    @Test
    fun convertsChineseUnitNumber() {
        assertEquals("123", VoiceNumberNormalizer.normalize("一百二十三"))
        assertEquals("12000", VoiceNumberNormalizer.normalize("一萬二千"))
        assertEquals("192.168.68.68", VoiceNumberNormalizer.normalize("一九二點一六八點六八點六八"))
        assertEquals("3.14", VoiceNumberNormalizer.normalize("三點一四"))
        assertEquals("192.168.68.68", VoiceNumberNormalizer.normalize("192点168点68点68"))
    }

    @Test
    fun leavesMixedSentenceUnchanged() {
        assertEquals("買三個", VoiceNumberNormalizer.normalize("買三個"))
        assertEquals("123號", VoiceNumberNormalizer.normalize("123號"))
        assertEquals("請撥洞幺六", VoiceNumberNormalizer.normalize("請撥洞幺六"))
        assertEquals("一九二點二五六點一點一", VoiceNumberNormalizer.normalize("一九二點二五六點一點一"))
    }

}
