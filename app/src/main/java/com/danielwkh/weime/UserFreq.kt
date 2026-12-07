package com.danielwkh.weime

import android.content.Context

/**
 * 使用者選字學習。
 * 記錄「輸入碼 → 使用者實際選過的字／詞 → 次數」，下次同一串碼出現時把常選的排前面。
 * 存放：SharedPreferences("userfreq")，key = "scheme:code"，value = "字:次數|字:次數|..."。
 */
object UserFreq {
    private const val PREFS = "userfreq"
    private const val MAX_KEYS = 3000

    @Volatile private var loaded = false
    private val counts = HashMap<String, HashMap<String, Int>>()

    @Synchronized
    fun load(ctx: Context) {
        if (loaded) return
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        for ((key, value) in sp.all) {
            val encoded = value as? String ?: continue
            val parsed = HashMap<String, Int>()
            for (pair in encoded.split('|')) {
                val i = pair.lastIndexOf(':')
                if (i <= 0) continue
                val word = pair.substring(0, i)
                val count = pair.substring(i + 1).toIntOrNull() ?: continue
                if (word.isNotEmpty() && count > 0) parsed[word] = count
            }
            if (parsed.isNotEmpty()) counts[key] = parsed
        }
        loaded = true
    }

    @Synchronized
    fun scoreOf(key: String): Map<String, Int> = counts[key] ?: emptyMap()

    @Synchronized
    fun record(ctx: Context, key: String, picked: String) {
        load(ctx)
        val word = picked.trim()
        if (key.isBlank() || word.isEmpty() || word.contains('|') || word.contains(':')) return
        val map = counts.getOrPut(key) { HashMap() }
        map[word] = (map[word] ?: 0) + 1
        if (counts.size > MAX_KEYS) {
            val keys = counts.keys.toList()
            for (i in 0 until keys.size / 2) counts.remove(keys[i])
        }
        val encoded = map.entries.joinToString("|") { "${it.key}:${it.value}" }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(key, encoded).apply()
    }
}
