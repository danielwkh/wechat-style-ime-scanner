package com.danielwkh.weime

import android.content.Context
import android.net.Uri
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.ZipFile

/**
 * 商品庫：條碼 → 商品名稱／售價（非會員價）／會員價。資料存在 App 私有目錄的 products.tsv，匯入後離線可用。
 * 舊版只有兩欄的 products.tsv 仍可讀取；匯入 xlsx 時會自動找出條碼、名稱、售價及會員價欄位。
 */
object ProductDb {
    /** Map 與 matcher 必須從同一份商品快照發布，避免匯入期間讀到不一致狀態。 */
    private data class DbSnapshot(
        val map: Map<String, ProductMatcher.Product>,
        val matcher: ProductMatcher
    )

    @Volatile private var snapshot: DbSnapshot? = null

    class ImportResult(
        val count: Int, val added: Int, val updated: Int, val skipped: Int,
        val codeLabels: String, val nameLabel: String
    )

    private class Plan(
        val entry: String,
        val codeCols: List<Int>,
        val nameCol: Int,
        val priceCol: Int,
        val memberPriceCol: Int,
        val nonMemberPriceCol: Int,
        val codeLabels: String,
        val nameLabel: String,
        val score: Double
    )

    private val CODE_KEYS = listOf(
        "商品條碼", "商品条码", "產品條碼", "产品条码", "國際條碼", "国际条码", "條形碼", "条形码",
        "條碼", "条码", "條碼值", "条码值", "barcode", "bar code", "ean", "upc", "gtin",
        "商品編碼", "商品编码", "貨品編碼", "货品编码", "國際碼", "国际码"
    )
    private val NAME_KEYS = listOf(
        "商品名稱", "商品名称", "產品名稱", "产品名称", "貨品名稱", "货品名称", "貨物名稱", "货物名称",
        "品項名稱", "品项名称", "品項", "品项", "產品名", "产品名", "商品名", "品名", "貨名", "货名", "名稱", "名称",
        "productname", "itemname", "name", "description", "title", "product", "item"
    )
    private val PRICE_KEYS = listOf(
        "原價", "原价", "原售價", "原售价", "售價", "售价", "零售價", "零售价", "單價", "单价", "價格", "价格",
        "price", "retailprice", "sellingprice", "saleprice", "unitprice", "normalprice"
    )
    private val MEMBER_PRICE_KEYS = listOf(
        "會員價", "会员价", "會員價格", "会员价格", "會員售價", "会员售价", "vip價", "vip价", "memberprice", "member_price", "vipprice"
    )
    private val NON_MEMBER_PRICE_KEYS = listOf(
        "非會員價", "非会员价", "非會員價格", "非会员价格", "非會員售價", "非会员售价", "一般價", "一般价",
        "nonmemberprice", "non_member_price", "regularprice", "normalprice", "retailprice"
    )
    private fun file(ctx: Context) = File(ctx.filesDir, "products.tsv")

    fun hasDatabase(ctx: Context): Boolean = file(ctx).let { it.isFile && it.length() > 0L }

    private fun codeBase(raw: String): String? = ProductMatcher.normalizeCode(raw)
    private fun isCode(v: String) = ProductMatcher.isCode(v)
    private fun isTextual(v: String) = ProductMatcher.isTextual(v)
    private fun isMoneyLike(v: String): Boolean = ProductMatcher.isMoneyLike(v)

    private fun currentSnapshot(ctx: Context): DbSnapshot {
        snapshot?.let { return it }
        synchronized(this) {
            snapshot?.let { return it }
            val m = HashMap<String, ProductMatcher.Product>()
            val f = file(ctx)
            if (f.exists()) {
                f.forEachLine { line ->
                    val fields = line.split('\t', limit = 5)
                    if (fields.size >= 2 && fields[0].isNotBlank()) {
                        val storedPrice = fields.getOrNull(2).orEmpty()
                        val storedNonMemberPrice = fields.getOrNull(4).orEmpty().ifBlank { storedPrice }
                        m[fields[0]] = ProductMatcher.Product(
                            name = fields.getOrNull(1).orEmpty(),
                            price = storedPrice.ifBlank { storedNonMemberPrice },
                            memberPrice = fields.getOrNull(3).orEmpty(),
                            nonMemberPrice = storedNonMemberPrice
                        )
                    }
                }
            }
            val frozen = m.toMap()
            return DbSnapshot(frozen, ProductMatcher(frozen)).also { snapshot = it }
        }
    }

    private fun matcher(ctx: Context): ProductMatcher {
        return currentSnapshot(ctx).matcher
    }

    fun count(ctx: Context): Int = currentSnapshot(ctx).map.size

