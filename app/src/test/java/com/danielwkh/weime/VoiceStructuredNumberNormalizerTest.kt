package com.danielwkh.weime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceStructuredNumberNormalizerTest {
    @Test
    fun normalizesPhoneWithLeadingZeroAreaCodeAndExtension() {
        assertEquals("09088888888", VoicePhoneNormalizer.normalize("零九零八八八八八八八八"))
        assertEquals("(029)12345678", VoicePhoneNormalizer.normalize("電話（零二九）一二三四五六七八"))
        assertEquals("02-12345678 ext. 305", VoicePhoneNormalizer.normalize("電話零二-一二三四五六七八分機三零五"))
    }

    @Test
    fun rejectsInvalidPhoneAndNormalizesDate() {
        assertNull(VoicePhoneNormalizer.normalize("一九二點二五六點一點一"))
        assertNull(VoicePhoneNormalizer.normalize("一二三四五六"))
        assertNull(VoicePhoneNormalizer.normalize("電話（零二）一二三四五六七八分機三零五五五五五五五"))
        assertEquals("2026-12-10", VoiceDateNormalizer.normalize("二零二六年十二月十日"))
        assertEquals("2024-02-29", VoiceDateNormalizer.normalize("二零二四年二月二十九日"))
        assertNull(VoiceDateNormalizer.normalize("二零二六年十三月十日"))
        assertNull(VoiceDateNormalizer.normalize("二零二六年二月二十九日"))
    }

    @Test
    fun normalizesTime() {
        assertEquals("15:30", VoiceTimeNormalizer.normalize("下午三點半"))
        assertEquals("09:15", VoiceTimeNormalizer.normalize("上午九點十五分"))
        assertNull(VoiceTimeNormalizer.normalize("下午二十五點七十分"))
        assertNull(VoiceTimeNormalizer.normalize("明天三點"))
    }
}
