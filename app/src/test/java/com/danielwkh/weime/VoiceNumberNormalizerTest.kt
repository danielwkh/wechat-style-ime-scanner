package com.danielwkh.weime

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceNumberNormalizerTest {
    @Test
    fun convertsDigitByDigitChineseNumber() {
        assertEquals("123", VoiceNumberNormalizer.normalize("一二三"))
        assertEquals("007", VoiceNumberNormalizer.normalize("零零七"))
        assertEquals("123", VoiceNumberNormalizer.normalize("一\t二\n三"))
    }

    @Test
    fun convertsChineseUnitNumber() {
        assertEquals("123", VoiceNumberNormalizer.normalize("一百二十三"))
        assertEquals("12000", VoiceNumberNormalizer.normalize("一萬二千"))
    }

    @Test
    fun leavesMixedSentenceUnchanged() {
        assertEquals("買三個", VoiceNumberNormalizer.normalize("買三個"))
        assertEquals("123號", VoiceNumberNormalizer.normalize("123號"))
    }

    @Test
    fun leavesOverflowingUnitNumberUnchanged() {
        val overflowing = "九億".repeat(10)
        assertEquals(overflowing, VoiceNumberNormalizer.normalize(overflowing))
    }
}
