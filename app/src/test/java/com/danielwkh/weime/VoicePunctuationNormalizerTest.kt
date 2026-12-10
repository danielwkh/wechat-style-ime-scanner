package com.danielwkh.weime

import org.junit.Assert.assertEquals
import org.junit.Test

class VoicePunctuationNormalizerTest {
    @Test
    fun convertsChineseAndEnglishPunctuationAliases() {
        assertEquals("你好，世界！\n", VoicePunctuationNormalizer.normalize("你好逗號世界驚嘆號換行"))
        assertEquals("你有問題？", VoicePunctuationNormalizer.normalize("你有問題問號"))
        assertEquals("版本：2.9.42", VoicePunctuationNormalizer.normalize("版本冒號2.9.42"))
        assertEquals("Hello, world!", VoicePunctuationNormalizer.normalize("Hello comma world exclamation mark"))
        assertEquals("一九二.一六八", VoicePunctuationNormalizer.normalize("一九二點一六八"))
        assertEquals("3.14", VoicePunctuationNormalizer.normalize("3小數點14"))
    }

    @Test
    fun customAliasesOverrideBuiltIns() {
        val aliases = VoicePunctuationNormalizer.parseCustomAliases("星號=*\n分隔線=|")
        assertEquals("A*B|C", VoicePunctuationNormalizer.normalize("A星號B分隔線C", aliases))
    }
}
