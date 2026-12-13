package com.danielwkh.weime

/**
 * 將語音中的中文數字轉為阿拉伯數字，並支援以「點」分隔的 IP／小數格式。
 * 含一般文字的句子保持原樣，避免改變正常語音輸入語意。
 */
object VoiceNumberNormalizer {
    private val trailingSpeechPunctuation = setOf('。', '，', '、', '！', '？', '；', '：', '…', '.', ',', '!', '?', ';', ':')
    private val spokenDigitAliases = mapOf(
        '洞' to '零',
        '〇' to '零',
        '幺' to '一',
        '么' to '一'
    )
    private val digitMap = mapOf(
        '零' to 0L, '〇' to 0L, '一' to 1L, '二' to 2L, '兩' to 2L, '两' to 2L,
        '三' to 3L, '四' to 4L, '五' to 5L, '六' to 6L, '七' to 7L, '八' to 8L, '九' to 9L
    )
    private val unitMap = mapOf(
        '十' to 10L, '百' to 100L, '千' to 1_000L,
        '萬' to 10_000L, '万' to 10_000L,
        '億' to 100_000_000L, '亿' to 100_000_000L
    )

    fun normalize(text: String): String {
        val compact = text
            .replace("小數點", ".")
            .replace("小数点", ".")
            .replace('點', '.')
            .replace('点', '.')
            .map { spokenDigitAliases[it] ?: it }
            .joinToString("")
            .filterNot(Char::isWhitespace)
            .trimEnd(*trailingSpeechPunctuation.toCharArray())
        if (compact.isEmpty()) return text

        if (compact.contains('.')) {
            normalizeDotted(compact)?.let { return it }
            return text
        }
        return normalizeSegment(compact) ?: text
    }

    /** 解析 IP（四段且每段 0..255）及一般小數／點號格式。 */
    private fun normalizeDotted(value: String): String? {
        val parts = value.split('.')
        if (parts.any { it.isEmpty() }) return null
        val converted = parts.map { normalizeSegment(it) ?: return null }
        if (parts.size == 4 && converted.any { it.toLongOrNull()?.let { n -> n !in 0..255 } != false }) {
            return null
        }
        return if (parts.size >= 2) converted.joinToString(".") else null
    }

    /** 解析單一連續數字片段，支援「洞／幺」及十百千萬億。 */
    private fun normalizeSegment(value: String): String? {
        if (value.all { it in '0'..'9' }) return value
        if (value.any { it !in digitMap && it !in unitMap }) return null
        if (value.all { it in digitMap }) return value.map { digitMap.getValue(it) }.joinToString("")

        return try {
            var total = 0L
            var section = 0L
            var number = 0L
            for (char in value) {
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
            null
        }
    }
}
