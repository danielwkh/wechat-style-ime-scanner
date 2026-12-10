package com.danielwkh.weime

/** 將常見中文貨幣語音轉為數字加貨幣符號或元。 */
object VoiceCurrencyNormalizer {
    private val pattern = Regex("^(港幣|港币|人民幣|人民币|美元|美金|日圓|日元|英鎊|英镑)?(.+?)(元|圓|圆|蚊|块|塊)$")
    private val currencySymbols = mapOf(
        "港幣" to "HK$", "港币" to "HK$",
        "人民幣" to "¥", "人民币" to "¥",
        "美元" to "US$", "美金" to "US$",
        "日圓" to "¥", "日元" to "¥",
        "英鎊" to "£", "英镑" to "£"
    )

    fun normalize(text: String): String? {
        val match = pattern.matchEntire(text.trim()) ?: return null
        val prefix = match.groupValues[1]
        val rawAmount = match.groupValues[2]
        val amount = VoiceNumberNormalizer.normalize(rawAmount)
        if (amount.isEmpty() || amount.any { it !in "0123456789." } ||
            amount == rawAmount && rawAmount.any { it !in "0123456789." }) return null
        val symbol = currencySymbols[prefix]
        return if (symbol == null) "$amount 元".replace(" 元", "元") else "$symbol$amount"
    }
}