    fun findMatches(ctx: Context, code: String): List<ProductMatcher.Match> = matcher(ctx).findMatches(code)

    fun findFallbackMatches(ctx: Context, code: String): List<FuzzyMatchCandidate> =
        matcher(ctx).findFallbackMatches(code)

    fun lookup(ctx: Context, code: String): String? = matcher(ctx).findMatches(code).singleOrNull()?.name

    /** 取得唯一匹配或使用者指定商品的完整資料。 */
    fun lookupProduct(ctx: Context, code: String, selectedName: String? = null): ProductMatcher.Product? =
        matcher(ctx).lookupProduct(code, selectedName)

    /** 用工作表前幾十列判斷哪些欄是條碼、哪一欄是名稱；找不到就回傳 null。 */
    private fun detect(entry: String, sample: List<List<String>>): Plan? {
        val rows = sample.filter { r -> r.any { it.isNotBlank() } }
        if (rows.size < 2) return null

        // 標題列：前 5 列中，沒有條碼樣式的數字、且至少有 2 格文字的那一列
        var h = -1
        for (i in 0 until minOf(5, rows.size)) {
            val r = rows[i]
            if (r.none { isCode(it.trim()) } && r.count { isTextual(it) } >= 2) { h = i; break }
        }
        val header = if (h >= 0) rows[h].map { it.trim() } else emptyList()
        val data = if (h >= 0) rows.drop(h + 1) else rows
        if (data.isEmpty()) return null
        val ncols = rows.maxOf { it.size }

        fun labelOf(c: Int) = header.getOrNull(c)?.takeIf { it.isNotBlank() } ?: "第${c + 1}欄"

        val explicitCodeCols = ArrayList<Int>()
        val inferredCodeCols = ArrayList<Int>()
        var nameCol = -1
        var nameScore = -1.0
        for (c in 0 until ncols) {
            val v = data.mapNotNull { r -> r.getOrNull(c)?.trim()?.takeIf { it.isNotEmpty() } }
            val label = header.getOrNull(c)?.lowercase() ?: ""
            val codeRatio = if (v.isEmpty()) 0.0 else v.count { isCode(it) }.toDouble() / v.size
            val textRatio = if (v.isEmpty()) 0.0 else v.count { isTextual(it) }.toDouble() / v.size
            val distinct = if (v.isEmpty()) 0.0 else v.toSet().size.toDouble() / v.size
            val avgLen = if (v.isEmpty()) 0.0 else v.map { it.length }.average()

            val headerHit = CODE_KEYS.any { label.contains(it) }
            val isExplicitCode = headerHit && (v.isEmpty() || codeRatio >= 0.5)
            val isInferredCode = !headerHit && v.size >= 3 && codeRatio >= 0.8
            if (isExplicitCode) {
                explicitCodeCols.add(c)
                continue
            }
            if (isInferredCode) {
                inferredCodeCols.add(c)
                continue
            }
            if (v.isNotEmpty() && textRatio >= 0.6) {
                val exact = NAME_KEYS.any { label == it }
                val hit = NAME_KEYS.any { label.contains(it) }
                // 名稱欄：標題吻合優先；內容大多不重複、文字較長（排除「門店名稱」這種全部一樣的欄）
                val score = (if (exact) 200.0 else if (hit) 100.0 else 0.0) + distinct * 60 + minOf(avgLen, 30.0)
                if (score > nameScore) { nameScore = score; nameCol = c }
            }
        }
        val codeCols = if (explicitCodeCols.isNotEmpty()) explicitCodeCols else inferredCodeCols
        if (codeCols.isEmpty() || nameCol < 0) return null
        fun compact(value: String) = value.lowercase().replace(" ", "").replace("_", "")
        fun findHeaderColumn(keys: List<String>, blocked: List<String> = emptyList()): Int {
            return header.indexOfFirst { raw ->
                val label = compact(raw)
                blocked.none { label.contains(compact(it)) } &&
                    keys.any { label.contains(compact(it)) }
            }
        }
        val priceCol = findHeaderColumn(PRICE_KEYS, MEMBER_PRICE_KEYS + NON_MEMBER_PRICE_KEYS)
        val memberPriceCol = findHeaderColumn(MEMBER_PRICE_KEYS)
        val nonMemberPriceCol = findHeaderColumn(NON_MEMBER_PRICE_KEYS)
        return Plan(
            entry, codeCols, nameCol, priceCol, memberPriceCol, nonMemberPriceCol,
            codeCols.joinToString("、") { labelOf(it) }, labelOf(nameCol),
            nameScore + codeCols.size * 10
        )
    }

