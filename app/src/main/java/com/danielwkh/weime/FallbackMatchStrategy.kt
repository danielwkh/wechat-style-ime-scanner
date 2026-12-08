package com.danielwkh.weime

import java.util.PriorityQueue

/** 模糊候選的來源，供 UI 決定顯示方式與是否要求確認。 */
enum class FuzzyMatchOrigin {
    BARCODE_TYPO,
    PRODUCT_NAME
}

/**
 * 模糊候選排序用權重。兩項權重會自動按總和正規化，方便日後在設定或零售商策略中調整。
 * editSimilarityWeight 越高越偏重編輯距離，lengthSimilarityWeight 越高越偏重長度接近程度。
 */
data class FuzzyMatchScoringWeights(
    val editSimilarityWeight: Double = 0.75,
    val lengthSimilarityWeight: Double = 0.25
) {
    init {
        require(editSimilarityWeight >= 0.0) { "editSimilarityWeight 不可為負數" }
        require(lengthSimilarityWeight >= 0.0) { "lengthSimilarityWeight 不可為負數" }
        require(editSimilarityWeight + lengthSimilarityWeight > 0.0) { "至少需要一項正權重" }
    }

    fun score(editSimilarity: Double, lengthSimilarity: Double): Double {
        val total = editSimilarityWeight + lengthSimilarityWeight
        return (editSimilarity * editSimilarityWeight + lengthSimilarity * lengthSimilarityWeight) / total
    }
}

/**
 * 模糊候選不會直接取代既有 Match。
 * confidence 範圍為 0.0..1.0，數值越高代表編輯距離相對越小。
 * score 是依可調權重計算的排序分數，範圍同樣為 0.0..1.0。
 */
data class FuzzyMatchCandidate(
    val code: String,
    val name: String,
    val product: ProductMatcher.Product,
    val origin: FuzzyMatchOrigin,
    val editDistance: Int,
    val confidence: Double,
    val score: Double
)

/**
 * 後備匹配策略介面。策略只負責產生候選，不負責自動輸出或修改輸入框內容。
 */
fun interface FallbackMatchStrategy {
    fun find(input: String, products: Map<String, ProductMatcher.Product>): List<FuzzyMatchCandidate>
}

/**
 * 保守的單一錯誤原型：
 * - 數字輸入使用條碼容錯，允許一個替換、插入或刪除。
 * - 非數字輸入使用商品名稱容錯，允許一個編輯錯誤。
 * - 預設最多回傳五個候選，並要求至少 0.75 信心分數。
 * - 候選排序預設以 75% 編輯距離相似度及 25% 長度相似度計分。
 * - 條碼候選按商品條碼長度分桶，只查詢輸入長度 ± maxEditDistance 的分桶。
 */
