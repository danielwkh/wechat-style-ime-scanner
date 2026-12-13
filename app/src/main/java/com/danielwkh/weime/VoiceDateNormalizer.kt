package com.danielwkh.weime

/** 將「二零二六年十二月十日」等中文日期轉成 yyyy-MM-dd。 */
object VoiceDateNormalizer {
    private val datePattern = Regex("^(.+?)年(.+?)月(.+?)(?:日|號|号)$")

    fun normalize(text: String): String? {
        val match = datePattern.matchEntire(text.trim()) ?: return null
        val year = number(match.groupValues[1], 4..4) ?: return null
        val month = number(match.groupValues[2], 1..2) ?: return null
        val day = number(match.groupValues[3], 1..2) ?: return null
        if (month !in 1..12 || day !in 1..daysInMonth(year, month)) return null
        return "%04d-%02d-%02d".format(year, month, day)
    }

    private fun daysInMonth(year: Int, month: Int): Int = when (month) {
        2 -> if (year % 400 == 0 || year % 4 == 0 && year % 100 != 0) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }

    private fun number(value: String, length: IntRange): Int? {
        val normalized = VoiceNumberNormalizer.normalize(value.filterNot(Char::isWhitespace))
        if (normalized.isEmpty() || normalized.any { it !in '0'..'9' }) return null
        val parsed = normalized.toIntOrNull() ?: return null
        return parsed.takeIf { normalized.length in length }
    }
}
