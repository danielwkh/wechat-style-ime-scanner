package com.danielwkh.weime

import android.content.Context
import org.json.JSONObject

/** 儲存標點使用次數；頻率相同時由呼叫端提供的原始順序決定。 */
object PunctuationFreq {
    private const val PREFS = "punctuationfreq"
    private const val COUNTS = "counts"

    @Volatile private var loaded = false
    private val counts = HashMap<String, Int>()

    @Synchronized
    private fun load(ctx: Context) {
        if (loaded) return
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(COUNTS, null)
        if (!raw.isNullOrBlank()) {
            runCatching {
                val json = JSONObject(raw)
                for (key in json.keys()) {
                    val count = json.optInt(key, 0)
                    if (count > 0) counts[key] = count
                }
            }
        }
        loaded = true
    }

    @Synchronized
    fun rank(ctx: Context, symbols: List<String>): List<String> {
        load(ctx)
        return symbols.withIndex()
            .sortedWith(compareByDescending<IndexedValue<String>> { counts[it.value] ?: 0 }.thenBy { it.index })
            .map { it.value }
    }

    @Synchronized
    fun record(ctx: Context, symbol: String) {
        if (symbol.isBlank()) return
        load(ctx)
        counts[symbol] = (counts[symbol] ?: 0) + 1
        val json = JSONObject()
        counts.forEach { (key, value) -> json.put(key, value) }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(COUNTS, json.toString()).apply()
    }
}