class ConservativeFallbackMatchStrategy(
    private val maxEditDistance: Int = 1,
    private val minConfidence: Double = 0.75,
    private val maxResults: Int = 5,
    private val scoringWeights: FuzzyMatchScoringWeights = FuzzyMatchScoringWeights()
) : FallbackMatchStrategy {
    /** 條碼及名稱索引會重用同一份商品 Map 快照；商品庫更新時由 ProductMatcher 建立新策略／快照。 */
    private var indexedProducts: Map<String, ProductMatcher.Product>? = null
    private var barcodeLengthIndex: Map<Int, List<BarcodeEntry>> = emptyMap()
    private var normalizedNameIndex: List<NameEntry> = emptyList()

    init {
        require(maxEditDistance >= 1) { "maxEditDistance 必須至少為 1" }
        require(minConfidence in 0.0..1.0) { "minConfidence 必須介乎 0.0 與 1.0" }
        require(maxResults > 0) { "maxResults 必須大於 0" }
    }

    override fun find(
        input: String,
        products: Map<String, ProductMatcher.Product>
    ): List<FuzzyMatchCandidate> {
        val trimmed = input.trim()
        if (trimmed.isEmpty() || products.isEmpty()) return emptyList()

        val digits = trimmed.filter { it.isDigit() }
        val useBarcode = digits.length >= 6 && trimmed.all { it.isDigit() || it == '-' || it.isWhitespace() }
        val candidates = if (useBarcode) {
            findBarcodeCandidates(digits, products)
        } else {
            findNameCandidates(trimmed, products)
        }
        return retainTopCandidates(candidates)
    }

    private fun findBarcodeCandidates(
        inputDigits: String,
        products: Map<String, ProductMatcher.Product>
    ): Sequence<FuzzyMatchCandidate> = sequence {
        ensureIndexes(products)
        val minimumLength = maxOf(0, inputDigits.length - maxEditDistance)
        val maximumLength = inputDigits.length + maxEditDistance
        for (length in minimumLength..maximumLength) {
            for (entry in barcodeLengthIndex[length].orEmpty()) {
                val distance = boundedDistance(inputDigits, entry.code, maxEditDistance) ?: continue
                yield(
                    candidate(
                        entry.code,
                        entry.product,
                        FuzzyMatchOrigin.BARCODE_TYPO,
                        distance,
                        inputDigits.length,
                        entry.code.length
                    )
                )
            }
        }
    }

    private fun ensureIndexes(
        products: Map<String, ProductMatcher.Product>
    ) {
        synchronized(this) {
            if (indexedProducts === products) return

            val rebuilt = HashMap<Int, MutableList<BarcodeEntry>>()
            val rebuiltNames = ArrayList<NameEntry>(products.size)
            for ((code, product) in products) {
                rebuilt.getOrPut(code.length) { ArrayList() }.add(BarcodeEntry(code, product))
                rebuiltNames += NameEntry(code, product, normalizeText(product.name))
            }
            barcodeLengthIndex = rebuilt.mapValues { (_, entries) -> entries.toList() }
            normalizedNameIndex = rebuiltNames
            indexedProducts = products
        }
    }

    private fun findNameCandidates(
        input: String,
        products: Map<String, ProductMatcher.Product>
    ): Sequence<FuzzyMatchCandidate> {
        val normalizedInput = normalizeText(input)
        if (normalizedInput.isEmpty()) return emptySequence()
        ensureIndexes(products)
        return normalizedNameIndex.asSequence().mapNotNull { entry ->
            if (entry.normalizedName.isEmpty()) return@mapNotNull null
            val distance = boundedDistance(normalizedInput, entry.normalizedName, maxEditDistance)
                ?: return@mapNotNull null
            candidate(
                entry.code,
                entry.product,
                FuzzyMatchOrigin.PRODUCT_NAME,
                distance,
                normalizedInput.length,
                entry.normalizedName.length
            )
        }
    }

    /** 只保留最好的 maxResults 筆，避免大量商品時建立完整候選清單。 */
    private fun retainTopCandidates(
        candidates: Sequence<FuzzyMatchCandidate>
    ): List<FuzzyMatchCandidate> {
        val top = PriorityQueue<FuzzyMatchCandidate>(maxResults, candidateOrder.reversed())
        for (candidate in candidates) {
            if (candidate.confidence < minConfidence) continue
            if (top.size < maxResults) {
                top += candidate
            } else if (candidateOrder.compare(candidate, top.peek()) < 0) {
                top.poll()
                top += candidate
            }
        }
        return top.toList().sortedWith(candidateOrder)
    }

    private fun candidate(
        code: String,
        product: ProductMatcher.Product,
        origin: FuzzyMatchOrigin,
        distance: Int,
        inputLength: Int,
        targetLength: Int
    ): FuzzyMatchCandidate {
        val scale = maxOf(inputLength, targetLength, 1)
        val confidence = 1.0 - distance.toDouble() / scale
        val lengthSimilarity = 1.0 - kotlin.math.abs(inputLength - targetLength).toDouble() / scale
        val score = scoringWeights.score(confidence, lengthSimilarity)
        return FuzzyMatchCandidate(code, product.name, product, origin, distance, confidence, score)
    }

    private fun normalizeText(value: String): String = value
        .lowercase()
        .filterNot { it.isWhitespace() || it.isPunctuation() }

    /** 計算有限編輯距離；超過上限時立即停止，避免模糊掃描耗用過多 CPU。 */
    private fun boundedDistance(left: String, right: String, limit: Int): Int? {
        if (kotlin.math.abs(left.length - right.length) > limit) return null
        if (left == right) return 0
        if (limit == 1) return distanceWithinOne(left, right)

        var previous = IntArray(right.length + 1) { it }
        for (i in left.indices) {
            val current = IntArray(right.length + 1)
            current[0] = i + 1
            var rowMinimum = current[0]
            for (j in right.indices) {
                val cost = if (left[i] == right[j]) 0 else 1
                current[j + 1] = minOf(
                    current[j] + 1,
                    previous[j + 1] + 1,
                    previous[j] + cost
                )
                rowMinimum = minOf(rowMinimum, current[j + 1])
            }
            if (rowMinimum > limit) return null
            previous = current
        }
        return previous[right.length].takeIf { it <= limit }
    }

    /** 單一錯誤的常見路徑不建立矩陣，避免每筆商品產生暫時陣列。 */
    private fun distanceWithinOne(left: String, right: String): Int? {
        if (left.length == right.length) {
            var differences = 0
            for (i in left.indices) {
                if (left[i] != right[i] && ++differences > 1) return null
            }
            return differences
        }

        val shorter: String
        val longer: String
        if (left.length + 1 == right.length) {
            shorter = left
            longer = right
        } else if (right.length + 1 == left.length) {
            shorter = right
            longer = left
        } else {
            return null
        }
        var shortIndex = 0
        var longIndex = 0
        var skipped = false
        while (shortIndex < shorter.length && longIndex < longer.length) {
            if (shorter[shortIndex] == longer[longIndex]) {
                shortIndex++
                longIndex++
            } else if (skipped) {
                return null
            } else {
                skipped = true
                longIndex++
            }
        }
        return 1
    }

    private data class BarcodeEntry(
        val code: String,
        val product: ProductMatcher.Product
    )

    private data class NameEntry(
        val code: String,
        val product: ProductMatcher.Product,
        val normalizedName: String
    )

    private val candidateOrder = compareByDescending<FuzzyMatchCandidate> { it.score }
        .thenByDescending { it.confidence }
        .thenBy { it.name }
}

private fun Char.isPunctuation(): Boolean = category == CharCategory.CONNECTOR_PUNCTUATION ||
    category == CharCategory.DASH_PUNCTUATION ||
    category == CharCategory.START_PUNCTUATION ||
    category == CharCategory.END_PUNCTUATION ||
    category == CharCategory.INITIAL_QUOTE_PUNCTUATION ||
    category == CharCategory.FINAL_QUOTE_PUNCTUATION ||
    category == CharCategory.OTHER_PUNCTUATION
