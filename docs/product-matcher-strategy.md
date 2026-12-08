# ProductMatcher 匹配策略

`ProductMatcher` 是商品條碼匹配的純 Kotlin 核心。它不讀取 Android `Context`，也不處理 XLSX 或 `products.tsv`。`ProductDb` 負責載入資料後，把商品 Map 交給它匹配；這樣條碼規則和資料來源可以分開演進。

## 匹配流程

輸入先保留原始字串，再建立只含數字的 `rawDigits`。少於六位數字時直接回傳空候選。空白、標點符號及沒有足夠數字的輸入都會走這條路徑。

若輸入符合目前的標準條碼格式，`normalizeCode` 會移除前導零。它也會移除結尾的 `-1`、`-2`、`-3` 或 `-4`。條碼主體接受四至十四位數字。其他尾碼不會被當成合法變碼規則。

匹配順序如下：

1. 使用正規化後的條碼查 Map，找到時只回傳完整匹配。
2. 完整匹配不存在時，以原始數字字串及正規化字串作為至少六位的包含查詢。
3. 部分匹配按商品名稱去重。
4. 候選最後按商品名稱排序。

`lookupProduct` 要求唯一候選，或接受呼叫端指定的商品名稱。輸出價格時，空白的售價會 fallback 到非會員價；空白的非會員價再 fallback 到有效售價。會員價則保持資料庫原值，不會覆蓋售價。

## 元件關係

目前建議先用架構圖作為團隊快速理解的入口。它比完整簡報更容易跟程式碼一起更新；需要新人培訓或跨團隊介紹時，再把這張圖和測試案例整理成簡短簡報。

```mermaid
flowchart LR
    Scan[掃描或輸入條碼] --> DB[ProductDb\n讀取 products.tsv / XLSX 匯入]
    DB --> M[ProductMatcher]
    M --> N[正規化與變碼規則]
    N --> E[完整碼查找]
    E -->|找不到| P[六位以上部分匹配]
    P --> D[名稱去重與排序]
    E --> R[價格 fallback]
    D --> R
    R --> UI[候選 UI / 商品輸出]
    M -.-> C[128 筆 LRU 查詢快取]
```

## 目前的資料假設

商品 Map 的 key 是 `ProductDb` 載入或匯入時產生的正規化條碼。舊版 `products.tsv` 仍可讀取，檔案層的價格欄位相容處理留在 `ProductDb`，不放進匹配器。

商品名稱是候選去重的 key。因此同一條碼或部分匹配結果若有相同商品名稱，只會保留第一個資料項目。這項行為與現有掃描候選 UI 相容。

## 效能特性

完整匹配是 Map 查詢，平均時間複雜度為 O(1)。部分匹配目前需要掃描商品 Map，時間複雜度為 O(n × q)，其中 `n` 是商品數量，`q` 是查詢字串數量，現時最多兩個。候選排序另需 O(k log k)，`k` 是去重後候選數量。

同一個 `ProductMatcher` 會快取最多 128 個數字查詢。快取使用 access-order 的 LRU 結構，新增第 129 筆時只淘汰最久未使用的一筆，不會整批清空。掃描器重複送出相同條碼時，後續查詢不需再次掃描商品 Map。

快取只保存數字查詢字串和候選結果。它不另外複製商品 Map。`ProductMatcher` 本身會持有目前商品 Map，這是匹配所需的長期資料，不是快取洩漏。商品庫重新匯入時，`ProductDb` 會建立新的 matcher，舊 matcher 在沒有其他引用後即可由 JVM 回收。快取大小由 `ProductMatcherTest.cacheNeverExceedsItsFixedEntryLimit` 固定驗證。

`ProductMatcherPerformanceTest` 以兩萬筆商品驗證部分匹配與重複查詢。若未來商品量大幅增加，應先量測真實條碼分布，再考慮建立六位數索引或按零售商規則建立專用索引。索引必須保留目前的候選去重及名稱排序結果。

`FuzzyMatchPerformanceTest` 以兩萬筆商品執行四十次單一數字錯誤查詢，限制測試時間為十秒，並在 GC 後檢查重複查詢的 retained heap 不超過 48 MiB。這是低階裝置的回歸警戒線，不取代實機 profiling。單一錯誤是預設路徑，因此策略使用無配置的線性距離檢查；只有將容錯距離調高時才使用有限 DP 計算。

模糊條碼查詢會在第一次使用某個商品 Map 時建立 `條碼長度 → 候選商品` 的索引，之後重用索引。若輸入長度為 `L`、最大編輯距離為 `d`，只會檢查長度 `[L-d, L+d]` 的分桶；長度差超過 `d` 的商品不可能符合候選，因此不需要建立編輯距離矩陣或進行字元比較。這把單次查詢的候選掃描量由全部 `n` 筆縮小到相關長度分桶的 `b` 筆，距離計算成本為 O(b × 字串長度)。索引只保存條碼及既有商品物件的引用，不複製商品資料；`ProductDb` 重新載入時會建立新的 `ProductMatcher` 和策略，舊索引可隨舊 matcher 回收。策略預期接收的是商品 Map 快照，不應在同一個 matcher 生命週期內原地修改 Map。

