package com.danielwkh.weime

/** 將「百分之三點五」、「三點五百分比」等語音轉為 3.5%。 */
object VoicePercentNormalizer {
    fun normalize(text: String): String? {
        val value = text.trim()
        val amountText = when {
            value.startsWith("百分之") -> value.removePrefix("百分之")
            value.endsWith("百分比") -> value.removeSuffix("百分比")
            value.endsWith("%") -> value.dropLast(1)
            else -> return null
        }.trim()
        if (amountText.isEmpty()) return null
        val amount = VoiceNumberNormalizer.normalize(amountText)
        if (amount.any { it !in "0123456789." } ||
            amount == amountText && amountText.any { it !in "0123456789." }) return null
        return "$amount%"
    }
}
