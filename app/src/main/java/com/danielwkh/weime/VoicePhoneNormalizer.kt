package com.danielwkh.weime

/** 將語音電話格式轉為保留前導零的可讀電話字串。 */
object VoicePhoneNormalizer {
    private val spokenDigits = Regex("[零〇一二兩两三四五六七八九洞幺么]+")
    private val extension = Regex("(?:分機|分机|extension|ext\\.?)\\s*([零〇一二兩两三四五六七八九洞幺么0-9]+)$", RegexOption.IGNORE_CASE)

    fun normalize(text: String): String? {
        var source = text.trim()
        if (source.startsWith("電話")) source = source.removePrefix("電話").trim()
        if (source.startsWith("电话号码")) source = source.removePrefix("电话号码").trim()
        val ext = extension.find(source)
        val mainSource = if (ext == null) source else source.substring(0, ext.range.first).trim()
        val main = normalizeDigitRuns(mainSource)
            .replace('（', '(')
            .replace('）', ')')
            .replace(Regex("\\s+"), "")
        val mainDigits = main.filter { it in '0'..'9' }
        if (mainDigits.length !in 7..15 || main.any { it !in "0123456789()-" }) return null
        if (main.count { it == '(' } != main.count { it == ')' }) return null

        val extensionDigits = ext?.groupValues?.getOrNull(1)?.let { normalizeDigitRuns(it) }
        if (extensionDigits != null && (extensionDigits.isEmpty() || extensionDigits.any { it !in '0'..'9' } || extensionDigits.length > 6)) {
            return null
        }
        return if (extensionDigits == null) main else "$main ext. $extensionDigits"
    }

    private fun normalizeDigitRuns(value: String): String = spokenDigits.replace(value) { match ->
        VoiceNumberNormalizer.normalize(match.value)
    }
}
