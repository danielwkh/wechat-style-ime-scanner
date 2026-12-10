package com.danielwkh.weime

/** 統一英文全半形、逐字母拼寫，並支援縮寫糾錯及自訂替換。 */
object VoiceEnglishNormalizer {
    private val builtInReplacements = linkedMapOf(
        "double you tee eff" to "wtf",
        "w t f" to "wtf",
        "bee tee double you" to "btw",
        "b t w" to "btw",
        "as soon as possible" to "asap",
        "a s a p" to "asap",
        "i don't know" to "idk",
        "i do not know" to "idk",
        "laughing out loud" to "lol",
        "l o l" to "lol",
        "oh my god" to "omg",
        "o m g" to "omg"
    )

    fun normalize(text: String, customReplacements: Map<String, String> = emptyMap()): String {
        if (text.isEmpty()) return text
        var result = text.map { toHalfWidthAscii(it) }.joinToString("")
        val replacements = LinkedHashMap<String, String>(builtInReplacements.size + customReplacements.size).apply {
            putAll(builtInReplacements)
            customReplacements
                .filterKeys { it.isNotBlank() }
                .forEach { (source, replacement) ->
                    put(source.map { toHalfWidthAscii(it) }.joinToString(""), replacement)
                }
        }
        replacements.entries
            .sortedByDescending { it.key.length }
            .forEach { (source, replacement) ->
                result = replaceTokenAware(result, source, replacement)
            }
        val tokens = result.trim().split(Regex("\\s+"))
        if (tokens.size > 1 && tokens.all { it.length == 1 && it[0].code < 128 && it[0].isLetter() }) {
            return tokens.joinToString("")
        }
        return result
    }

    /** 解析設定頁的「語音詞=標準文字」格式，每行或分號一筆。 */
    fun parseCustomReplacements(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split('\n', ';')
            .mapNotNull { item ->
                val separator = item.indexOf('=')
                if (separator <= 0 || separator == item.lastIndex) return@mapNotNull null
                val source = item.substring(0, separator).trim()
                val replacement = item.substring(separator + 1).trim()
                if (source.isBlank() || replacement.isBlank()) null else source to replacement
            }
            .toMap()
    }

    private fun replaceTokenAware(text: String, source: String, replacement: String): String {
        val asciiWord = source.all { it.code < 128 && (it.isLetterOrDigit() || it == '_' || it.isWhitespace()) }
        if (!asciiWord) return text.replace(source, replacement, ignoreCase = true)
        val escaped = source.trim().split(Regex("\\s+")).joinToString("\\s+") { Regex.escape(it) }
        return text.replace(
            Regex("(?i)(?<![A-Za-z0-9_])$escaped(?![A-Za-z0-9_])"),
            replacement
        )
    }

    private fun toHalfWidthAscii(char: Char): Char = when {
        char.code in 0xFF01..0xFF5E -> (char.code - 0xFEE0).toChar()
        char == '\u3000' -> ' '
        else -> char
    }
}
