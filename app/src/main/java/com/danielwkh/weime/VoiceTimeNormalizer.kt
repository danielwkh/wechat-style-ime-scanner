package com.danielwkh.weime

/** 將「下午三點半」、「上午九點十五分」轉成 24 小時制時間。 */
object VoiceTimeNormalizer {
    private val pattern = Regex("^(上午|下午|早上|晚上)?(.+?)(?:點|点|時|时|\\.)(.+?)(?:分|分鐘|分钟)?$")

    fun normalize(text: String): String? {
        val match = pattern.matchEntire(text.trim()) ?: return null
        val period = match.groupValues[1]
        val hour = number(match.groupValues[2]) ?: return null
        val minuteText = match.groupValues[3]
        val minute = when (minuteText) {
            "半" -> 30
            "一刻" -> 15
            "三刻" -> 45
            else -> number(minuteText) ?: return null
        }
        if (hour !in 0..23 || minute !in 0..59) return null
        val adjustedHour = when {
            period == "下午" || period == "晚上" -> if (hour in 1..11) hour + 12 else hour
            period == "上午" || period == "早上" -> if (hour == 12) 0 else hour
            else -> hour
        }
        return "%02d:%02d".format(adjustedHour, minute)
    }

    private fun number(value: String): Int? {
        val normalized = VoiceNumberNormalizer.normalize(value.filterNot(Char::isWhitespace))
        if (normalized.isEmpty() || normalized.any { it !in '0'..'9' }) return null
        return normalized.toIntOrNull()
    }
}