    @Synchronized
    fun import(ctx: Context, uri: Uri): ImportResult {
        val tmp = File(ctx.cacheDir, "import.xlsx")
        val input = ctx.contentResolver.openInputStream(uri) ?: throw IllegalStateException("無法開啟檔案")
        input.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
        try {
            val zip = try {
                ZipFile(tmp)
            } catch (e: Exception) {
                throw IllegalStateException("不是有效的 xlsx 檔案（不支援舊版 .xls）")
            }
            return zip.use { z ->
                val shared = XlsxReader.sharedStrings(z)
                var best: Plan? = null
                for (entry in XlsxReader.sheetEntries(z)) {
                    val sample = ArrayList<List<String>>()
                    XlsxReader.forEachRow(z, entry, shared, 80) { sample.add(it) }
                    val plan = detect(entry, sample) ?: continue
                    val b = best
                    if (b == null || plan.score > b.score) best = plan
                }
                val plan = best ?: throw IllegalStateException("找不到商品資料：檔案裡需要有「條碼」和「名稱」類的欄位")

                // 補全模式：保留原有商品庫，條碼和名稱都相同的略過，沒有的新增，條碼相同但名稱不同的更新名稱
                val m = HashMap<String, ProductMatcher.Product>(currentSnapshot(ctx).map)
                val seen = HashSet<String>()
                var added = 0
                var updated = 0
                var skipped = 0
                XlsxReader.forEachRow(z, plan.entry, shared) { r ->
                    val name = r.getOrNull(plan.nameCol)?.trim().orEmpty()
                    if (name.isNotEmpty() && isTextual(name)) {
                        val explicitNonMemberPrice = r.getOrNull(plan.nonMemberPriceCol)?.trim().orEmpty()
                        val detectedPrice = r.getOrNull(plan.priceCol)?.trim().orEmpty().ifBlank {
                            r.withIndex().firstOrNull { (index, value) ->
                                index !in plan.codeCols && index != plan.memberPriceCol &&
                                    index != plan.nonMemberPriceCol && isMoneyLike(value)
                            }?.value?.trim().orEmpty()
                        }
                        val price = detectedPrice.ifBlank { explicitNonMemberPrice }
                        val memberPrice = r.getOrNull(plan.memberPriceCol)?.trim().orEmpty()
                        // 非會員價就是售價／原價；保留舊版獨立欄位作為相容 fallback。
                        val nonMemberPrice = explicitNonMemberPrice.ifBlank { price }
                        for (c in plan.codeCols) {
                            val code = r.getOrNull(c)?.trim().orEmpty()
                            val k = codeBase(code)
                            if (k != null) {
                                if (k.isEmpty() || !seen.add(k)) continue   // 同一檔案內重複的條碼只處理第一次
                                val product = ProductMatcher.Product(name, price, memberPrice, nonMemberPrice)
                                val old = m[k]
                                when {
                                    old == null -> { m[k] = product; added++ }
                                    old == product -> skipped++
                                    else -> { m[k] = product; updated++ }
                                }
                            }
                        }
                    }
                }
                if (m.isEmpty()) throw IllegalStateException("找不到有效的條碼資料")
                val tmpOut = File(ctx.filesDir, "products.tsv.tmp")
                tmpOut.bufferedWriter().use { w ->
                    for ((k, product) in m) {
                        val fields = listOf(product.name, product.price, product.memberPrice, product.nonMemberPrice)
                            .map { it.replace('\t', ' ').replace('\n', ' ') }
                        w.write(k + "\t" + fields.joinToString("\t") + "\n")
                    }
                }
                val target = file(ctx)
                try {
                    Files.move(tmpOut.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                    Files.move(tmpOut.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
                val frozen = m.toMap()
                snapshot = DbSnapshot(frozen, ProductMatcher(frozen))
                ImportResult(m.size, added, updated, skipped, plan.codeLabels, plan.nameLabel)
            }
        } finally {
            tmp.delete()
        }
    }

    // ---------- 雲端同步（自用） ----------
    private fun getJson(url: String): org.json.JSONObject {
        val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        conn.connectTimeout = 30000
        conn.readTimeout = 60000
        conn.setRequestProperty("User-Agent", "WeiMe")
        conn.setRequestProperty("Accept-Encoding", "gzip")
        try {
            if (conn.responseCode !in 200..299) throw IllegalStateException("雲端回應 ${conn.responseCode}")
            val stream = if (conn.contentEncoding?.contains("gzip", true) == true)
                java.util.zip.GZIPInputStream(conn.inputStream) else conn.inputStream
            return org.json.JSONObject(stream.bufferedReader().use { it.readText() })
        } finally { conn.disconnect() }
    }

    /** 由雲端商品庫同步：分頁攞齊再套用最新改動，雲端為準，本機獨有商品保留。 */
    fun syncCloud(ctx: Context, progress: (String) -> Unit): ImportResult {
        val base = "https://qsv2.t2wgtntp7y.workers.dev"
        progress("連接雲端商品庫…")
        val meta = getJson("$base/api/products?mode=meta")
        val gen = meta.optString("generation")
        val chunks = meta.optInt("chunkCount", 0)
        if (gen.isEmpty() || chunks <= 0) throw IllegalStateException("雲端商品庫資料異常")
        val byId = java.util.concurrent.ConcurrentHashMap<String, org.json.JSONObject>()
        // 10 頁同時攞，唔好逐頁等（110 頁逐頁要成分鐘）
        val done = java.util.concurrent.atomic.AtomicInteger(0)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(10)
        try {
            val futures = (0 until chunks).map { cursor ->
                pool.submit<Unit> {
                    val page = getJson("$base/api/products?mode=page&generation=$gen&cursor=$cursor")
                    val arr = page.optJSONArray("products")
                    if (arr != null) for (i in 0 until arr.length()) {
                        val prod = arr.optJSONObject(i) ?: continue
                        val key = prod.optString("id").ifBlank { prod.optString("barcode") }
                        if (key.isNotBlank()) byId[key] = prod
                    }
                    progress("同步中… ${done.incrementAndGet()}/$chunks 頁")
                }
            }
            for (f in futures) f.get()
        } finally { pool.shutdown() }
        // 套用未 merge 嘅最新改動（新商品／改名／改價）。
        // 呢步失敗唔可以靜靜跳過，否則會食舊資料但報同步成功（2027-01-01 改名要同步兩次先啱）。
        val delta = try {
            getJson("$base/api/products?mode=since&since=${meta.optLong("deltaBaseRevision", 0)}")
        } catch (_: Exception) {
            try {
                getJson("$base/api/products?mode=since&since=${meta.optLong("deltaBaseRevision", 0)}")
            } catch (e: Exception) {
                throw IllegalStateException("攞唔到最新改動，同步未完成，請再撳一次同步")
            }
        }
        run {
            val changed = delta.optJSONArray("changed")
            if (changed != null) for (i in 0 until changed.length()) {
                val prod = changed.optJSONObject(i) ?: continue
                val key = prod.optString("id").ifBlank { prod.optString("barcode") }
                if (key.isBlank()) continue
                val old = byId[key]
                if (old == null) {
                    if (prod.optString("name").isNotBlank()) byId[key] = prod
                } else {
                    val keys = prod.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = prod.optString(k)
                        if (v.isNotBlank() || !old.has(k)) old.put(k, v)
                    }
                }
            }
            val deleted = delta.optJSONArray("deleted")
            if (deleted != null) for (i in 0 until deleted.length()) {
                val d = deleted.opt(i)
                val key = if (d is org.json.JSONObject) d.optString("id") else d?.toString().orEmpty()
                byId.remove(key)
            }
        }

        val m = HashMap<String, ProductMatcher.Product>(currentSnapshot(ctx).map)
        var added = 0; var updated = 0; var skipped = 0
        for (prod in byId.values) {
            val name = prod.optString("name").trim()
            if (name.isEmpty()) continue
            val price = prod.optString("price").trim()
            var member = prod.optString("member").trim()
            if (member == price) member = ""   // 會員價等於售價即係冇會員優惠
            val product = ProductMatcher.Product(name, price, member, price)
            for (raw in listOf(prod.optString("barcode"), prod.optString("barcode2"))) {
                val k = codeBase(raw.trim()) ?: continue
                if (k.isEmpty()) continue
                val old = m[k]
                when {
                    old == null -> { m[k] = product; added++ }
                    old == product -> skipped++
                    else -> { m[k] = product; updated++ }
                }
            }
        }
        if (m.isEmpty()) throw IllegalStateException("雲端冇有效商品資料")
        val tmpOut = File(ctx.filesDir, "products.tsv.tmp")
        tmpOut.bufferedWriter().use { w ->
            for ((k, product) in m) {
                val fields = listOf(product.name, product.price, product.memberPrice, product.nonMemberPrice)
                    .map { it.replace('\t', ' ').replace('\n', ' ') }
                w.write(k + "\t" + fields.joinToString("\t") + "\n")
            }
        }
        val target = file(ctx)
        try {
            Files.move(tmpOut.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(tmpOut.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        val frozen = m.toMap()
        snapshot = DbSnapshot(frozen, ProductMatcher(frozen))
        return ImportResult(m.size, added, updated, skipped, "雲端", "雲端")
    }
}
