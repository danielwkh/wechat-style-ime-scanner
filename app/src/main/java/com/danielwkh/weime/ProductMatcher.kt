package com.danielwkh.weime

import java.util.LinkedHashMap

/**
 * 純 Kotlin 商品匹配器：負責條碼正規化、完整／部分匹配、候選排序及價格 fallback。
 * 不讀取檔案、不依賴 Android，方便單元測試與日後重用。
 */
class ProductMatcher(
    private val products: Map<String, Product>
) {
    data class Product(
        val name: String,
        val price: String = "",
        val memberPrice: String = "",
        val nonMemberPrice: String = ""
    )

    data class Match(
        val code: String,
        val name: String,
        val price: String = "",
        val memberPrice: String = "",
        val nonMemberPrice: String = ""
    )

    /** 只保留最近使用的 128 個數字查詢，避免長時間掃描造成快取無限增長。 */
    private val matchCache = object : LinkedHashMap<String, List<Match>>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Match>>): Boolean =
            size > MAX_CACHE_ENTRIES
    }
    private val defaultFallbackStrategy: FallbackMatchStrategy = ConservativeFallbackMatchStrategy()

    /** 完整碼優先；否則以至少 6 位連續數字做包含匹配，依品名去重並排序。 */
    fun findMatches(code: String): List<Match> {
        val rawDigits = code.filter { it.isDigit() }
        if (rawDigits.length < 6) return emptyList()
        synchronized(matchCache) { matchCache[rawDigits]?.let { return it } }

        val normalized = (normalizeCode(code) ?: rawDigits).trimStart('0')
        val exact = products[normalized]
        val result = if (exact != null) {
            listOf(exact.toMatch(normalized))
        } else {
            val byName = LinkedHashMap<String, Match>()
            val queries = listOf(rawDigits, normalized).distinct().filter { it.length >= 6 }
            for ((key, product) in products) {
                if (queries.any { key.contains(it) }) {
                    byName.putIfAbsent(product.name, product.toMatch(key))
                }
            }
            byName.values.sortedBy { it.name }
        }

        synchronized(matchCache) {
            matchCache[rawDigits] = result
        }
        return result
    }

    /** 供單元測試確認快取有固定上限，不讓診斷或 UI 依賴此內部細節。 */
    internal fun cachedQueryCount(): Int = synchronized(matchCache) { matchCache.size }

    /**
     * 只有精確／部分匹配沒有結果時才產生模糊候選。
     * 這個入口不會被掃描輸出流程自動呼叫，呼叫端必須自行顯示候選並要求確認。
     */
    fun findFallbackMatches(
        input: String,
        strategy: FallbackMatchStrategy = defaultFallbackStrategy
    ): List<FuzzyMatchCandidate> {
        if (findMatches(input).isNotEmpty()) return emptyList()
        return strategy.find(input, products)
    }

    /** 取得唯一匹配或使用者指定商品的完整資料。 */
    fun lookupProduct(code: String, selectedName: String? = null): Product? {
        val matches = findMatches(code)
        val match = if (selectedName == null) matches.singleOrNull()
        else matches.firstOrNull { it.name == selectedName }
        return match?.let {
            val effectivePrice = it.price.ifBlank { it.nonMemberPrice }
            val effectiveNonMemberPrice = it.nonMemberPrice.ifBlank { effectivePrice }
            Product(it.name, effectivePrice, it.memberPrice, effectiveNonMemberPrice)
        }
    }

    private fun Product.toMatch(code: String) = Match(
        code = code,
        name = name,
        price = price,
        memberPrice = memberPrice,
        nonMemberPrice = nonMemberPrice
    )

    companion object {
        private const val MAX_CACHE_ENTRIES = 128
        private val CODE_PATTERN = Regex("^(\\d{4,14})(?:-[1-4])?$")
        private val MONEY_PATTERN = Regex("^[€$¥£]?\\s*\\d+(?:[.,]\\d+)?\\s*$")

        /** 移除前導零與明確的 -1/-2/-3/-4 變體尾碼。 */
        fun normalizeCode(raw: String): String? {
            val match = CODE_PATTERN.matchEntire(raw.trim()) ?: return null
            return match.groupValues[1].trimStart('0')
        }

        fun isCode(value: String): Boolean = normalizeCode(value) != null

        fun isTextual(value: String): Boolean = value.any { it.isLetter() }

        fun isMoneyLike(value: String): Boolean = MONEY_PATTERN.matches(value.trim())
    }
}
