package com.danielwkh.weime

/** 將語音辨識輸出的標點別名轉成可直接提交的符號。 */
object VoicePunctuationNormalizer {
    private val aliases = linkedMapOf(
        "換行" to "\n",
        "换行" to "\n",
        "新段落" to "\n",
        "省略號" to "……",
        "省略号" to "……",
        "破折號" to "——",
        "破折号" to "——",
        "分號" to "；",
        "分号" to "；",
        "冒號" to "：",
        "冒号" to "：",
        "驚嘆號" to "！",
        "惊叹号" to "！",
        "感嘆號" to "！",
        "感叹号" to "！",
        "問號" to "？",
        "问号" to "？",
        "逗號" to "，",
        "逗号" to "，",
        "頓號" to "、",
        "顿号" to "、",
        "句號" to "。",
        "句号" to "。",
        "左括號" to "（",
        "左括号" to "（",
        "右括號" to "）",
        "右括号" to "）",
        "左方括號" to "［",
        "左方括号" to "［",
        "右方括號" to "］",
        "右方括号" to "］",
        "引號開始" to "「",
        "引号开始" to "「",
        "引號結束" to "」",
        "引号结束" to "」",
        "雙引號" to "“",
        "双引号" to "“",
        "單引號" to "‘",
        "单引号" to "‘",
        "斜線" to "／",
        "斜线" to "／",
        "反斜線" to "＼",
        "反斜线" to "＼",
        "井號" to "＃",
        "井号" to "＃",
        "小數點" to ".",
        "小数点" to ".",
        "點" to ".",
        "点" to ".",
        "comma" to ",",
        "period" to ".",
        "full stop" to ".",
        "question mark" to "?",
        "exclamation mark" to "!",
        "colon" to ":",
        "semicolon" to ";",
        "new line" to "\n",
        "left parenthesis" to "(",
        "right parenthesis" to ")",
        "dash" to "-",
        "ellipsis" to "..."
    )

    fun normalize(text: String, customAliases: Map<String, String> = emptyMap()): String {
        if (text.isEmpty()) return text
        val all = LinkedHashMap<String, String>(customAliases.size + aliases.size).apply {
            putAll(aliases)
            putAll(customAliases.filterKeys { it.isNotBlank() })
        }
        var result = text
        all.entries
            .sortedByDescending { it.key.length }
            .forEach { (spoken, symbol) ->
                result = result.replace(spoken, symbol, ignoreCase = spoken.all { it.code < 128 })
            }
        return result
            .replace(Regex("\\s+([，。！？；：、,.!?;])"), "$1")
            .replace(Regex("\\s*\\n\\s*"), "\n")
    }

    /** 解析設定頁的「別名=符號」格式，每行或分號一筆。 */
    fun parseCustomAliases(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split('\n', ';')
            .mapNotNull { item ->
                val separator = item.indexOf('=')
                if (separator <= 0 || separator == item.lastIndex) return@mapNotNull null
                val alias = item.substring(0, separator).trim()
                val symbol = item.substring(separator + 1).trim()
                if (alias.isBlank() || symbol.isBlank()) null else alias to symbol
            }
            .toMap()
    }
}