## 擴充其他零售商的變碼規則

目前 `normalizeCode` 把 `-1` 至 `-4` 視為共用基碼規則。其他零售商若使用不同格式，建議不要直接堆疊更多正則表達式，而是抽出規則介面，例如：

```kotlin
interface BarcodeVariantRule {
    fun normalize(raw: String): String?
}
```

後續可以讓 `ProductMatcher` 接受有順序的規則清單。每條規則先處理自己熟悉的格式，第一個成功的規則產生查詢基碼。規則應遵守以下約束：

- 不修改原始輸出條碼。正規化只用於資料匹配。
- 只接受有明確格式的變碼尾碼，避免誤刪一般條碼最後一位。
- 規則失敗時回傳 `null`，讓既有的數字部分匹配流程接手。
- 為每個新格式加入合法、非法、空白、超長及邊界長度測試。
- 規則順序要固定，並在文件中說明衝突時的優先級。

新增零售商規則時，應先在 `ProductMatcherTest` 覆蓋正規化結果，再在 `ProductDbTest` 驗證檔案匯入後的整合行為。只有需要改善大量商品查詢時，才改動索引或快取結構。

## 模糊匹配與拼寫容錯規劃

模糊匹配不應直接加入目前的掃描預設流程。條碼候選錯誤會導致商品和價格誤選，風險高於一般文字輸入。第一階段應保持現有精確匹配和六位部分匹配優先，只有兩者都沒有結果時才評估模糊候選。

目前原型已把模糊能力放在獨立的 `FallbackMatchStrategy` 介面，不讓 `ProductMatcher` 的基本規則混入編輯距離或拼音演算法。`ConservativeFallbackMatchStrategy` 目前支援以下兩種輸入：

- 條碼容錯：只允許明確的單一位數替換、遺漏或多出數字，並要求結果只有一個高信心候選。
- 商品名稱容錯：只在使用者輸入文字搜尋商品時啟用，可考慮名稱標準化、同音字或有限編輯距離。

每個模糊結果都應帶有來源和信心分數。分數低於門檻、候選超過一個，或多個商品分數接近時，應顯示候選讓使用者確認，而不是自動輸出。掃描商品時建議預設關閉條碼模糊匹配，設定頁日後可提供明確的 opt-in 開關。

原型透過 `ProductMatcher.findFallbackMatches` 暴露入口。它會先確認既有精確／部分匹配為空，才呼叫後備策略。原型預設只接受一次編輯錯誤，最多回傳五個候選，最低信心分數為 0.75。它只回傳候選資料，不會接觸 `ImeService` 或自動輸出。

### 候選計分權重

`ConservativeFallbackMatchStrategy` 使用 `FuzzyMatchScoringWeights` 將兩項相似度合併成排序用的 `score`：

```text
editSimilarity = 1 - editDistance / max(inputLength, targetLength, 1)
lengthSimilarity = 1 - abs(inputLength - targetLength) / max(inputLength, targetLength, 1)
score = (editSimilarity × editSimilarityWeight
       + lengthSimilarity × lengthSimilarityWeight)
       / (editSimilarityWeight + lengthSimilarityWeight)
```

預設權重為編輯距離 75%、長度相似度 25%，適合目前條碼單一錯誤的保守策略。`confidence` 仍保留作為最低接受門檻及 UI 信心顯示，不會因排序權重調整而放寬安全門檻。若某零售商的條碼長度非常固定，可以提高 `lengthSimilarityWeight`；若編輯位置及錯誤數更重要，則提高 `editSimilarityWeight`。權重必須是非負數，且總和大於零；排序先比較 `score`，再以 `confidence` 和商品名稱作穩定 tie-breaker。任何調整都應新增代表性候選排序測試，並維持精確／部分匹配優先及人工確認流程。

測試已覆蓋單一數字錯誤、商品名稱錯字、既有匹配優先、多個同分候選及權重改變排序。下一步若要支援拼音或更複雜的零售商規則，應先定義輸入語言、正規化方式及可接受的誤選率，再新增策略實作。模糊候選可以顯示確認提示，但在完成離線測試及使用者確認前，不應接到 `ImeService` 的自動輸出流程。

## 使用者確認介面

目前掃描流程在沒有精確或部分匹配、但找到模糊候選時，會在鍵盤上方顯示「可能是以下商品，請確認」。每個候選會顯示商品名稱、匹配來源、信心百分比及條碼後六碼。候選列沿用既有的垂直 ScrollView，因此超過可視高度時仍可上下滑動。

點擊候選會進入 `onFuzzyCandidateSelected` 回調。回調先確認候選仍在目前顯示清單，再清除提示狀態，最後以候選的原始條碼和商品名稱呼叫既有 `onScanned`。取消按鈕只清除候選，不會輸出任何文字。這個流程保留人工確認，模糊結果不會自動寫入輸入框。
