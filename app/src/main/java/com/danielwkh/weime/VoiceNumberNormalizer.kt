package com.danielwkh.weime

/**
 * 將「整段都是中文數字」的語音結果轉為阿拉伯數字。
 * 混合一般文字的句子保持原樣，避免改變正常語音輸入語意。
 */
object VoiceNumberNormalizer {
    private val trailingSpeechPunctuation = setOf('。', '，', '、', '！', '？', '.', ',', '!', '?')
    private val digitMap = mapOf(
        '零' to 0L, '〇' to 0L, '一' to 1L, '二' to 2L, '兩' to 2L, '两' to 2L,
        '三' to 3L, '四' to 4L, '五' to 5L, '六' to 6L, '七' to 7L, '八' to 8L, '九' to 9L
    )
    private val unitMap = mapOf('十' to 10L, '百' to 100L, '千' to 1_000L, '萬' to 10_000L, '万' to 10_000L, '億' to 100_000_000L, '亿' to 100_000_000L)

    fun normalize(text: String): String {
        val compact = text.filterNot(Char::isWhitespace).trimEnd(*trailingSpeechPunctuation.toCharArray())
        if (compact.isEmpty() || compact.any { it !in digitMap && it !in unitMap }) return text
        if (compact.all { it in digitMap }) return compact.map { digitMap.getValue(it) }.joinToString("")

        return try {
            var total = 0L
            var section = 0L
            var number = 0L
            for (char in compact) {
                val digit = digitMap[char]
                if (digit != null) {
                    number = digit
                    continue
                }
                val unit = unitMap.getValue(char)
                when {
                    unit < 10_000L -> {
                        val multiplier = if (number == 0L) 1L else number
                        section = Math.addExact(section, Math.multiplyExact(multiplier, unit))
                        number = 0L
                    }
                    else -> {
                        section = Math.addExact(section, number)
                        total = Math.addExact(total, Math.multiplyExact(if (section == 0L) 1L else section, unit))
                        section = 0L
                        number = 0L
                    }
                }
            }
            Math.addExact(Math.addExact(total, section), number).toString()
        } catch (_: ArithmeticException) {
            // 超出 Long 可表示範圍時保留原文，不輸出溢位後的錯誤數字。
            text
        }
    }
}
