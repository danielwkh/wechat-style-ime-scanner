package com.danielwkh.weime

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.ClipData
import android.content.Context
import android.content.res.Configuration
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.text.TextUtils
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.Executors
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.sqrt

/** 鍵盤上按住並拖動即可移動游標；明確抑制的手勢（字母選字、刪除）由按鍵自行處理。 */
class KeyboardRoot(
    ctx: Context,
    private val stepX: Int,
    private val stepY: Int,
    private val onStart: () -> Unit,
    private val onMove: (dx: Int, dy: Int) -> Unit,
    private val onEnd: () -> Unit,
    private val onHideKeyboard: () -> Unit = {},
    private val onSwitchIme: () -> Unit = {}
) : LinearLayout(ctx) {
    var suppress = false
    var onAnyTouch: (() -> Unit)? = null
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var accX = 0f
    private var accY = 0f
    private var longPressed = false
    private var gestureExcluded = false
    private var safeTapPending = false
    private var safeTapX = 0f
    private var safeTapY = 0f
    // 動作感應降敏 50%：需要更明確的位移才進入游標拖動。
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop * 2

    private fun excludedAt(parent: ViewGroup, x: Float, y: Float): Boolean {
        for (i in parent.childCount - 1 downTo 0) {
            val child = parent.getChildAt(i)
            if (child.visibility != View.VISIBLE || x < child.left || x >= child.right ||
                y < child.top || y >= child.bottom) continue
            if (child.tag == "ime_no_cursor_gesture") return true
            if (child is ViewGroup && excludedAt(child, x - child.left, y - child.top)) return true
        }
        return false
    }

    private fun cancelChildren() {
        val now = SystemClock.uptimeMillis()
        val c = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, downX, downY, 0)
        super.dispatchTouchEvent(c)
        c.recycle()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN || ev.actionMasked == MotionEvent.ACTION_POINTER_DOWN) onAnyTouch?.invoke()
        // 底部安全區屬於鍵盤視窗，會截住系統收起／切換輸入法圖示的觸控，
        // 所以在安全區內自行處理點擊，模仿系統行為：左邊收起、右邊切換。
        if (paddingBottom > 0 && ev.y >= height - paddingBottom) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // 撳落即刻觸發，唔等放手，避免手指微移令點擊失效。
                    when {
                        ev.x < width / 4f -> onHideKeyboard()
                        ev.x > width * 3f / 4f -> onSwitchIme()
                    }
                    return true
                }
                MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> return true
            }
        }
        if (longPressed && ev.actionMasked == MotionEvent.ACTION_POINTER_DOWN) return true
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                suppress = false
                gestureExcluded = excludedAt(this, ev.x, ev.y)
                downX = ev.x; downY = ev.y
                lastX = ev.x; lastY = ev.y
                longPressed = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (suppress || gestureExcluded) return super.dispatchTouchEvent(ev)
                if (longPressed) {
                    accX += ev.x - lastX
                    accY += ev.y - lastY
                    lastX = ev.x; lastY = ev.y
                    while (accX >= stepX) { onMove(1, 0); accX -= stepX }
                    while (accX <= -stepX) { onMove(-1, 0); accX += stepX }
                    while (accY >= stepY) { onMove(0, 1); accY -= stepY }
                    while (accY <= -stepY) { onMove(0, -1); accY += stepY }
                    return true
                }
                if (abs(ev.x - downX) > slop || abs(ev.y - downY) > slop) {
                    longPressed = true
                    accX = 0f
                    accY = 0f
                    cancelChildren()
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    onStart()
                    accX = ev.x - downX
                    accY = ev.y - downY
                    lastX = ev.x; lastY = ev.y
                    while (accX >= stepX) { onMove(1, 0); accX -= stepX }
                    while (accX <= -stepX) { onMove(-1, 0); accX += stepX }
                    while (accY >= stepY) { onMove(0, 1); accY -= stepY }
                    while (accY <= -stepY) { onMove(0, -1); accY += stepY }
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (longPressed) {
                    longPressed = false
                    onEnd()
                    return true
                }
                gestureExcluded = false
            }
        }
        return super.dispatchTouchEvent(ev)
    }
}

class ImeService : InputMethodService(), LifecycleOwner {
    companion object {
        @Volatile var pending: String? = null
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Appearance.wrap(newBase))
    }

    private val registry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = registry
    private var visualContext: Context? = null
    private var visualNight = -1
    private var inputViewNight = -1

    private var mode = 0            // 0 中文拼音, 1 英文, 2 符號, 3 九宮格數字
    private var symbolCategory = "常用"
    private var lastLetterMode = 0
    private var scheme = 0          // 中文輸入法：0 拼音, 1 速成, 2 倉頡
    private var cjWarned = false
    private var shift = false
    private var capsLock = false
    private var lastShiftTap = 0L
    private val comp = StringBuilder()
    private var cands: List<Pair<String, Int>> = emptyList()
    private var relatedCands: List<Pair<String, Int>> = emptyList()
    /** 目前顯示的關聯詞是接在哪個詞之後（用尾字續接）；空白表示不在關聯詞模式。 */
    private var relatedTail = ""
    private val userWordFreq = LinkedHashMap<String, Long>()
    private val userWordFreqKey = "userWordFreq"
    private lateinit var kbRoot: KeyboardRoot
    private lateinit var bottomBar: LinearLayout
    private lateinit var candBar: LinearLayout
    private lateinit var keyArea: LinearLayout
    private lateinit var scanPanel: FrameLayout
    private lateinit var pv: PreviewView
    private lateinit var scanBtn: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("kb", Context.MODE_PRIVATE) }
    private val zhPunctuation = listOf("，", "。", "？", "！", "、", "：", "；", "（", "）", "「", "」", "【", "】", "…", "～")
    private val enPunctuation = listOf(",", ".", "?", "!", ";", ":", "'", "\"", "(", ")", "[", "]", "-", "_", "@", "#", "&", "*", "/", "\\")
    private val strokePunctuationOptions = (zhPunctuation + enPunctuation + listOf("+", "=", "\$", "%", "7")).distinct()
    private val strokePunctuationDefaults = strokePunctuationOptions.take(9)
    private val punctuationSymbols = strokePunctuationOptions.toSet()
    private val strokePunctuationKey = "strokePunctuation"

    // 掃描相關
    private val scanner = BarcodeScanning.getClient()
    private val camExec = Executors.newSingleThreadExecutor()
    private var camProvider: ProcessCameraProvider? = null
    @Volatile private var scanning = false
    @Volatile private var scanDone = false
    private var choosingProduct = false
    private var fuzzyCandidates: List<FuzzyMatchCandidate> = emptyList()
    private val ocr = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val ocrSeen = HashMap<String, Int>()
    private var scanStart = 0L
    private var lastOcr = 0L
    private var lastLookupHint = 0L
    private var outName = false          // false＝輸出條碼數字，true＝輸出商品名
    private var scanClearEnabled = true  // 掃描後是否先清除輸入框原有內容
    private var fullCodeEnabled = false  // 掃描輸出完整條碼；關閉時只輸出末六碼
    private lateinit var outBtn: TextView

    // 頂部工具欄／剪貼板／表情／簡繁
    private lateinit var midFrame: FrameLayout
    private lateinit var toolbar: HorizontalScrollView
    private lateinit var candScroll: HorizontalScrollView
    private lateinit var productCandScroll: ScrollView
    private lateinit var productCandBar: LinearLayout
    private lateinit var clipChip: LinearLayout
    private lateinit var clipChipText: TextView
    private lateinit var convBtn: TextView
    private lateinit var scanClearBtn: TextView
    private lateinit var fullCodeBtn: TextView
    private lateinit var extraPanel: FrameLayout
    private var notice = false
    private var simplified = false
    private var convWarned = false
    private var lastKeyH = 0
    private val clips = ArrayList<String>()
    private var clipSuggest: String? = null
    private var clipTime = 0L
    private var clipDismissed: String? = null
    private val cm by lazy { getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager }
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { onClipChanged() }
    private val s2t: android.icu.text.Transliterator? by lazy {
        try { android.icu.text.Transliterator.getInstance("Hans-Hant") }
        catch (_: Throwable) {
            try { android.icu.text.Transliterator.getInstance("Simplified-Traditional") } catch (_: Throwable) { null }
        }
    }
    private val t2s: android.icu.text.Transliterator? by lazy {
        try { android.icu.text.Transliterator.getInstance("Hant-Hans") }
        catch (_: Throwable) {
            try { android.icu.text.Transliterator.getInstance("Traditional-Simplified") } catch (_: Throwable) { null }
        }
    }

    private val ic: InputConnection? get() = currentInputConnection
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun color(id: Int): Int = ContextCompat.getColor(visualContext(), id)
    private fun dimen(id: Int): Int {
        val v = resources.getDimensionPixelSize(id)
        // 鍵盤高度加約 6%（按鍵行同面板），工具欄／候選欄不變。
        return when (id) {
            R.dimen.kb_compact_row_height, R.dimen.kb_stroke_key_height,
            R.dimen.kb_stroke_panel_height, R.dimen.kb_panel_height -> (v * 1.06f).toInt()
            else -> v
        }
    }

    /** 讓既有輸入法服務也能在外觀設定或系統夜間模式改變後更新資源。 */
    private fun visualContext(): Context {
        val night = Appearance.effectiveNight(this)
        if (visualContext == null || visualNight != night) {
            visualNight = night
            visualContext = Appearance.wrap(this)
        }
        return visualContext!!
    }

    /** 將既有 cell 呼叫的色彩語意轉成可隨系統日夜模式變化的資源色。 */
    private fun uiColor(value: String): Int = when (value.uppercase()) {
        "#202124" -> color(R.color.kb_bg)
        "#303134", "#343638", "#FFFFFF" -> color(R.color.kb_key_bg)
        "#D0D0D0", "#EDEDED", "#FFF3C4" -> color(R.color.kb_key_bg_special)
        "#4A4A4A" -> color(R.color.kb_key_bg_dark)
        "#242629" -> color(R.color.kb_popup_bg)
        "#07C160" -> color(R.color.kb_accent)
        "#8A8A8A" -> color(R.color.kb_hint)
        "#66000000" -> color(R.color.kb_overlay)
        "#E53935" -> color(R.color.kb_record)
        "#D32F2F" -> color(R.color.kb_error)
        "#000000" -> color(R.color.kb_camera_bg)
        else -> Color.parseColor(value)
    }

    /** 每次按鍵都記錄目前使用的鍵盤（中／英／符號／數字、Shift），下次顯示時還原。 */
    private fun saveState() {
        prefs.edit().putInt("mode", mode).putInt("last", lastLetterMode).putInt("scheme", scheme).putBoolean("shift", shift).apply()
    }

    private fun loadUserWordFreq() {
        userWordFreq.clear()
        try {
            val obj = JSONObject(prefs.getString(userWordFreqKey, "{}"))
            for (key in obj.keys()) userWordFreq[key] = obj.optLong(key, 0L)
        } catch (_: Exception) { }
    }

    private fun saveUserWordFreq() {
        val obj = JSONObject()
        for ((word, count) in userWordFreq) obj.put(word, count)
        prefs.edit().putString(userWordFreqKey, obj.toString()).apply()
    }

    private fun recordWord(word: String) {
        val value = word.trim()
        if (value.isEmpty() || value.length > 80 || value.any { it.isWhitespace() }) return
        userWordFreq[value] = (userWordFreq[value] ?: 0L) + 1L
        saveUserWordFreq()
    }

    private fun sortByUserFrequency(values: List<Pair<String, Int>>): List<Pair<String, Int>> =
        values.withIndex().sortedWith(
            compareByDescending<IndexedValue<Pair<String, Int>>> { userWordFreq[it.value.first] ?: 0L }
                .thenBy { it.index }
        ).map { it.value }

    /** 產生關聯詞候選；已使用過的詞會依本機累積頻率排前面。 */
    private fun relatedWordsFor(word: String): List<Pair<String, Int>> {
        if (word.isBlank()) return emptyList()
        if (!RelatedWords.isReady()) RelatedWords.load(this)
        val out = ArrayList<Pair<String, Int>>()
        for (w in RelatedWords.related(word)) out.add(w to 0)
        return sortByUserFrequency(out).take(40)
    }

    /** 第 3 組功能只在筆畫輸入法完成選字後顯示關聯詞。 */
    private fun strokeRelatedActive() = mode == 0 && scheme == CjEngine.STROKE

    override fun onCreate() {
        super.onCreate()
        registry.currentState = Lifecycle.State.CREATED
        mode = prefs.getInt("mode", 0)
        lastLetterMode = prefs.getInt("last", 0)
        shift = prefs.getBoolean("shift", false)
        outName = prefs.getBoolean("outName", false)
        scanClearEnabled = prefs.getBoolean("scanClearEnabled", true)
        fullCodeEnabled = prefs.getBoolean("fullCodeEnabled", false)
        simplified = prefs.getBoolean("simp", false)
        loadUserWordFreq()
        UserFreq.load(this)
        loadClips()
        try { cm.addPrimaryClipChangedListener(clipListener) } catch (_: Exception) {}
        if (mode !in 0..3) mode = 0
        if (lastLetterMode !in 0..1) lastLetterMode = 0
        scheme = prefs.getInt("scheme", 0)
        if (scheme !in 0..3) scheme = 0
        Thread {
            CjEngine.load(this)
            // 關聯詞表（assets/related.tsv）一起在背景載入，避免第一次選字時卡頓
            RelatedWords.load(this)
        }.start()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try { cm.removePrimaryClipChangedListener(clipListener) } catch (_: Exception) {}
        stopVoice(true)
        Thread { Asr.release() }.start()
        camProvider?.unbindAll()
        registry.currentState = Lifecycle.State.DESTROYED
        camExec.shutdown()
        scanner.close()
        ocr.close()
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        inputViewNight = Appearance.effectiveNight(this)
        kbRoot = KeyboardRoot(
            this, dp(18), dp(60),
            onStart = { cursorStart() },
            onMove = { dx, dy -> moveCursor(dx, dy) },
            onEnd = { keyArea.alpha = 1f },
            onHideKeyboard = { hideKeyboard() },
            onSwitchIme = {
                (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)?.showInputMethodPicker()
            }
        ).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(color(R.color.kb_bg))
            onAnyTouch = { stopDelRepeat() }
            setPadding(0, 0, 0, 0)
        }
        ViewCompat.setOnApplyWindowInsetsListener(kbRoot) { view, insets ->
            val navigationBottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            val gestureBottom = insets.getInsets(WindowInsetsCompat.Type.mandatorySystemGestures()).bottom
            // 手勢導航時 navigationBars 可能太細，但系統仍在左右下角顯示
            // 收起鍵盤／切換輸入法圖示；保留最少 28dp，避免壓住底部按鍵。
            val safeBottom = maxOf(navigationBottom, gestureBottom, dp(28))
            if (::bottomBar.isInitialized) {
                bottomBar.layoutParams = LinearLayout.LayoutParams(-1, safeBottom)
            }
            insets
        }
        ViewCompat.requestApplyInsets(kbRoot)
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(color(R.color.kb_bg_toolbar))
            tag = "ime_no_cursor_gesture"
        }
        midFrame = FrameLayout(this)

        // 工具欄：剪貼板、簡繁、表情、語音、設定
        toolbar = object : HorizontalScrollView(this@ImeService) {
            override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                        kbRoot.suppress = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        kbRoot.suppress = false
                        parent?.requestDisallowInterceptTouchEvent(false)
                    }
                }
                return super.dispatchTouchEvent(ev)
            }

            override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
                if (ev.actionMasked == MotionEvent.ACTION_DOWN || ev.actionMasked == MotionEvent.ACTION_MOVE) {
                    kbRoot.suppress = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                return super.onInterceptTouchEvent(ev)
            }

            override fun onTouchEvent(ev: MotionEvent): Boolean {
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                        kbRoot.suppress = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        kbRoot.suppress = false
                        parent?.requestDisallowInterceptTouchEvent(false)
                    }
                }
                return super.onTouchEvent(ev)
            }
        }.apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_ALWAYS
        }
        val tools = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(color(R.color.kb_bg_toolbar))
            layoutParams = FrameLayout.LayoutParams(-2, -1)
            minimumWidth = dp(7 * 40)
        }
        fun tool(label: String, size: Float, click: () -> Unit): TextView {
            val t = cell(label, size, "#303134", Color.LTGRAY, click).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color(R.color.kb_key_bg))
                }
            }
            tools.addView(t, LinearLayout.LayoutParams(dp(34), dimen(R.dimen.kb_small_button_height)).apply { setMargins(dimen(R.dimen.kb_key_margin), 0, dimen(R.dimen.kb_key_margin), 0) })
            return t
        }
        fun scanClearTool(): TextView {
            val t = cell("", 10f, "#303134", Color.LTGRAY) {
                scanClearEnabled = !scanClearEnabled
                prefs.edit().putBoolean("scanClearEnabled", scanClearEnabled).apply()
                updateScanClearButton()
            }.apply {
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color(R.color.kb_key_bg))
                }
            }
            tools.addView(t, LinearLayout.LayoutParams(dimen(R.dimen.kb_toggle_button_width), dimen(R.dimen.kb_small_button_height)).apply { setMargins(dimen(R.dimen.kb_key_margin), 0, dimen(R.dimen.kb_key_margin), 0) })
            return t
        }
        tool("📷", 15f) { toggleScan() }
        scanClearBtn = scanClearTool()
        updateScanClearButton()
        fullCodeBtn = cell("", 10f, "#303134", Color.LTGRAY) {
            fullCodeEnabled = !fullCodeEnabled
            prefs.edit().putBoolean("fullCodeEnabled", fullCodeEnabled).apply()
            updateFullCodeButton()
        }.apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color(R.color.kb_key_bg))
            }
        }
        tools.addView(fullCodeBtn, LinearLayout.LayoutParams(dimen(R.dimen.kb_toggle_button_width), dimen(R.dimen.kb_small_button_height)).apply { setMargins(dimen(R.dimen.kb_key_margin), 0, dimen(R.dimen.kb_key_margin), 0) })
        updateFullCodeButton()
        tool("📋", 15f) { openClipPanel() }
        convBtn = tool(if (simplified) "简" else "繁", 15f) { toggleSimplified() }
        tool("😀", 15f) { openEmojiPanel(1) }
        tool("🎤", 15f) { startVoice() }
        tool("⚙", 15f) { openSettings() }
        toolbar.addView(tools)

        // 候選字列
        candScroll = object : HorizontalScrollView(this@ImeService) {
            override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                        kbRoot.suppress = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        kbRoot.suppress = false
                        parent?.requestDisallowInterceptTouchEvent(false)
                    }
                }
                return super.dispatchTouchEvent(ev)
            }

            override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
                if (ev.actionMasked == MotionEvent.ACTION_DOWN || ev.actionMasked == MotionEvent.ACTION_MOVE) {
                    kbRoot.suppress = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                return super.onInterceptTouchEvent(ev)
            }
        }.apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
        }
        candBar = LinearLayout(this)
        candScroll.addView(candBar)

        productCandScroll = object : ScrollView(this@ImeService) {
            override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                        kbRoot.suppress = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        kbRoot.suppress = false
                        parent?.requestDisallowInterceptTouchEvent(false)
                    }
                }
                return super.dispatchTouchEvent(ev)
            }
        }.apply {
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            visibility = View.GONE
        }
        productCandBar = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        productCandScroll.addView(productCandBar)

        // 剛複製的文字：顯示在工具欄位置，點文字貼上，∨ 開剪貼板，✕ 關閉
        clipChip = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(10), 0, 0, 0)
        }
        clipChip.addView(TextView(this).apply { text = "📋"; textSize = 17f; gravity = Gravity.CENTER; setTextColor(color(R.color.kb_text_secondary)) })
        clipChipText = TextView(this).apply {
            textSize = 17f
            setTextColor(color(R.color.kb_text_primary))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(8), 0)
            setOnClickListener { useSuggestedClip() }
        }
        clipChip.addView(clipChipText, LinearLayout.LayoutParams(0, -1, 1f))
        clipChip.addView(TextView(this).apply {
            text = "∨"; textSize = 18f; gravity = Gravity.CENTER; setTextColor(color(R.color.kb_text_secondary))
            setOnClickListener { openClipPanel() }
        }, LinearLayout.LayoutParams(dimen(R.dimen.kb_close_button_width), -1))
        clipChip.addView(TextView(this).apply {
            text = "✕"; textSize = 16f; gravity = Gravity.CENTER; setTextColor(color(R.color.kb_text_secondary))
            setOnClickListener { dismissClip() }
        }, LinearLayout.LayoutParams(dimen(R.dimen.kb_close_button_width), -1))

        midFrame.addView(toolbar, FrameLayout.LayoutParams(-1, -1))
        midFrame.addView(candScroll, FrameLayout.LayoutParams(-1, -1))
        midFrame.addView(clipChip, FrameLayout.LayoutParams(-1, -1))
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(color(R.color.kb_bg_toolbar))
        }
        topRow.addView(midFrame, LinearLayout.LayoutParams(0, dimen(R.dimen.kb_toolbar_height), 1f))
        // 收起掣固定喺工具欄右邊，唔使捲動工具列先見到（仿微信輸入法）。
        topRow.addView(cell("∨", 18f, "#D0D0D0") { hideKeyboard() },
            LinearLayout.LayoutParams(dp(40), dimen(R.dimen.kb_button_height)).apply { setMargins(dp(4), 0, 0, 0) })

        outBtn = cell(if (outName) "輸出名" else "輸出碼", 13f, "#D0D0D0") {
            outName = !outName
            prefs.edit().putBoolean("outName", outName).apply()
            outBtn.text = if (outName) "輸出名" else "輸出碼"
        }
        topRow.addView(outBtn, LinearLayout.LayoutParams(dimen(R.dimen.kb_tool_button_width), dimen(R.dimen.kb_button_height)).apply { setMargins(dp(4), 0, 0, 0) })
        scanBtn = cell("掃描", 15f, "#07C160", Color.WHITE) { toggleScan() }
        topRow.addView(scanBtn, LinearLayout.LayoutParams(dimen(R.dimen.kb_scan_button_width), dimen(R.dimen.kb_button_height)).apply { setMargins(dp(4), 0, dp(6), 0) })
        top.addView(productCandScroll, LinearLayout.LayoutParams(-1, 0))
        top.addView(topRow, LinearLayout.LayoutParams(-1, dimen(R.dimen.kb_toolbar_height)))

        keyArea = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dimen(R.dimen.kb_key_area_padding_h), dimen(R.dimen.kb_key_area_padding_v), dimen(R.dimen.kb_key_area_padding_h), dimen(R.dimen.kb_key_area_padding_bottom))
            setBackgroundColor(color(R.color.kb_bg))
        }

        // 掃描面板：和鍵盤同樣大小，直接在鍵盤範圍內顯示相機畫面
        pv = PreviewView(this).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
        scanPanel = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(color(R.color.kb_camera_bg))
        }
        scanPanel.addView(pv, FrameLayout.LayoutParams(-1, -1))
        scanPanel.addView(TextView(this).apply {
            text = "把條碼對準畫面"
            setTextColor(color(R.color.kb_text_on_accent))
            textSize = 14f
            gravity = Gravity.CENTER
            setBackgroundColor(color(R.color.kb_overlay))
        }, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        kbRoot.addView(top)
        kbRoot.addView(keyArea)
        kbRoot.addView(scanPanel, LinearLayout.LayoutParams(-1, dimen(R.dimen.kb_panel_height)))
        extraPanel = NoDragFrame(this).apply {
            visibility = View.GONE
            setBackgroundColor(color(R.color.kb_bg))
        }
        kbRoot.addView(extraPanel, LinearLayout.LayoutParams(-1, dimen(R.dimen.kb_panel_height)))
        // 自己嘅底部欄：左 ∨ 收起、右 🌐 切換輸入法。系統圖示喺鍵盤視窗之外，
        // 觸控去唔到我哋度，所以喺視窗入面畫返兩個掣，撳落實收到。
        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(color(R.color.kb_bg))
            tag = "ime_no_cursor_gesture"
            val hideBtn = TextView(this@ImeService).apply {
                text = "∨"; textSize = 16f; gravity = Gravity.CENTER
                setTextColor(color(R.color.kb_text_secondary))
                setOnClickListener { hideKeyboard() }
            }
            addView(hideBtn, LinearLayout.LayoutParams(dp(64), -1))
            addView(View(this@ImeService), LinearLayout.LayoutParams(0, -1, 1f))
            val switchBtn = TextView(this@ImeService).apply {
                text = "🌐"; textSize = 14f; gravity = Gravity.CENTER
                setOnClickListener {
                    (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)?.showInputMethodPicker()
                }
            }
            addView(switchBtn, LinearLayout.LayoutParams(dp(64), -1))
        }
        kbRoot.addView(bottomBar, LinearLayout.LayoutParams(-1, dp(28)))
        render()
        showCands()
        return kbRoot
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        comp.clear()
        cands = emptyList()
        relatedCands = emptyList()
        relatedTail = ""
        if (::candBar.isInitialized) showCands()
        pending?.let {
            currentInputConnection?.commitText(VoiceTextNormalizer.normalize(this, it), 1)
            pending = null
            // 語音返回後，自動把同一個鍵盤重新顯示出來
            handler.postDelayed({ requestShowSelf(0) }, 200)
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        refreshAppearanceViewIfNeeded()
        if (!prefs.contains("outName") && ProductDb.hasDatabase(this)) {
            prefs.edit().putBoolean("outName", true).apply()
        }
        outName = prefs.getBoolean("outName", outName)
        if (::outBtn.isInitialized) outBtn.text = if (outName) "輸出名" else "輸出碼"
        checkClip()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::kbRoot.isInitialized) {
            handler.post { refreshAppearanceViewIfNeeded() }
        }
    }

    private fun refreshAppearanceViewIfNeeded() {
        val next = Appearance.effectiveNight(this)
        if (!::kbRoot.isInitialized || inputViewNight == next) return
        setInputView(onCreateInputView())
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        stopDelRepeat()
        stopScan()
        stopVoice(true)
        closePanel()
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        stopDelRepeat()
        stopScan()
        stopVoice(true)
        closePanel()
    }

    // ---------- UI ----------
    private fun cell(t: CharSequence, size: Float, bg: String, fg: Int = Color.BLACK, click: () -> Unit): TextView =
        TextView(this).apply {
            text = t
            textSize = size
            val backgroundColor = uiColor(bg)
            val textColor = when {
                bg.equals("#07C160", ignoreCase = true) -> color(R.color.kb_text_on_accent)
                bg.equals("#4A4A4A", ignoreCase = true) -> color(R.color.kb_text_on_accent)
                fg == Color.GRAY || fg == Color.LTGRAY -> color(R.color.kb_text_secondary)
                else -> color(R.color.kb_text_primary)
            }
            setTextColor(textColor)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(backgroundColor)
                cornerRadius = dp(6).toFloat()
            }
            setOnClickListener {
                click()
                saveState()
            }
        }

    /** 底部模式鍵：不使用 compound drawable 或多行字型，避免123旁出現疊加三角形。 */
    private fun bottomModeKey(label: String, click: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 15f
            setTextColor(color(R.color.kb_text_primary))
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(0, 0, 0, 0)
            compoundDrawablePadding = 0
            setCompoundDrawables(null, null, null, null)
            tag = "ime_no_cursor_gesture"
            background = GradientDrawable().apply {
                setColor(color(R.color.kb_key_bg_special))
                cornerRadius = dp(6).toFloat()
            }
            setOnClickListener {
                click()
                saveState()
            }
        }

    private data class DeletedUnit(val text: String, val composing: Boolean)
    private var delView: View? = null
    private var deleteGestureActive = false
    private var delRepeatRun: Runnable? = null

    private fun stopDelRepeat() {
        delRepeatRun?.let { handler.removeCallbacks(it) }
        delRepeatRun = null
        deleteGestureActive = false
        delView?.alpha = 1f
        delView = null
    }

    private fun deleteUnit(): DeletedUnit? {
        if (comp.isNotEmpty()) {
            val ch = comp.substring(comp.length - 1)
            comp.deleteCharAt(comp.length - 1)
            refresh()
            return DeletedUnit(ch, true)
        }
        val c = ic ?: return null
        val selected = c.getSelectedText(0)?.toString()
        if (!selected.isNullOrEmpty()) {
            c.commitText("", 1)
            return DeletedUnit(selected, false)
        }
        val before = c.getTextBeforeCursor(2, 0) ?: return null
        if (before.isEmpty()) return null
        val cp = Character.codePointBefore(before, before.length)
        val count = Character.charCount(cp)
        val removed = before.substring(before.length - count)
        if (!c.deleteSurroundingTextInCodePoints(1, 0)) return null
        return DeletedUnit(removed, false)
    }

    private fun restoreDeleted(unit: DeletedUnit) {
        if (unit.composing) {
            comp.append(unit.text)
            refresh()
        } else {
            ic?.commitText(unit.text, 1)
        }
    }

    /** 刪除鍵：點按刪一字；按住向左逐步刪除、向右恢復本次已刪內容，放手確認。 */
    private fun delKey(): TextView = cell("⌫", 18f, "#D0D0D0") {}.apply {
        var downX = 0f
        var lastX = 0f
        var lastTime = 0L
        var accum = 0f
        var moved = false
        val undo = ArrayList<DeletedUnit>()
        val threshold = dp(9).toFloat()
        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) {
                if (delView === v) stopDelRepeat()
            }
        })
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    kbRoot.suppress = true
                    stopDelRepeat()
                    undo.clear()
                    accum = 0f
                    downX = e.x
                    lastX = downX
                    lastTime = e.eventTime
                    moved = false
                    deleteGestureActive = true
                    delView = v
                    v.alpha = 0.6f
                    deleteUnit()?.let { undo.add(it) }
                    val repeat = object : Runnable {
                        override fun run() {
                            if (deleteGestureActive && delView === v && !moved) {
                                val deleted = deleteUnit()
                                if (deleted == null) {
                                    delRepeatRun = null
                                    return
                                }
                                undo.add(deleted)
                                handler.postDelayed(this, 85)
                            }
                        }
                    }
                    delRepeatRun = repeat
                    handler.postDelayed(repeat, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!deleteGestureActive) return@setOnTouchListener true
                    if (!moved && abs(e.x - downX) > touchSlop) {
                        moved = true
                        delRepeatRun?.let { handler.removeCallbacks(it) }
                        delRepeatRun = null
                    }
                    val dx = e.x - lastX
                    val dt = (e.eventTime - lastTime).coerceAtLeast(1L).toFloat()
                    lastX = e.x
                    lastTime = e.eventTime
                    val speed = (abs(dx) / dp(1).toFloat() / dt / 0.5f).coerceIn(0f, 3f)
                    // 左滑刪除放慢一半；右滑恢復維持原本速度。
                    val movementScale = if (dx < 0f) 0.5f else 1f
                    accum += dx * (1f + speed) * movementScale
                    while (accum <= -threshold) {
                        deleteUnit()?.let { undo.add(it) }
                        accum += threshold
                    }
                    while (accum >= threshold) {
                        if (undo.isNotEmpty()) restoreDeleted(undo.removeAt(undo.lastIndex))
                        accum -= threshold
                    }
                    if (undo.isEmpty() && accum > 0f) accum = 0f
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    stopDelRepeat()
                    kbRoot.suppress = false
                    undo.clear()
                }
            }
            true
        }
    }

    private fun add(row: LinearLayout, v: View, w: Float, h: Int = dimen(R.dimen.kb_compact_row_height)) {
        row.addView(v, LinearLayout.LayoutParams(0, h, w).apply {
            setMargins(dp(3), dp(3), dp(3), dp(3))
        })
    }

    private fun alphaLabel(ch: Char, row: Int): CharSequence {
        val top = when (row) {
            0 -> "1234567890".getOrNull("qwertyuiop".indexOf(ch.lowercaseChar()))?.toString().orEmpty()
            1 -> "-/:;()~'\"".getOrNull("asdfghjkl".indexOf(ch.lowercaseChar()))?.toString().orEmpty()
            2 -> "@_#&?!…".getOrNull("zxcvbnm".indexOf(ch.lowercaseChar()))?.toString().orEmpty()
            else -> ""
        }
        if (top.isEmpty()) return if (shift && mode == 1) ch.uppercaseChar().toString() else ch.toString()
        val s = android.text.SpannableString("$top\n${if (shift && mode == 1) ch.uppercaseChar() else ch}")
        s.setSpan(android.text.style.RelativeSizeSpan(0.55f), 0, top.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.setSpan(android.text.style.ForegroundColorSpan(color(R.color.kb_text_secondary)), 0, top.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return s
    }

    /** 英文鍵帽將小副標固定在右上角，主字母獨立置中，避免多行文字把字母擠到下緣。 */
    private fun alphaKey(ch: Char, row: Int): View {
        val secondary = when (row) {
            0 -> "1234567890".getOrNull("qwertyuiop".indexOf(ch.lowercaseChar()))?.toString().orEmpty()
            1 -> "-/:;()~'\"".getOrNull("asdfghjkl".indexOf(ch.lowercaseChar()))?.toString().orEmpty()
            2 -> "@_#&?!…".getOrNull("zxcvbnm".indexOf(ch.lowercaseChar()))?.toString().orEmpty()
            else -> ""
        }
        return FrameLayout(this).apply {
            val keyAnchor = this
            background = GradientDrawable().apply {
                setColor(color(R.color.kb_key_bg_dark))
                cornerRadius = dp(6).toFloat()
            }
            addView(TextView(this@ImeService).apply {
                text = (if (shift) ch.uppercaseChar() else ch).toString()
                textSize = 21f
                setTextColor(color(R.color.kb_text_on_accent))
                gravity = Gravity.CENTER
                translationY = -dp(2).toFloat()
            }, FrameLayout.LayoutParams(-1, -1))
            if (secondary.isNotEmpty()) addView(TextView(this@ImeService).apply {
                text = secondary
                textSize = 9f
                setTextColor(color(R.color.kb_text_secondary))
                gravity = Gravity.TOP or Gravity.END
                setPadding(0, dp(3), dp(6), 0)
            }, FrameLayout.LayoutParams(-1, -1))
            var touching = false
            var draggingCursor = false
            var downX = 0f
            var downY = 0f
            var lastX = 0f
            var lastY = 0f
            var accX = 0f
            var accY = 0f
            var choiceIndex = 0
            var altTriggered = false
            var popup: android.widget.PopupWindow? = null
            var primaryOption: TextView? = null
            var secondaryOption: TextView? = null
            fun paintChoice() {
                primaryOption?.apply {
                    setBackgroundColor(uiColor(if (choiceIndex == 0) "#07C160" else "#343638"))
                    setTextColor(color(if (choiceIndex == 0) R.color.kb_text_on_accent else R.color.kb_text_primary))
                }
                secondaryOption?.apply {
                    setBackgroundColor(uiColor(if (choiceIndex == 1) "#07C160" else "#343638"))
                    setTextColor(color(if (choiceIndex == 1) R.color.kb_text_on_accent else R.color.kb_text_primary))
                }
            }
            fun showChoices() {
                if (secondary.isEmpty() || !touching || popup != null) return
                val content = LinearLayout(this@ImeService).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(dp(3), dp(3), dp(3), dp(3))
                    background = GradientDrawable().apply {
                        setColor(color(R.color.kb_popup_bg))
                        cornerRadius = dp(8).toFloat()
                    }
                }
                val primary = if (mode == 1 && !shift) ch.uppercaseChar() else ch
                primaryOption = TextView(this@ImeService).apply {
                    text = primary.toString(); textSize = 20f; setTextColor(color(R.color.kb_text_primary)); gravity = Gravity.CENTER
                }
                secondaryOption = TextView(this@ImeService).apply {
                    text = secondary; textSize = 20f; setTextColor(color(R.color.kb_text_primary)); gravity = Gravity.CENTER
                }
                content.addView(primaryOption, LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
                content.addView(secondaryOption, LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
                paintChoice()
                val popupHeight = dimen(R.dimen.kb_compact_row_height)
                val choicesPopup = android.widget.PopupWindow(content, dp(112), popupHeight, false).apply {
                    setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
                    setTouchable(false)
                    elevation = dp(8).toFloat()
                }
                choicesPopup.showAsDropDown(keyAnchor, 0, -(keyAnchor.height + popupHeight))
                popup = choicesPopup
            }
            val showChoiceRun = Runnable { showChoices() }
            fun updateChoice(rawX: Float) {
                val pos = IntArray(2)
                getLocationOnScreen(pos)
                choiceIndex = if (rawX > pos[0] + width / 2f) 1 else 0
                paintChoice()
            }
            setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        touching = true
                        draggingCursor = false
                        altTriggered = false
                        kbRoot.suppress = true
                        downX = e.x; downY = e.y; lastX = e.x; lastY = e.y
                        choiceIndex = 0
                        handler.removeCallbacks(showChoiceRun)
                        handler.postDelayed(showChoiceRun, ViewConfiguration.getLongPressTimeout().toLong())
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (secondary.isNotEmpty() && !altTriggered && downY - e.y > dp(12)) {
                            handler.removeCallbacks(showChoiceRun)
                            popup?.dismiss(); popup = null
                            altTriggered = true
                            if (mode == 0) commitAll()
                            commit(secondary)
                            saveState()
                        } else if (altTriggered) {
                            // 數字／符號已輸出；繼續移動不啟動游標拖動。
                        } else if (popup != null) {
                            updateChoice(e.rawX)
                        } else if (!draggingCursor && (abs(e.x - downX) > ViewConfiguration.get(this@ImeService).scaledTouchSlop * 2 || abs(e.y - downY) > ViewConfiguration.get(this@ImeService).scaledTouchSlop * 2)) {
                            handler.removeCallbacks(showChoiceRun)
                            draggingCursor = true
                            cursorStart()
                            accX = e.x - downX; accY = e.y - downY
                            lastX = e.x; lastY = e.y
                            while (accX >= dp(18)) { moveCursor(1, 0); accX -= dp(18) }
                            while (accX <= -dp(18)) { moveCursor(-1, 0); accX += dp(18) }
                            while (accY >= dp(60)) { moveCursor(0, 1); accY -= dp(60) }
                            while (accY <= -dp(60)) { moveCursor(0, -1); accY += dp(60) }
                        } else if (draggingCursor) {
                            accX += e.x - lastX; accY += e.y - lastY
                            lastX = e.x; lastY = e.y
                            while (accX >= dp(18)) { moveCursor(1, 0); accX -= dp(18) }
                            while (accX <= -dp(18)) { moveCursor(-1, 0); accX += dp(18) }
                            while (accY >= dp(60)) { moveCursor(0, 1); accY -= dp(60) }
                            while (accY <= -dp(60)) { moveCursor(0, -1); accY += dp(60) }
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        handler.removeCallbacks(showChoiceRun)
                        if (secondary.isNotEmpty() && !altTriggered && downY - e.y > dp(12)) {
                            popup?.dismiss(); popup = null
                            if (mode == 0) commitAll()
                            commit(secondary)
                            saveState()
                        } else if (altTriggered) {
                            popup?.dismiss(); popup = null
                        } else if (popup != null) {
                            updateChoice(e.rawX)
                            popup?.dismiss(); popup = null
                            if (choiceIndex == 0 && mode == 1) {
                                val altCase = if (shift) ch else ch.uppercaseChar()
                                commit(altCase.toString())
                                if (shift && !capsLock) { shift = false; render() }
                            } else if (choiceIndex == 0) onChar(ch) else {
                                if (mode == 0) commitAll()
                                commit(secondary)
                            }
                            saveState()
                        } else if (draggingCursor) {
                            keyArea.alpha = 1f
                        } else {
                            onChar(ch)
                            saveState()
                        }
                        touching = false
                        altTriggered = false
                        kbRoot.suppress = false
                        primaryOption = null; secondaryOption = null
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        handler.removeCallbacks(showChoiceRun)
                        popup?.dismiss(); popup = null
                        touching = false; draggingCursor = false; kbRoot.suppress = false
                        keyArea.alpha = 1f
                        primaryOption = null; secondaryOption = null
                    }
                }
                true
            }
        }
    }

    /** 短按執行原功能；一般語音空格鍵長按啟動語音；副標數字鍵只在向上掃時輸出數字。 */
    private fun spaceKey(label: String, shortAction: () -> Unit = { onSpace() }, altDigit: Char? = null): View {
        val base = cell(label, 16f, "#4A4A4A", Color.WHITE, shortAction)
        val v: View = if (altDigit == null) base else FrameLayout(this).apply {
            // 外層接管觸控，以便同一空格鍵支援長按與上滑數字；短按動作在 ACTION_UP 執行。
            base.setOnClickListener(null)
            base.isClickable = false
            base.isLongClickable = false
            addView(base, FrameLayout.LayoutParams(-1, -1))
            addView(TextView(this@ImeService).apply {
                text = altDigit.toString()
                textSize = 10f
                setTextColor(color(R.color.kb_text_secondary))
                gravity = Gravity.TOP or Gravity.END
                setPadding(0, dp(4), dp(7), 0)
            }, FrameLayout.LayoutParams(-1, -1))
        }
        var touching = false
        var voiceHold = false
        var cursorDrag = false
        var altTriggered = false
        var downX = 0f; var downY = 0f; var lastX = 0f; var lastY = 0f
        var accX = 0f; var accY = 0f
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        val altSwipeDistance = maxOf(dp(16), touchSlop * 2)
        fun isUpSwipe(e: MotionEvent): Boolean {
            val dy = downY - e.y
            val dx = abs(e.x - downX)
            return dy > altSwipeDistance && dy > dx * 1.2f
        }
        val voiceRun = Runnable {
            if (touching && !cursorDrag) {
                voiceHold = true
                startVoice()
                handler.postDelayed({
                    if (touching && voiceHold && ::extraPanel.isInitialized && extraPanel.visibility == View.VISIBLE && voiceBtn != null && !recording && !voiceBusy) {
                        startRecording()
                    }
                }, 120)
            }
        }
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    touching = true; voiceHold = false; cursorDrag = false; altTriggered = false
                    kbRoot.suppress = true
                    downX = e.x; downY = e.y; lastX = e.x; lastY = e.y
                    accX = 0f; accY = 0f
                    handler.removeCallbacks(voiceRun)
                    handler.postDelayed(voiceRun, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    if (altDigit != null && !voiceHold && !altTriggered && isUpSwipe(e)) {
                        handler.removeCallbacks(voiceRun)
                        altTriggered = true
                        commit(altDigit.toString())
                        saveState()
                    } else if (!altTriggered && !voiceHold && !cursorDrag && (abs(e.x - downX) > ViewConfiguration.get(this).scaledTouchSlop * 2 || abs(e.y - downY) > ViewConfiguration.get(this).scaledTouchSlop * 2)) {
                        handler.removeCallbacks(voiceRun)
                        cursorDrag = true
                        cursorStart()
                        accX = e.x - downX; accY = e.y - downY
                        lastX = e.x; lastY = e.y
                        while (accX >= dp(18)) { moveCursor(1, 0); accX -= dp(18) }
                        while (accX <= -dp(18)) { moveCursor(-1, 0); accX += dp(18) }
                        while (accY >= dp(60)) { moveCursor(0, 1); accY -= dp(60) }
                        while (accY <= -dp(60)) { moveCursor(0, -1); accY += dp(60) }
                    } else if (cursorDrag) {
                        accX += e.x - lastX; accY += e.y - lastY
                        lastX = e.x; lastY = e.y
                        while (accX >= dp(18)) { moveCursor(1, 0); accX -= dp(18) }
                        while (accX <= -dp(18)) { moveCursor(-1, 0); accX += dp(18) }
                        while (accY >= dp(60)) { moveCursor(0, 1); accY -= dp(60) }
                        while (accY <= -dp(60)) { moveCursor(0, -1); accY += dp(60) }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(voiceRun)
                    if (altDigit != null && !voiceHold && !altTriggered && isUpSwipe(e)) {
                        altTriggered = true
                        commit(altDigit.toString())
                        saveState()
                    }
                    if (voiceHold) {
                        if (recording) stopVoice(false)
                    } else if (cursorDrag) keyArea.alpha = 1f else if (!altTriggered) shortAction()
                    touching = false; voiceHold = false; altTriggered = false; kbRoot.suppress = false
                }
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(voiceRun)
                    if (voiceHold) stopVoice(true)
                    touching = false; voiceHold = false; cursorDrag = false; altTriggered = false; kbRoot.suppress = false
                    keyArea.alpha = 1f
                }
            }
            true
        }
        return v
    }

    private fun render() {
        keyArea.removeAllViews()
        if (mode == 3) {
            keyArea.addView(numPage())
            return
        }
        if (mode == 2) {
            keyArea.addView(symbolPage())
            return
        }
        val strokeMode = mode == 0 && scheme == 3
        if (strokeMode) {
            keyArea.addView(strokePage())
            keyArea.addView(strokeBottomRow())
            return
        }
        val rows = if (mode == 2) listOf("1234567890", "@#\$%&*-+=/", "()[]{}<>「」")
        else listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        val zh = if (mode >= 2) lastLetterMode == 0 else mode == 0

        for ((i, r) in rows.withIndex()) {
            val line = LinearLayout(this)
            if (i == 1 && mode != 2) add(line, View(this), 0.5f, -1)
            if (i == 2) {
                if (mode == 1) add(line, cell(if (capsLock) "⇪" else "⇧", 18f, if (shift) "#FFFFFF" else "#D0D0D0") {
                    val now = SystemClock.uptimeMillis()
                    when {
                        capsLock -> { capsLock = false; shift = false }
                        shift && now - lastShiftTap < 400 -> capsLock = true
                        else -> shift = !shift
                    }
                    lastShiftTap = now
                    render()
                }, 1.5f, -1)
                else add(line, View(this), 1.5f, -1)
            }
            for (ch in r) {
                val cjKeys = mode == 0 && scheme != 0
                val key = when {
                    cjKeys -> cell(cjLabel(ch), 16f, "#FFFFFF") { onChar(ch) }
                    (mode == 1 || (mode == 0 && scheme == 0)) -> alphaKey(ch, i)
                    else -> {
                        val label = if (mode != 2) alphaLabel(ch, i) else ch.toString()
                        cell(label, 20f, "#FFFFFF") { onChar(ch) }
                    }
                }
                add(line, key, 1f, -1)
            }
            if (i == 1 && mode != 2) add(line, View(this), 0.5f, -1)
            if (i == 2) add(line, delKey(), 1.5f, -1)   // 刪除鍵固定在第三行最右邊
            // 固定每排高度，避免一般字母鍵盤隨輸入視窗可用高度而被垂直拉伸。
            keyArea.addView(line, LinearLayout.LayoutParams(-1, dimen(R.dimen.kb_compact_row_height)))
        }

        val b = LinearLayout(this).apply { tag = "ime_no_cursor_gesture" }
        if (mode == 1) {
            add(b, bottomModeKey("123") {
                lastLetterMode = mode; mode = 3; render()
            }, 1.15f, -1)
            add(b, cell("😀", 18f, "#D0D0D0") { openEmojiPanel(1) }, 0.8f, -1)
            // 仿微信英文鍵盤：逗號句號合併一鍵，短按逗號、長按句號。
            add(b, cell(", .", 15f, "#FFFFFF") { onPunc(",") }.apply {
                setOnLongClickListener { onPunc("."); true }
            }, 0.7f, -1)
            add(b, spaceKey("🎙", { commit(" ") }), 4.0f, -1)
            // 語言鍵顯示目前語言（英），短按返回之前的中文方案，長按開方案選擇。
            add(b, cell("英", 15f, "#D0D0D0") { mode = 0; shift = false; capsLock = false; render() }.apply { setOnLongClickListener { openSchemePanel(); true } }, 1f, -1)
            add(b, enterKey(), 1.35f, -1)
        } else if (mode == 2) {
            add(b, cell(if (lastLetterMode == 0) "中文" else "ABC", 15f, "#D0D0D0") { mode = lastLetterMode; render(); showCands() }, 1.15f, -1)
            val punctuationStrip = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
                val strip = LinearLayout(this@ImeService).apply {
                    for (symbol in (zhPunctuation + enPunctuation).distinct()) {
                        addView(cell(symbol, 17f, "#FFFFFF") { onPunc(symbol) },
                            LinearLayout.LayoutParams(dp(42), -1).apply {
                                setMargins(dp(2), dp(3), dp(2), dp(3))
                            })
                    }
                }
                addView(strip, FrameLayout.LayoutParams(-2, -1))
            }
            add(b, punctuationStrip, 5.2f, -1)
        } else {
            add(b, cell("符", 15f, "#D0D0D0") {
                commitAll()
                lastLetterMode = mode
                mode = 2
                shift = false; capsLock = false
                render()
            }, 1.2f, -1)
            add(b, cell(arrayOf("拼", "速", "倉", "筆")[scheme], 15f, "#D0D0D0") {
                commitAll(); mode = 1; shift = false; capsLock = false; render()
            }.apply { setOnLongClickListener { openSchemePanel(); true } }, 1.2f, -1)
        }
        val comma = if (zh) "，" else ","
        val period = if (zh) "。" else "."
        if (mode != 1) {
            add(b, cell(comma, 20f, "#FFFFFF") { onPunc(comma) }, 1f, -1)
            add(b, spaceKey("空格"), 3f, -1)
            add(b, cell(period, 20f, "#FFFFFF") { onPunc(period) }, 1f, -1)
            add(b, bottomModeKey("123") {
                commitAll()
                if (mode < 2) lastLetterMode = mode
                mode = 3
                shift = false; capsLock = false
                render()
            }, 1.2f, -1)
            add(b, enterKey(), 1.5f, -1)
        }
        keyArea.addView(b, LinearLayout.LayoutParams(-1, dimen(R.dimen.kb_compact_row_height)))
    }

    /** 最近使用的符號（符號頁「最近」分類）。 */
    private fun recentSymbols(): List<String> =
        prefs.getString("recentSymbols", "")?.split("\u0001")?.filter { it.isNotEmpty() } ?: emptyList()

    private fun recordRecentSymbol(symbol: String) {
        val list = ArrayList(recentSymbols())
        list.remove(symbol)
        list.add(0, symbol)
        while (list.size > 26) list.removeAt(list.size - 1)
        prefs.edit().putString("recentSymbols", list.joinToString("\u0001")).apply()
    }

    private fun symbolTap(symbol: String) {
        recordRecentSymbol(symbol)
        onPunc(symbol)
    }

    private fun returnFromPage() {
        mode = lastLetterMode
        render()
        showCands()
    }

    /** 數字／符號頁頂部橫向標點列，右邊 × 返回來源鍵盤（仿微信輸入法）。 */
    private fun topPunctuationStrip(symbols: List<String>): View {
        val row = LinearLayout(this).apply { tag = "ime_no_cursor_gesture" }
        val scroll = object : HorizontalScrollView(this@ImeService) {
            override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                        kbRoot.suppress = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        kbRoot.suppress = false
                        parent?.requestDisallowInterceptTouchEvent(false)
                    }
                }
                return super.dispatchTouchEvent(ev)
            }
        }.apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            val strip = LinearLayout(this@ImeService)
            for (symbol in symbols.distinct()) {
                strip.addView(TextView(this@ImeService).apply {
                    text = symbol
                    textSize = 18f
                    gravity = Gravity.CENTER
                    setTextColor(color(R.color.kb_text_primary))
                    setOnClickListener { symbolTap(symbol); saveState() }
                }, LinearLayout.LayoutParams(dp(44), -1))
            }
            addView(strip, FrameLayout.LayoutParams(-2, -1))
        }
        row.addView(scroll, LinearLayout.LayoutParams(0, -1, 1f))
        row.addView(TextView(this).apply {
            text = "×"
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(color(R.color.kb_text_secondary))
            setOnClickListener { returnFromPage(); saveState() }
        }, LinearLayout.LayoutParams(dp(44), -1))
        return row
    }

    /** 九宮格數字鍵盤（仿微信輸入法）：頂部標點列，左欄 ' / $ - 加綠色返回，
     *  中間 1-9 + 符號/0/.，右欄刪除／空格／表情／換行。 */
    private fun numPage(): View {
        val h = dimen(R.dimen.kb_stroke_key_height) * 4
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, h)
        }
        root.addView(
            topPunctuationStrip(listOf(",", "?", "!", "…", "~", "@", "(", ")", "-", "$") + numericPunctuation()),
            LinearLayout.LayoutParams(-1, dp(38))
        )
        val wrap = LinearLayout(this)

        fun key(parent: LinearLayout, label: String, bg: String, w: Float,
                fg: Int = Color.BLACK, size: Float = 20f, click: () -> Unit) {
            val vertical = parent.orientation == LinearLayout.VERTICAL
            parent.addView(
                cell(label, size, bg, fg, click),
                LinearLayout.LayoutParams(if (vertical) -1 else 0, if (vertical) 0 else -1, w).apply {
                    setMargins(dp(3), dp(3), dp(3), dp(3))
                }
            )
        }

        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (symbol in listOf("'", "/", "$", "-")) {
            key(left, symbol, "#D0D0D0", 1f, size = 18f) { symbolTap(symbol) }
        }
        key(left, "←", "#07C160", 1f, Color.WHITE, 20f) { returnFromPage() }

        val mid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (r in listOf("123", "456", "789")) {
            val row = LinearLayout(this)
            for (d in r) key(row, d.toString(), "#FFFFFF", 1f, size = 26f) { commit(d.toString()) }
            mid.addView(row, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        val last = LinearLayout(this)
        key(last, "符號", "#FFFFFF", 1f, size = 15f) { mode = 2; render() }
        key(last, "0", "#FFFFFF", 1f, size = 26f) { commit("0") }
        key(last, ".", "#FFFFFF", 1f, size = 18f) { commit(".") }
        mid.addView(last, LinearLayout.LayoutParams(-1, 0, 1f))

        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        right.addView(delKey(), LinearLayout.LayoutParams(-1, 0, 1f).apply {
            setMargins(dp(3), dp(3), dp(3), dp(3))
        })
        key(right, "空格", "#D0D0D0", 1f, size = 15f) { commit(" ") }
        key(right, "😀", "#D0D0D0", 1f, size = 18f) { openEmojiPanel(1) }
        key(right, "換行", "#D0D0D0", 1f, size = 15f) { onEnter() }

        wrap.addView(left, LinearLayout.LayoutParams(0, -1, 0.75f))
        wrap.addView(mid, LinearLayout.LayoutParams(0, -1, 3.55f))
        wrap.addView(right, LinearLayout.LayoutParams(0, -1, 1.15f))
        root.addView(wrap, LinearLayout.LayoutParams(-1, 0, 1f))
        return root
    }

    /** 符號頁（仿微信輸入法）：頂部標點列、三行符號、底部分類列。 */
    private fun symbolPage(): View {
        val categories = linkedMapOf(
            "常用" to listOf("[", "]", "{", "}", "÷", "%", "^", "*", "+", "=",
                "\\", "|", ";", "¢", "฿", "€", "£", "$", "¥", ".",
                "<", ">", "♀", "♂", "→", "~"),
            "最近" to recentSymbols(),
            "中" to (zhPunctuation + listOf("《", "》", "〈", "〉", "『", "』", "【", "】", "—", "·", "﹏")),
            "英" to (enPunctuation + listOf("`", "^", "|", "<", ">", "{", "}", "%", "$", "€", "£", "¥")),
            "括號" to listOf("(", ")", "[", "]", "{", "}", "<", ">", "「", "」",
                "『", "』", "【", "】", "《", "》", "〈", "〉", "〖", "〗",
                "〔", "〕", "﹙", "﹚", "﹛", "﹜"),
            "貨幣" to listOf("$", "¥", "€", "£", "¢", "฿", "₩", "₹", "₽", "₺",
                "₴", "₦", "₱", "₫", "₪", "₡", "₢", "₣", "₤", "₧",
                "₨", "₭", "₮", "₯", "₰", "₲"),
            "數學" to listOf("+", "-", "×", "÷", "=", "≠", "≈", "<", ">", "≤",
                "≥", "±", "%", "‰", "√", "∞", "π", "∑", "∏", "∫",
                "∂", "∆", "∇", "∈", "∪", "∩"),
            "希臘" to "αβγδεζηθικλμνξοπρστυφχψωΓΔΘΛΞΠΣΦΨΩ".map { it.toString() }
        )
        if (symbolCategory !in categories) symbolCategory = "常用"
        val symbols = categories[symbolCategory] ?: emptyList()

        val h = dimen(R.dimen.kb_stroke_key_height) * 4
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, h)
        }
        root.addView(
            topPunctuationStrip(listOf("~", "@", "/", ":", "(", ")", "-", "$", "\"", "#")),
            LinearLayout.LayoutParams(-1, dp(38))
        )

        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (symbols.isEmpty()) {
            body.addView(TextView(this).apply {
                text = "還沒有最近使用的符號"
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(color(R.color.kb_text_secondary))
            }, LinearLayout.LayoutParams(-1, 0, 1f))
        } else {
            val rows = listOf(symbols.subList(0, minOf(10, symbols.size)),
                if (symbols.size > 10) symbols.subList(10, minOf(20, symbols.size)) else emptyList())
            for (rowSymbols in rows) {
                val row = LinearLayout(this)
                for (symbol in rowSymbols) {
                    add(row, cell(symbol, 20f, "#FFFFFF") { symbolTap(symbol) }, 1f, -1)
                }
                repeat(10 - rowSymbols.size) { add(row, View(this), 1f, -1) }
                body.addView(row, LinearLayout.LayoutParams(-1, 0, 1f))
            }
            val lastRow = LinearLayout(this)
            add(lastRow, cell("123", 15f, "#D0D0D0") { mode = 3; render() }, 1.5f, -1)
            val tail = if (symbols.size > 20) symbols.subList(20, minOf(26, symbols.size)) else emptyList()
            for (symbol in tail) {
                add(lastRow, cell(symbol, 20f, "#FFFFFF") { symbolTap(symbol) }, 1f, -1)
            }
            repeat(6 - tail.size) { add(lastRow, View(this), 1f, -1) }
            add(lastRow, delKey(), 1.5f, -1)
            body.addView(lastRow, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))

        val categoryRow = LinearLayout(this).apply { tag = "ime_no_cursor_gesture" }
        categoryRow.addView(cell("←", 18f, "#07C160", Color.WHITE) { returnFromPage() },
            LinearLayout.LayoutParams(dp(54), -1).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
        val categoryScroll = object : HorizontalScrollView(this@ImeService) {
            override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                        kbRoot.suppress = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        kbRoot.suppress = false
                        parent?.requestDisallowInterceptTouchEvent(false)
                    }
                }
                return super.dispatchTouchEvent(ev)
            }
        }.apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            val strip = LinearLayout(this@ImeService)
            for (label in categories.keys) {
                val selected = label == symbolCategory
                strip.addView(TextView(this@ImeService).apply {
                    text = label
                    textSize = 15f
                    gravity = Gravity.CENTER
                    if (selected) {
                        setTextColor(color(R.color.kb_text_on_accent))
                        background = roundBg("#07C160")
                    } else {
                        setTextColor(color(R.color.kb_text_secondary))
                    }
                    setOnClickListener { symbolCategory = label; render(); saveState() }
                }, LinearLayout.LayoutParams(dp(52), -1).apply { setMargins(dp(2), dp(4), dp(2), dp(4)) })
            }
            addView(strip, FrameLayout.LayoutParams(-2, -1))
        }
        categoryRow.addView(categoryScroll, LinearLayout.LayoutParams(0, -1, 1f))
        root.addView(categoryRow, LinearLayout.LayoutParams(-1, dp(42)))
        return root
    }

    private fun showCands() {
        candBar.removeAllViews()
        // 關聯詞模式：前面加一個小標記，讓使用者知道這些是接續用詞
        if (relatedCands.isNotEmpty() && comp.isEmpty() && relatedTail.isNotEmpty()) {
            candBar.addView(TextView(this).apply {
                text = "➜"
                textSize = 14f
                setTextColor(color(R.color.kb_hint))
                gravity = Gravity.CENTER
                setPadding(dp(8), 0, dp(2), 0)
            }, LinearLayout.LayoutParams(-2, dimen(R.dimen.kb_candidate_height)))
        }
        for ((i, c) in cands.withIndex()) {
            // 關聯詞模式：候選顯示也去重（與提交去重一致）
            // 例如 上一輪「我」→ 候選全詞「我们」→ 顯示「们」
            //      上一輪「你好」→ 候選「好像」→ 顯示「像」
            // 內部 pick() 仍用全詞做下一輪尾字與頻率統計
            val display = if (comp.isEmpty() && relatedTail.isNotEmpty() && relatedCands.isNotEmpty()
                && c.first.isNotEmpty() && c.first[0] == relatedTail.last()
            ) c.first.substring(1) else c.first
            // 全詞與單字相同（已被過濾）或去重後為空的不顯示
            if (display.isEmpty()) continue
            candBar.addView(TextView(this).apply {
                text = display
                textSize = 20f
                setTextColor(if (i == 0) color(R.color.kb_accent) else color(R.color.kb_text_primary))
                gravity = Gravity.CENTER
                setPadding(dp(14), 0, dp(14), 0)
                setOnClickListener { pick(c) }
            }, LinearLayout.LayoutParams(-2, dimen(R.dimen.kb_candidate_height)))
        }
        updateTop()
    }

    // ---------- 輸入邏輯 ----------
    private fun onChar(c: Char) {
        when (mode) {
            0 -> {
                // 開始輸入新字詞：清掉上一輪的關聯詞，換成新的候選結果
                if (comp.isEmpty()) {
                    relatedCands = emptyList()
                    relatedTail = ""
                }
                // 速成滿 2 碼、倉頡滿 5 碼：先送出第一候選，再開始下一個字
                if (scheme != 0 && comp.length >= CjEngine.maxLen(scheme)) commitAll()
                comp.append(c)
                refresh()
            }
            1 -> {
                commit((if (shift) c.uppercaseChar() else c).toString())
                if (shift && !capsLock) { shift = false; render() }
            }
            else -> commit(c.toString())
        }
    }

    private fun cjActive() = mode == 0 && scheme != 0

    /** 編輯框裡顯示的組字內容：拼音顯示字母，速成／倉頡顯示字根。 */
    private fun compDisplay(): String = if (cjActive()) CjEngine.display(scheme, comp) else comp.toString()

    private fun refresh() {
        ic?.setComposingText(compDisplay(), 1)
        var missing = false
        // 開始新的組字就離開關聯詞模式；組字清空時改顯示關聯詞
        if (comp.isNotEmpty()) relatedTail = ""
        cands = if (comp.isEmpty()) {
            relatedCands
        } else if (cjActive()) {
            val r = CjEngine.lookup(this, scheme, comp.toString())
            missing = r.isEmpty() && comp.isNotEmpty() && !CjEngine.isReady(scheme)
            r
        } else Dict.lookup(this, comp.toString())
        cands = sortByUserFrequency(cands)
        showCands()
        if (missing && !cjWarned) {
            cjWarned = true
            notify("尚無此輸入法的碼表（請安裝由 GitHub Actions 編譯的版本）")
        }
    }

    /** 設定裡勾選的中文輸入法（0 拼音、1 速成、2 倉頡、3 筆劃）；一個都沒勾就用拼音。 */
    private fun enabledSchemes(): List<Int> {
        val bits = prefs.getInt("schemes2", prefs.getInt("schemes", 7) or 8)
        val l = (0..3).filter { bits and (1 shl it) != 0 }
        return if (l.isEmpty()) listOf(0) else l
    }

    /** 「中」鍵：依序切換已勾選的中文輸入法，最後一個之後切到英文，再按回到第一個。 */
    private fun cycleLang() {
        commitAll()
        val en = enabledSchemes()
        if (mode == 0) {
            val idx = en.indexOf(scheme)
            if (idx in 0 until en.size - 1) scheme = en[idx + 1] else mode = 1
        } else {
            mode = 0
        }
        shift = false; capsLock = false
        render()
    }

    /** 長按中／英鍵：選擇中文輸入法（仿微信鍵盤將切換語言與選擇輸入法分開）。 */
    private fun openSchemePanel() {
        val names = arrayOf("拼音", "速成", "倉頡", "筆畫")
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        root.addView(TextView(this).apply {
            text = "選擇輸入法"
            textSize = 17f
            setTextColor(color(R.color.kb_text_primary))
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(-1, dp(44)))
        for (idx in enabledSchemes()) {
            val selected = mode == 0 && scheme == idx
            root.addView(cell(if (selected) "✓ ${names[idx]}" else names[idx], 17f, if (selected) "#07C160" else "#FFFFFF") {
                mode = 0
                scheme = idx
                shift = false; capsLock = false
                closePanel()
                render()
            }, LinearLayout.LayoutParams(-1, dp(52)).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
        }
        root.addView(cell("English", 17f, if (mode == 1) "#07C160" else "#FFFFFF") {
            mode = 1
            shift = false; capsLock = false
            closePanel()
            render()
        }, LinearLayout.LayoutParams(-1, dp(52)).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
        root.addView(cell("取消", 15f, "#D0D0D0") { closePanel() },
            LinearLayout.LayoutParams(-1, dp(48)).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
        openPanel(root)
    }

    /** 筆畫鍵盤左側標點可上下拖動並慣性滑動；主要按鍵另標 1–9，空格鍵標 0。 */
    private fun strokePage(): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun sideKey(col: LinearLayout, label: String, action: () -> Unit) {
            col.addView(cell(label, 17f, "#343638", Color.WHITE, action),
                LinearLayout.LayoutParams(-1, 0, 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
        }
        val punctuation = strokePunctuation()
        val punctuationList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (symbol in punctuation) {
            punctuationList.addView(cell(symbol, 19f, "#343638", Color.WHITE) { onPunc(symbol) },
                LinearLayout.LayoutParams(-1, dimen(R.dimen.kb_punctuation_height)).apply { setMargins(dp(3), dp(2), dp(3), dp(2)) })
        }
        punctuationList.addView(cell("自訂", 14f, "#343638", Color.WHITE) { chooseStrokePunctuation() },
            LinearLayout.LayoutParams(-1, dimen(R.dimen.kb_punctuation_height)).apply { setMargins(dp(3), dp(2), dp(3), dp(2)) })
        val left = object : ScrollView(this@ImeService) {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    // 讓清單完整接收拖曳，避免 KeyboardRoot 將其判定為游標拖動。
                    kbRoot.suppress = true
                }
                val handled = super.dispatchTouchEvent(event)
                if (event.actionMasked == MotionEvent.ACTION_UP ||
                    event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    kbRoot.suppress = false
                }
                return handled
            }
        }.apply {
            tag = "ime_no_cursor_gesture"
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(punctuationList, FrameLayout.LayoutParams(-1, -2))
        }

        val center = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun strokeRow(labels: List<Triple<String, Char, () -> Unit>>) {
            val row = LinearLayout(this@ImeService)
            for ((label, digit, action) in labels) {
                row.addView(strokeDigitKey(label, digit, action),
                    LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
            }
            center.addView(row, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        strokeRow(listOf(Triple("一", '1', { onChar('h') }), Triple("丨", '2', { onChar('s') }), Triple("丿", '3', { onChar('p') })))
        strokeRow(listOf(Triple("丶", '4', { onChar('n') }), Triple("乙", '5', { onChar('z') }), Triple("＊", '6', { onChar('*') })))
        strokeRow(listOf(Triple("@#", '7', { commitAll(); lastLetterMode = 0; mode = 2; render() }), Triple("，", '8', { onPunc("，") }), Triple("ABC", '9', { commitAll(); lastLetterMode = 1; mode = 1; shift = false; capsLock = false; render() })))

        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        right.addView(delKey(), LinearLayout.LayoutParams(-1, 0, 1f).apply {
            setMargins(dp(3), dp(3), dp(3), dp(3))
        })
        sideKey(right, "重輸") { clearComp() }
        sideKey(right, "😀") { openEmojiPanel(1) }
        wrap.addView(left, LinearLayout.LayoutParams(0, dimen(R.dimen.kb_stroke_panel_height), 0.75f))
        wrap.addView(center, LinearLayout.LayoutParams(0, dimen(R.dimen.kb_stroke_panel_height), 3.5f))
        wrap.addView(right, LinearLayout.LayoutParams(0, dimen(R.dimen.kb_stroke_panel_height), 0.85f))
        return wrap
    }

    private fun strokePunctuation(): List<String> {
        val stored = try {
            prefs.getString(strokePunctuationKey, null)
        } catch (_: ClassCastException) {
            null
        }
        if (!stored.isNullOrBlank()) {
            val result = runCatching {
                val json = JSONArray(stored)
                (0 until json.length()).mapNotNull { index ->
                    json.optString(index, null)
                }.filter { it in strokePunctuationOptions }.distinct().take(9)
            }.getOrDefault(emptyList())
            if (result.size == 9) return PunctuationFreq.rank(this, result)
        }

        // v2.9.4 used StringSet; migrate valid legacy data while retaining its canonical order.
        val legacy = try {
            prefs.getStringSet(strokePunctuationKey, null)
        } catch (_: ClassCastException) {
            null
        }
        if (legacy != null) {
            val migrated = strokePunctuationOptions.filter { it in legacy }.take(9)
            if (migrated.size == 9) {
                saveStrokePunctuation(migrated)
                return PunctuationFreq.rank(this, migrated)
            }
        }
        return PunctuationFreq.rank(this, strokePunctuationDefaults)
    }

    private fun numericPunctuation(): List<String> = if (lastLetterMode == 1) {
        PunctuationFreq.rank(this, enPunctuation)
    } else {
        PunctuationFreq.rank(this, (strokePunctuation() + zhPunctuation).distinct())
    }

    private fun saveStrokePunctuation(order: List<String>) {
        val json = JSONArray()
        order.take(9).forEach { json.put(it) }
        prefs.edit().putString(strokePunctuationKey, json.toString()).apply()
    }

    private fun chooseStrokePunctuation() {
        val selected = strokePunctuation().toMutableList()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(4), dp(6), dp(4))
            setBackgroundColor(color(R.color.kb_bg))
        }
        val title = TextView(this).apply {
            textSize = 15f
            setTextColor(color(R.color.kb_text_primary))
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(8), 0)
        }
        fun updateTitle() { title.text = "選擇9個常用標點（${selected.size}/9）　拖曳☷排序" }
        updateTitle()
        root.addView(title, LinearLayout.LayoutParams(-1, dp(42)))

        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var rebuildList: () -> Unit = {}
        fun makeRow(symbol: String, draggable: Boolean): View {
            val row = FrameLayout(this).apply { tag = symbol }
            val item = android.widget.CheckBox(this).apply {
                text = symbol
                textSize = 18f
                setTextColor(color(R.color.kb_text_primary))
                buttonTintList = android.content.res.ColorStateList.valueOf(color(R.color.kb_accent))
                isChecked = symbol in selected
                setPadding(dp(10), 0, dp(8), 0)
                setOnCheckedChangeListener { _, checked ->
                    if (checked && symbol !in selected && selected.size >= 9) {
                        isChecked = false
                        Toast.makeText(this@ImeService, "最多選擇9個標點", Toast.LENGTH_SHORT).show()
                    } else if (checked && symbol !in selected) {
                        selected.add(symbol)
                        updateTitle()
                        rebuildList()
                    } else if (!checked && symbol in selected) {
                        selected.remove(symbol)
                        updateTitle()
                        rebuildList()
                    }
                }
            }
            row.addView(item, FrameLayout.LayoutParams(-1, -1).apply {
                setMargins(0, 0, dp(44), 0)
            })
            if (draggable) {
                row.addView(TextView(this).apply {
                    text = "☷"
                    textSize = 22f
                    setTextColor(color(R.color.kb_text_secondary))
                    gravity = Gravity.CENTER
                    setOnTouchListener { _, event ->
                        val parentScroll = list.parent as? ScrollView
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN -> {
                                kbRoot.suppress = true
                                parentScroll?.requestDisallowInterceptTouchEvent(true)
                                true
                            }
                            MotionEvent.ACTION_MOVE -> {
                                val current = list.indexOfChild(row)
                                val selectedCount = selected.size
                                if (current >= 0 && selectedCount > 1) {
                                    val pointerY = row.top + event.y
                                    val nearest = (0 until selectedCount).minByOrNull { index ->
                                        val child = list.getChildAt(index)
                                        abs(child.top + child.height / 2f - pointerY)
                                    } ?: current
                                    val target = nearest.coerceIn(0, selectedCount - 1)
                                    if (target != current) {
                                        list.removeViewAt(current)
                                        list.addView(row, target)
                                        val reordered = (0 until selectedCount).map {
                                            list.getChildAt(it).tag as String
                                        }
                                        selected.clear()
                                        selected.addAll(reordered)
                                        updateTitle()
                                    }
                                }
                                true
                            }
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                parentScroll?.requestDisallowInterceptTouchEvent(false)
                                kbRoot.suppress = false
                                true
                            }
                            else -> true
                        }
                    }
                }, FrameLayout.LayoutParams(dp(44), -1, Gravity.END))
            }
            return row
        }
        rebuildList = {
            list.removeAllViews()
            val order = selected + strokePunctuationOptions.filter { it !in selected }
            for (symbol in order) {
                list.addView(makeRow(symbol, symbol in selected), LinearLayout.LayoutParams(-1, dp(40)))
            }
        }
        rebuildList()
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(list, FrameLayout.LayoutParams(-1, -2))
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val footer = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        footer.addView(cell("取消", 14f, "#343638", Color.WHITE) { closePanel() },
            LinearLayout.LayoutParams(0, dp(42), 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
        footer.addView(cell("完成", 14f, "#07C160", Color.WHITE) {
            if (selected.size != 9) {
                Toast.makeText(this, "請剛好選擇9個標點", Toast.LENGTH_SHORT).show()
            } else {
                saveStrokePunctuation(selected)
                closePanel()
                render()
            }
        }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
        root.addView(footer, LinearLayout.LayoutParams(-1, dp(48)))
        openPanel(root)
    }

    private fun strokeBottomRow(): View {
        val row = LinearLayout(this).apply { tag = "ime_no_cursor_gesture" }
        add(row, cell("符號", 14f, "#343638") { commitAll(); lastLetterMode = 0; mode = 2; render() }, 1.15f)
        add(row, bottomModeKey("123") { commitAll(); lastLetterMode = 0; mode = 3; render() }, 1f)
        add(row, spaceKey("🎙", { onSpace() }, altDigit = '0'), 3.4f)
        add(row, cell("筆", 16f, "#343638") { commitAll(); mode = 1; shift = false; capsLock = false; render() }.apply { setOnLongClickListener { openSchemePanel(); true } }, 1f)
        add(row, enterKey(), 1.2f)
        return row
    }

    /** 筆畫鍵：短按保留原功能；左右拖動移動游標；長按或向上掃輸出副標數字。 */
    private fun strokeDigitKey(label: String, digit: Char, shortAction: () -> Unit): View {
        val key = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                setColor(color(R.color.kb_key_bg_dark))
                cornerRadius = dp(6).toFloat()
            }
            addView(TextView(this@ImeService).apply {
                text = label
                textSize = if (label.length > 2) 18f else 25f
                setTextColor(color(R.color.kb_text_on_accent))
                gravity = Gravity.CENTER
            }, FrameLayout.LayoutParams(-1, -1))
            addView(TextView(this@ImeService).apply {
                text = digit.toString()
                textSize = 10f
                setTextColor(color(R.color.kb_text_secondary))
                gravity = Gravity.TOP or Gravity.END
                setPadding(0, dp(4), dp(7), 0)
            }, FrameLayout.LayoutParams(-1, -1))
        }
        var touching = false
        var triggered = false
        var moved = false
        var cursorDrag = false
        var downX = 0f
        var downY = 0f
        var lastX = 0f
        var accX = 0f
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop * 2
        val longRun = Runnable {
            if (touching) {
                triggered = true
                commit(digit.toString())
                saveState()
            }
        }
        key.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    touching = true
                    triggered = false
                    moved = false
                    cursorDrag = false
                    downX = e.x
                    downY = e.y
                    lastX = e.x
                    accX = 0f
                    kbRoot.suppress = true
                    handler.removeCallbacks(longRun)
                    handler.postDelayed(longRun, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.x - downX
                    val dy = e.y - downY
                    val horizontalDrag = abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.2f
                    val upSwipe = downY - e.y > touchSlop && downY - e.y > abs(dx) * 1.2f
                    if (!triggered && !cursorDrag && horizontalDrag) {
                        handler.removeCallbacks(longRun)
                        moved = true
                        cursorDrag = true
                        cursorStart()
                        accX = dx
                        lastX = e.x
                        while (accX >= dp(18)) { moveCursor(1, 0); accX -= dp(18) }
                        while (accX <= -dp(18)) { moveCursor(-1, 0); accX += dp(18) }
                    } else if (!triggered && !cursorDrag && upSwipe) {
                        handler.removeCallbacks(longRun)
                        triggered = true
                        commit(digit.toString())
                        saveState()
                    } else if (cursorDrag) {
                        accX += e.x - lastX
                        lastX = e.x
                        while (accX >= dp(18)) { moveCursor(1, 0); accX -= dp(18) }
                        while (accX <= -dp(18)) { moveCursor(-1, 0); accX += dp(18) }
                    } else if (abs(dy) > touchSlop || abs(dx) > key.width / 2f) {
                        moved = true
                        handler.removeCallbacks(longRun)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(longRun)
                    if (cursorDrag) {
                        keyArea.alpha = 1f
                    } else if (!triggered && !moved) {
                        shortAction()
                    }
                    touching = false
                    cursorDrag = false
                    kbRoot.suppress = false
                }
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longRun)
                    touching = false
                    cursorDrag = false
                    kbRoot.suppress = false
                    keyArea.alpha = 1f
                }
            }
            true
        }
        return key
    }

    private fun clearComp() {
        comp.setLength(0)
        cands = emptyList()
        relatedCands = emptyList()
        relatedTail = ""
        ic?.setComposingText("", 1)
        showCands()
    }

    /** 倉頡／速成的按鍵：上面字根、下面小字母。 */
    private fun cjLabel(ch: Char): CharSequence {
        val s = android.text.SpannableString("${CjEngine.radical(ch)}\n${ch.uppercaseChar()}")
        val center = android.text.Layout.Alignment.ALIGN_CENTER
        s.setSpan(android.text.style.AlignmentSpan.Standard(center), 0, 2, android.text.Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        s.setSpan(android.text.style.AlignmentSpan.Standard(center), 2, 3, android.text.Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        s.setSpan(android.text.style.RelativeSizeSpan(0.55f), 2, 3, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.setSpan(android.text.style.ForegroundColorSpan(color(R.color.kb_text_secondary)), 2, 3, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return s
    }

    private fun pick(c: Pair<String, Int>) {
        val inputCode = comp.toString()
        if (inputCode.isNotEmpty()) UserFreq.record(this, "$scheme:$inputCode", c.first)
        recordWord(c.first)
        val composing = comp.isNotEmpty()
        if (composing) {
            // 選的是輸入中的候選字：以這個詞作為接下來關聯詞的起點
            relatedTail = c.first
            ic?.commitText(conv(c.first), 1)
            comp.delete(0, minOf(c.second, comp.length))
            if (comp.isEmpty() && strokeRelatedActive()) {
                // 筆畫碼整串送完了 → 顯示以尾字接續的關聯詞
                relatedTail = c.first
                relatedCands = relatedWordsFor(c.first)
                refresh()
            } else {
                relatedCands = emptyList()
                relatedTail = ""
                refresh()
            }
            return
        }
        // 不在組字狀態：點的是關聯詞。關聯詞一定以錨字（上一輪詞的尾字）開頭，
        // 若直接提交全詞會變成「我」+「我們」=「我我們」重疊。因此只提交去重後的後綴。
        val w = c.first
        val dedup = if (relatedTail.isNotEmpty() && w.isNotEmpty() && w[0] == relatedTail.last()) {
            // 例如 上一輪「我」→ 顯示「我們」，實際只提交「们」避免重疊
            // 上一輪「你好」→ 顯示「好像」，只提交「像」
            w.substring(1)
        } else w
        if (dedup.isNotEmpty()) ic?.commitText(conv(dedup), 1)
        // 下一輪仍以完整詞的尾字為錨字，例如「我們」的尾字「们」繼續找關聯詞
        if (strokeRelatedActive()) {
            relatedTail = w
            relatedCands = relatedWordsFor(w)
            cands = relatedCands
        } else {
            relatedTail = ""
            relatedCands = emptyList()
            cands = emptyList()
        }
        showCands()
    }

    private fun commit(s: String) {
        if (s in punctuationSymbols) PunctuationFreq.record(this, s)
        ic?.commitText(conv(s), 1)
    }

    /** 把正在輸入的拼音全部送出（有候選字就選第一個，沒有就送原字母）。 */
    private fun commitAll() {
        var guard = 0
        while (comp.isNotEmpty() && guard++ < 32) {
            if (cands.isNotEmpty() && cands[0].second > 0) pick(cands[0])
            else {
                val completed = compDisplay()
                UserFreq.record(this, "$scheme:${comp}", completed)
                recordWord(completed)
                ic?.commitText(completed, 1)
                comp.clear()
                if (strokeRelatedActive()) {
                    // 筆畫字完成後顯示可接續的關聯詞
                    relatedTail = completed
                    relatedCands = relatedWordsFor(completed)
                    cands = relatedCands
                } else {
                    relatedTail = ""
                    relatedCands = emptyList()
                    cands = emptyList()
                }
                showCands()
            }
        }
    }

    private fun onSpace() {
        if (mode == 0 && comp.isNotEmpty()) {
            if (cands.isNotEmpty()) pick(cands[0]) else commitAll()
        } else {
            // 空白鍵：結束這一輪關聯詞，恢復一般工具列
            if (relatedCands.isNotEmpty()) {
                relatedCands = emptyList()
                relatedTail = ""
                cands = emptyList()
                showCands()
            }
            commit(" ")
        }
    }

    private fun onPunc(s: String) { commitAll(); commit(s); clearRelated() }

    /** 標點或換行代表句子結束，關聯詞不再接續。 */
    private fun clearRelated() {
        if (relatedCands.isEmpty() && relatedTail.isEmpty()) return
        relatedCands = emptyList()
        relatedTail = ""
        if (comp.isEmpty()) cands = emptyList()
        showCands()
    }

    private fun onBackspace() {
        if (comp.isNotEmpty()) {
            comp.deleteCharAt(comp.length - 1)
            refresh()
        } else if (relatedCands.isNotEmpty()) {
            // 組字已清空時按刪除：先收起關聯詞，再刪掉一個字元
            clearRelated()
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        } else sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
    }

    /** 動作鍵（仿微信輸入法）：跟隨 App 的 IME action 顯示搜索／發送等綠色鍵，
     *  沒有動作時顯示灰色「換行」。 */
    private fun enterKey(): TextView {
        val ei = currentInputEditorInfo
        val action = (ei?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        val hasAction = ei != null &&
            (ei.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0 &&
            action != EditorInfo.IME_ACTION_NONE &&
            action != EditorInfo.IME_ACTION_UNSPECIFIED
        val label = when {
            !hasAction -> "換行"
            !ei?.actionLabel.isNullOrEmpty() -> ei!!.actionLabel.toString()
            action == EditorInfo.IME_ACTION_SEARCH -> "搜索"
            action == EditorInfo.IME_ACTION_SEND -> "發送"
            action == EditorInfo.IME_ACTION_GO -> "前往"
            action == EditorInfo.IME_ACTION_DONE -> "完成"
            action == EditorInfo.IME_ACTION_NEXT -> "下一步"
            action == EditorInfo.IME_ACTION_PREVIOUS -> "上一步"
            else -> "換行"
        }
        return if (hasAction) cell(label, 15f, "#07C160", Color.WHITE) { onEnter() }
        else cell(label, 15f, "#D0D0D0") { onEnter() }
    }

    /** 收起鍵盤：用系統正式方法 requestHideSelf；
     *  若 250ms 後鍵盤仍顯示，再用 InputMethodManager 強制隱藏做後備。
     *  （合成 KEYCODE_BACK 只會送去 app，唔會收起輸入法，唔好用。） */
    private fun hideKeyboard() {
        commitAll()
        requestHideSelf(0)
        handler.postDelayed({
            if (isInputViewShown) {
                val token = window.window?.decorView?.windowToken
                val imm = getSystemService(INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
                if (token != null) imm?.hideSoftInputFromWindow(token, 0)
            }
        }, 250)
    }

    private fun onEnter() {
        if (comp.isNotEmpty()) {
            val completed = compDisplay()
            UserFreq.record(this, "$scheme:${comp}", completed)
            recordWord(completed)
            ic?.commitText(completed, 1)
            comp.clear()
            if (strokeRelatedActive()) {
                relatedTail = completed
                relatedCands = relatedWordsFor(completed)
                cands = relatedCands
            } else {
                relatedTail = ""
                relatedCands = emptyList()
                cands = emptyList()
            }
            showCands()
            return
        }
        val ei = currentInputEditorInfo
        val action = (ei?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        if (ei != null && (ei.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0 &&
            action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED
        ) {
            ic?.performEditorAction(action)
        } else sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
    }

    // ---- 長按後不放手、拖動即可即時移動游標 ----
    private var curPos = -1          // 目前游標位置（-1＝這個編輯框讀不到，改用方向鍵）
    private var curMax = 0
    private var curVerified = false

    private fun cursorStart() {
        commitAll()
        keyArea.alpha = 0.35f
        curVerified = false
        val c = ic
        if (c == null) {
            curPos = -1
            return
        }
        val b = c.getTextBeforeCursor(100000, 0)
        val a = c.getTextAfterCursor(100000, 0)
        if (b != null && a != null) {
            curPos = b.length
            curMax = b.length + a.length
        } else {
            curPos = -1
        }
    }

    private fun moveCursor(dx: Int, dy: Int) {
        val c = ic ?: return
        if (dx != 0) {
            val key = if (dx > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
            if (curPos < 0) {
                sendDownUpKeyEvents(key)
                return
            }
            val np = (curPos + dx).coerceIn(0, curMax)
            if (np == curPos) return
            curPos = np
            c.setSelection(np, np)
            if (!curVerified) {
                curVerified = true
                val real = c.getTextBeforeCursor(100000, 0)?.length
                if (real != np) {
                    // 這個編輯框不接受直接設定游標位置，改用方向鍵
                    curPos = -1
                    sendDownUpKeyEvents(key)
                }
            }
            return
        }
        sendDownUpKeyEvents(if (dy > 0) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP)
        if (curPos >= 0) c.getTextBeforeCursor(100000, 0)?.let { curPos = it.length }
    }

    // ---------- 離線語音輸入（sherpa-onnx + SenseVoice） ----------
    @Volatile private var recording = false
    @Volatile private var discardVoice = false
    @Volatile private var voiceBusy = false
    @Volatile private var extendSilence = false
    @Volatile private var voiceExecutor: ExecutorService? = null
    private var voiceStatus: TextView? = null
    private var voiceBtn: TextView? = null
    private val asrRelease = Runnable { Thread { Asr.release() }.start() }

    private fun asrLang(): String = prefs.getString("asrLang", "") ?: ""

    private fun startVoice() {
        commitAll()
        if (!Asr.installed(this)) {
            notify("尚未下載離線語音模型，請按 ⚙ 設定 → 離線語音輸入下載")
            return
        }
        openVoicePanel()
    }

    private fun stopVoice(discard: Boolean) {
        discardVoice = discard
        recording = false
        extendSilence = false
        if (discard) voiceExecutor?.shutdownNow()
    }

    private fun setVoice(msg: String) { voiceStatus?.text = msg }

    private fun styleVoiceBtn(rec: Boolean) {
        voiceBtn?.apply {
            text = if (rec) "⏹" else "🎤"
            scaleX = 1f
            scaleY = 1f
            (background as? GradientDrawable)?.setColor(color(if (rec) R.color.kb_record else R.color.kb_accent))
        }
    }

    private fun openVoicePanel() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(color(R.color.kb_popup_bg))
        }
        val langs = listOf("" to "自動", "yue" to "粵語", "zh" to "普通話", "en" to "English")
        for ((code, label) in langs) {
            val sel = asrLang() == code
            head.addView(TextView(this).apply {
                text = label
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(color(if (sel) R.color.kb_text_on_accent else R.color.kb_text_primary))
                background = roundBg(if (sel) "#07C160" else "#EDEDED")
                setOnClickListener {
                    if (!recording && !voiceBusy) {
                        prefs.edit().putString("asrLang", code).apply()
                        openVoicePanel()
                    }
                }
            }, lp(0, dimen(R.dimen.kb_small_button_height), 1f, dimen(R.dimen.kb_key_margin)))
        }
        head.addView(cell("返回", 13f, "#D0D0D0") { closePanel(); updateTop() }, lp(dp(54), dp(34), 0f, dp(3)))
        root.addView(head, lp(-1, dp(44)))

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        voiceBtn = TextView(this).apply {
            text = "🎤"
            textSize = 34f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color(R.color.kb_accent))
            }
            setOnClickListener { toggleRecording() }
        }
        voiceStatus = TextView(this).apply {
            text = "按一下開始說話"
            textSize = 14f
            setTextColor(color(R.color.kb_text_primary))
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener { if (recording) extendSilence = true }
        }
        body.addView(voiceBtn, lp(dp(72), dp(72)).apply { topMargin = dp(8) })
        body.addView(voiceStatus, lp(-1, -2).apply { topMargin = dp(6) })
        root.addView(body, lp(-1, 0, 1f))
        val footer = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        footer.addView(View(this@ImeService), lp(0, dimen(R.dimen.kb_toolbar_height), 1f))
        footer.addView(delKey(), lp(dp(62), dp(40), 0f, dp(3)))
        footer.addView(cell("⏎", 18f, "#07C160", Color.WHITE) { onEnter() }, lp(dp(70), dp(40), 0f, dp(3)))
        root.addView(footer, lp(-1, dimen(R.dimen.kb_footer_height)))
        openPanel(root)
    }

    private fun toggleRecording() {
        if (voiceBusy) return
        if (recording) recording = false else startRecording()
    }

    private fun startRecording() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            setVoice("請先授權麥克風，授權後再按一次")
            startActivity(
                Intent(this, PermActivity::class.java).putExtra("perm", "mic").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return
        }
        val sr = Asr.SAMPLE_RATE
        val minBuf = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val ar = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC, sr, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, sr * 2)
            )
        } catch (_: Exception) { null }
        if (ar == null || ar.state != AudioRecord.STATE_INITIALIZED) {
            ar?.release()
            setVoice("無法使用麥克風（可能被其他 App 佔用）")
            return
        }
        handler.removeCallbacks(asrRelease)
        discardVoice = false
        extendSilence = false
        recording = true
        voiceBusy = false
        styleVoiceBtn(true)
        val pauseMs = prefs.getInt("vadPauseMs", 3000)
        val maxMs = prefs.getInt("vadMaxMs", 120000).coerceAtLeast(1000)
        val idleMs = prefs.getInt("vadIdleMs", 20000).coerceAtLeast(1000)
        val executor = Executors.newSingleThreadExecutor()
        voiceExecutor = executor
        setVoice(if (pauseMs > 0) "說話中…說完再按一下（停頓 ${pauseMs / 1000.0} 秒會自動結束）" else "說話中…說完再按一下（不會因停頓自動結束）")
        Thread {
            val pauseChunks = pauseMs / 100
            val idleChunks = idleMs / 100
            val maxN = sr / 1000 * maxMs
            val samples = FloatArray(maxN)
            val previewList = mutableListOf<String>()
            var n = 0
            var segStart = 0
            var segSpeech = false
            var segSilent = 0
            val buf = ShortArray(sr / 10)
            var noise = 0.0
            var noiseSum = 0.0
            var noiseCount = 0
            var chunks = 0
            var speech = false
            var silent = 0
            var idle = 0
            var aboveCount = 0

            fun submitSegment(from: Int, to: Int) {
                if (to <= from || discardVoice) return
                val segment = trimAndCompressSilence(samples.copyOfRange(from, to), 220.0)
                if (segment.size < sr / 3) return
                try {
                    executor.submit {
                        if (!discardVoice) {
                            try {
                                val text = Asr.transcribe(this, segment, asrLang()).trim()
                                if (text.isNotEmpty()) {
                                    previewList += text
                                    val snapshot = previewList.joinToString("")
                                    handler.post { if (!discardVoice) setVoice("辨識中…\n$snapshot") }
                                }
                            } catch (e: Throwable) {
                                handler.post {
                                    if (!discardVoice) setVoice("辨識失敗：${e.message ?: e.javaClass.simpleName}")
                                }
                            }
                        }
                    }
                } catch (_: java.util.concurrent.RejectedExecutionException) { }
            }

            try {
                ar.startRecording()
                while (recording && n < maxN) {
                    val r = ar.read(buf, 0, buf.size)
                    if (r <= 0) continue
                    var sum = 0.0
                    val take = minOf(r, maxN - n)
                    for (i in 0 until r) {
                        val v = buf[i].toInt()
                        sum += v.toDouble() * v
                        if (i < take) samples[n + i] = v / 32768f
                    }
                    n += take
                    val rms = sqrt(sum / r)
                    chunks++
                    if (chunks <= 5) {
                        noiseSum += rms
                        noiseCount++
                        noise = maxOf(noiseSum / noiseCount, 120.0)
                    } else {
                        val thr = (noise * 2.2).coerceIn(220.0, 2500.0)
                        if (rms > thr) {
                            aboveCount++
                            if (aboveCount >= 2) {
                                speech = true
                                silent = 0
                                idle = 0
                                segSpeech = true
                                segSilent = 0
                            }
                        } else {
                            aboveCount = 0
                            if (segSpeech) segSilent++
                            if (speech) {
                                if (extendSilence) {
                                    extendSilence = false
                                    silent = 0
                                } else {
                                    silent++
                                    val leftMs = (pauseChunks - silent) * 100
                                    if (pauseChunks > 0 && leftMs in 1..1500) {
                                        handler.post {
                                            if (recording) setVoice("還有 %.1f 秒自動結束（撳畫面可繼續）".format(leftMs / 1000.0))
                                        }
                                    }
                                    if (pauseChunks > 0 && silent >= pauseChunks) recording = false
                                }
                            } else {
                                idle++
                                if (idle >= idleChunks) recording = false
                            }
                        }
                        if (!speech) noise = (noise * 0.99 + rms * 0.01).coerceIn(120.0, 2000.0)
                    }
                    if (segSpeech && (segSilent >= 4 || n - segStart >= sr * 8)) {
                        submitSegment(segStart, n)
                        segStart = n
                        segSpeech = false
                        segSilent = 0
                    }
                    val lvl = (rms / 3000.0).coerceIn(0.0, 1.0).toFloat()
                    handler.post { voiceBtn?.let { it.scaleX = 1f + lvl * 0.25f; it.scaleY = it.scaleX } }
                }
            } catch (_: Exception) {
            } finally {
                try { ar.stop() } catch (_: Exception) {}
                ar.release()
            }
            recording = false
            extendSilence = false
            if (segSpeech && n > segStart) submitSegment(segStart, n)
            voiceBusy = true
            handler.post { styleVoiceBtn(false); setVoice("辨識中…") }
            executor.shutdown()
            try { executor.awaitTermination(10, TimeUnit.SECONDS) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
            voiceExecutor = null
            val result = previewList.joinToString("")
            handler.post {
                voiceBusy = false
                if (discardVoice) return@post
                if (result.isBlank()) setVoice("沒聽到聲音，請再按一下重試")
                else {
                    commitVoice(result)
                    scheduleAsrRelease()
                }
            }
        }.start()
    }

    /** 去掉頭尾靜音；內部連續靜音最多保留 300ms，避免長停頓造成幻聽或漏字。 */
    private fun trimAndCompressSilence(data: FloatArray, thr: Double): FloatArray {
        if (data.isEmpty()) return data
        val frame = Asr.SAMPLE_RATE / 50
        val frames = data.size / frame
        if (frames == 0) return data
        val voiced = BooleanArray(frames)
        for (f in 0 until frames) {
            var sum = 0.0
            val base = f * frame
            for (i in 0 until frame) {
                val v = data[base + i].toDouble()
                sum += v * v
            }
            voiced[f] = sqrt(sum / frame) * 32768.0 > thr
        }
        val first = voiced.indexOfFirst { it }
        if (first < 0) return FloatArray(0)
        val last = voiced.indexOfLast { it }
        val keepGapFrames = 15
        val out = FloatArray((last - first + 1) * frame)
        var write = 0
        var f = first
        var gap = 0
        while (f <= last) {
            if (voiced[f]) gap = 0 else gap++
            if (gap <= keepGapFrames) {
                System.arraycopy(data, f * frame, out, write, frame)
                write += frame
            }
            f++
        }
        return out.copyOf(write)
    }

    private fun onRecorded(data: FloatArray, heard: Boolean) {
        styleVoiceBtn(false)
        if (discardVoice) return
        val trimmed = if (heard) trimAndCompressSilence(data, 220.0) else FloatArray(0)
        if (!heard || trimmed.size < Asr.SAMPLE_RATE / 3) {
            setVoice("沒聽到聲音，請再按一下重試")
            return
        }
        voiceBusy = true
        setVoice("辨識中…（第一次載入模型約需數秒）")
        val lang = asrLang()
        Thread {
            val text = try {
                Asr.transcribe(this, trimmed, lang)
            } catch (e: Throwable) {
                handler.post {
                    voiceBusy = false
                    setVoice("辨識失敗：${e.message ?: e.javaClass.simpleName}")
                }
                return@Thread
            }
            handler.post {
                voiceBusy = false
                if (!discardVoice) commitVoice(text)
                scheduleAsrRelease()
            }
        }.start()
    }

    private fun commitVoice(text: String) {
        if (text.isBlank()) { setVoice("沒有辨識到內容，請再試一次"); return }
        // 自動標點：模型未安裝時原樣回傳，不影響原有流程
        val punctuated = try { Asr.punctuate(this, text) } catch (_: Throwable) { text }
        // 先標點、後數字正規化，否則文字含標點會令純數字判斷失效
        val normalizedText = VoiceTextNormalizer.normalize(this, punctuated)
        // SenseVoice 對普通話多半輸出簡體：依「繁／简」設定統一字形
        val out = try {
            if (simplified) t2s?.transliterate(normalizedText) ?: normalizedText else s2t?.transliterate(normalizedText) ?: normalizedText
        } catch (_: Exception) { normalizedText }
        commitAll()
        ic?.commitText(out, 1)
        setVoice("已輸入：$out\n（再按一下可繼續說）")
    }

    /** 閒置 3 分鐘後釋放模型記憶體，下次說話時再載入。 */
    private fun scheduleAsrRelease() {
        handler.removeCallbacks(asrRelease)
        handler.postDelayed(asrRelease, 180000)
    }

    // ---------- 頂部工具欄 ----------
    /** 面板內長按不要觸發「拖動游標」。 */
    private inner class NoDragFrame(ctx: Context) : FrameLayout(ctx) {
        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) kbRoot.suppress = true
            return super.dispatchTouchEvent(ev)
        }
    }

    /**
     * 依狀態決定頂部顯示什麼：
     * 候選字（輸入中或剛完成的關聯詞）> 剛複製的文字 > 工具欄。
     *
     * 注意：關聯詞是在組字清空「之後」才產生的，所以不能只看 comp 是否為空，
     * 必須同時看 relatedCands，否則相關詞一算出來就會被工具列蓋掉。
     */
    private fun updateTop() {
        if (!::midFrame.isInitialized) return
        if (clipSuggest != null && SystemClock.elapsedRealtime() - clipTime > 180000) clipSuggest = null
        val showProductCand = choosingProduct
        val showCand = !showProductCand && (notice || comp.isNotEmpty() || relatedCands.isNotEmpty())
        val showChip = !showCand && clipSuggest != null
        candScroll.visibility = if (showCand) View.VISIBLE else View.GONE
        productCandScroll.visibility = if (showProductCand) View.VISIBLE else View.GONE
        clipChip.visibility = if (showChip) View.VISIBLE else View.GONE
        toolbar.visibility = if (!showCand && !showProductCand && !showChip) View.VISIBLE else View.GONE
        val productParams = (productCandScroll.layoutParams as? LinearLayout.LayoutParams)
            ?: LinearLayout.LayoutParams(-1, 0)
        productParams.height = if (showProductCand) dp(118) else 0
        productParams.weight = 0f
        productCandScroll.layoutParams = productParams
        val frameParams = (midFrame.layoutParams as? LinearLayout.LayoutParams)
            ?: LinearLayout.LayoutParams(0, dimen(R.dimen.kb_toolbar_height), 1f)
        frameParams.height = dimen(R.dimen.kb_toolbar_height)
        frameParams.weight = 1f
        midFrame.layoutParams = frameParams
        midFrame.requestLayout()
        if (showChip) clipChipText.text = clipSuggest!!.replace('\n', ' ')
    }

    private fun keyH(): Int {
        if (::keyArea.isInitialized && keyArea.height > 0) lastKeyH = keyArea.height
        return if (lastKeyH > 0) lastKeyH else dimen(R.dimen.kb_panel_height)
    }

    private fun openPanel(content: View) {
        stopVoice(true)
        stopScan()
        commitAll()
        val h = keyH()
        extraPanel.setBackgroundColor(color(R.color.kb_popup_bg))
        extraPanel.removeAllViews()
        extraPanel.layoutParams = LinearLayout.LayoutParams(-1, h)
        extraPanel.addView(content, FrameLayout.LayoutParams(-1, -1))
        keyArea.visibility = View.GONE
        extraPanel.visibility = View.VISIBLE
    }

    private fun closePanel() {
        stopVoice(true)
        if (!::extraPanel.isInitialized || extraPanel.visibility != View.VISIBLE) return
        extraPanel.visibility = View.GONE
        extraPanel.removeAllViews()
        if (!scanning) keyArea.visibility = View.VISIBLE
    }

    private fun openSettings() {
        commitAll()
        startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun updateScanClearButton() {
        if (!::scanClearBtn.isInitialized) return
        scanClearBtn.text = if (scanClearEnabled) "清除\nON" else "保留\nOFF"
        scanClearBtn.setTextColor(if (scanClearEnabled) color(R.color.kb_text_on_accent) else color(R.color.kb_text_primary))
        scanClearBtn.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (scanClearEnabled) color(R.color.kb_accent) else color(R.color.kb_key_bg))
        }
    }

    private fun updateFullCodeButton() {
        if (!::fullCodeBtn.isInitialized) return
        fullCodeBtn.text = if (fullCodeEnabled) "全碼\nON" else "全碼\nOFF"
        fullCodeBtn.setTextColor(if (fullCodeEnabled) color(R.color.kb_text_on_accent) else color(R.color.kb_text_primary))
        fullCodeBtn.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (fullCodeEnabled) color(R.color.kb_accent) else color(R.color.kb_key_bg))
        }
    }

    private fun roundBg(color: String) = GradientDrawable().apply {
        setColor(uiColor(color))
        cornerRadius = dp(6).toFloat()
    }

    private fun lp(w: Int, h: Int, weight: Float = 0f, m: Int = 0) =
        LinearLayout.LayoutParams(w, h, weight).apply { setMargins(m, m, m, m) }

    // ---------- 簡繁轉換 ----------
    private fun conv(s: String): String {
        if (!simplified) return s
        val t = t2s
        if (t == null) {
            if (!convWarned) { convWarned = true; notify("此手機不支援簡繁轉換") }
            return s
        }
        return try { t.transliterate(s) } catch (_: Exception) { s }
    }

    private fun toggleSimplified() {
        commitAll()
        simplified = !simplified
        prefs.edit().putBoolean("simp", simplified).apply()
        convBtn.text = if (simplified) "简" else "繁"
        if (simplified && t2s == null) conv("繁")   // 不支援時提示一次
    }

    // ---------- 剪貼板 ----------
    private fun loadClips() {
        try {
            val a = JSONArray(prefs.getString("clips", "[]"))
            for (i in 0 until a.length()) clips.add(a.getString(i))
        } catch (_: Exception) {}
    }

    private fun saveClips() { prefs.edit().putString("clips", JSONArray(clips).toString()).apply() }

    private fun addClip(t: String) {
        if (t.isBlank() || t.length > 5000) return
        clips.remove(t)
        clips.add(0, t)
        while (clips.size > 30) clips.removeAt(clips.size - 1)
        saveClips()
    }

    private fun readClip(): String? = try {
        cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
            ?.takeIf { it.isNotBlank() }
    } catch (_: Exception) { null }

    private fun onClipChanged() {
        val t = readClip() ?: return
        addClip(t)
        clipSuggest = t
        clipTime = SystemClock.elapsedRealtime()
        clipDismissed = null
        updateTop()
    }

    /** 鍵盤打開時：3 分鐘內複製過的文字，顯示在工具欄位置。 */
    private fun checkClip() {
        val t = readClip() ?: run { updateTop(); return }
        if (clips.firstOrNull() != t) addClip(t)
        val ts = try { cm.primaryClipDescription?.timestamp ?: 0L } catch (_: Exception) { 0L }
        val age = System.currentTimeMillis() - ts
        if (ts > 0 && age in 0..180000 && t != clipDismissed) {
            clipSuggest = t
            clipTime = SystemClock.elapsedRealtime() - age
        }
        updateTop()
    }

    private fun useSuggestedClip() {
        val t = clipSuggest ?: return
        commitAll()
        ic?.commitText(t, 1)
        dismissClip()
    }

    private fun dismissClip() {
        clipDismissed = clipSuggest
        clipSuggest = null
        updateTop()
    }

    private fun openClipPanel() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(color(R.color.kb_popup_bg))
        }
        head.addView(TextView(this).apply {
            text = "剪貼板（點一下貼上）"; textSize = 14f; setTextColor(color(R.color.kb_text_primary))
            setPadding(dp(12), 0, 0, 0)
        }, lp(0, dp(44), 1f))
        head.addView(cell("清空", 13f, "#EDEDED") {
            clips.clear(); saveClips(); clipSuggest = null; openClipPanel()
        }, lp(dp(54), dp(32), 0f, dp(3)))
        head.addView(cell("返回", 13f, "#07C160", Color.WHITE) { closePanel(); updateTop() },
            lp(dp(54), dp(32), 0f, dp(3)))
        root.addView(head, lp(-1, dp(44)))

        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(4), dp(4), dp(4), dp(4)) }
        if (clips.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "還沒有複製過文字"; textSize = 14f; setTextColor(color(R.color.kb_text_secondary))
                gravity = Gravity.CENTER; setPadding(0, dp(40), 0, 0)
            })
        }
        for (t in clips.toList()) {
            val row = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = roundBg("#FFFFFF")
            }
            row.addView(TextView(this).apply {
                text = t.replace('\n', ' ')
                textSize = 15f
                setTextColor(color(R.color.kb_text_primary))
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(12), dp(8), dp(8), dp(8))
                setOnClickListener {
                    commitAll()
                    ic?.commitText(t, 1)
                    closePanel()
                    updateTop()
                }
            }, lp(0, -2, 1f))
            row.addView(TextView(this).apply {
                text = "✕"; textSize = 15f; setTextColor(color(R.color.kb_text_secondary)); gravity = Gravity.CENTER
                setOnClickListener {
                    clips.remove(t); saveClips()
                    if (clipSuggest == t) clipSuggest = null
                    openClipPanel()
                }
            }, lp(dp(44), dp(44)))
            list.addView(row, lp(-1, -2, 0f, dp(2)))
        }
        val sv = ScrollView(this)
        sv.addView(list)
        root.addView(sv, lp(-1, 0, 1f))
        openPanel(root)
    }

    // ---------- 表情符號 ----------
    private val emojiCats: List<Pair<String, String>> = listOf(
        "😀" to "😀 😃 😄 😁 😆 😅 🤣 😂 🙂 😉 😊 😇 🥰 😍 🤩 😘 😋 😛 😜 🤪 😎 🤓 🥳 😏 😒 😞 😔 😟 😕 🙁 😣 😖 😫 😩 🥺 😢 😭 😤 😠 😡 🤬 🤯 😳 🥵 🥶 😱 😨 😰 😥 😓 🤗 🤔 🤭 🤫 😶 😐 😑 😬 🙄 😯 😴 🤤 😷 🤒 🤕 🤢 🤮 🤧 😵 🤠 🥱 😈 👻 💀 🤡 💩",
        "👍" to "👍 👎 👌 ✌\uFE0F 🤞 🤟 🤘 🤙 👈 👉 👆 👇 ☝\uFE0F ✋ 🤚 🖐\uFE0F 👋 👏 🙌 👐 🤝 🙏 💪 ✍\uFE0F 🤳 👀 👂 👃 👄 🧠 🦷 👶 👦 👧 👨 👩 👴 👵",
        "❤" to "❤\uFE0F 🧡 💛 💚 💙 💜 🖤 🤍 🤎 💔 ❣\uFE0F 💕 💞 💓 💗 💖 💘 💝 💯 💢 💥 💫 💦 💨 🔥 ✨ ⭐ 🌟 ⚡ 🎉 🎊 🎁 🏆 ✅ ❌ ❗ ❓ ⭕ 🔴 🟠 🟡 🟢 🔵 🟣",
        "🐶" to "🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐨 🐯 🦁 🐮 🐷 🐸 🐵 🐔 🐧 🐦 🐤 🦆 🦅 🦉 🐺 🐴 🦄 🐝 🐛 🦋 🐌 🐞 🐜 🐢 🐍 🐙 🦀 🐠 🐬 🐳 🐘 🌸 🌹 🌻 🌲 🍀 🌈 ☀\uFE0F 🌙 ⭐ ☁\uFE0F ❄\uFE0F",
        "🍎" to "🍎 🍊 🍋 🍌 🍉 🍇 🍓 🍒 🍑 🥭 🍍 🥝 🍅 🥕 🌽 🥔 🍞 🧀 🥚 🍳 🥓 🍔 🍟 🍕 🌭 🥪 🌮 🍜 🍝 🍣 🍤 🍙 🍚 🍰 🎂 🍦 🍩 🍪 🍫 🍬 ☕ 🍵 🍺 🍻 🍷 🥂 🥤",
        "⚽" to "⚽ 🏀 🏈 ⚾ 🎾 🏐 🎱 🏓 🏸 🥊 🎯 🎮 🎲 🎵 🎶 🎤 🎧 🎬 📷 📱 💻 ⌚ 💡 🔑 🔒 📌 📎 ✂\uFE0F 📦 💰 💳 🛒 🚗 🚕 🚌 🚇 ✈\uFE0F 🚀 🏠 🏢 ⏰ 📅 📞 ✉\uFE0F"
    )
    private val emojiTabs = listOf("🕘") + emojiCats.map { it.first }

    private fun recentEmoji(): List<String> =
        (prefs.getString("emojiRecent", "") ?: "").split(" ").filter { it.isNotEmpty() }

    private fun addRecentEmoji(e: String) {
        val l = ArrayList(recentEmoji())
        l.remove(e)
        l.add(0, e)
        while (l.size > 24) l.removeAt(l.size - 1)
        prefs.edit().putString("emojiRecent", l.joinToString(" ")).apply()
    }

    private fun openEmojiPanel(tab: Int) {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tabs = LinearLayout(this).apply { setBackgroundColor(color(R.color.kb_popup_bg)); gravity = Gravity.CENTER_VERTICAL }
        for ((i, label) in emojiTabs.withIndex()) {
            tabs.addView(TextView(this).apply {
                text = label; textSize = 20f; gravity = Gravity.CENTER
                if (i == tab) background = roundBg("#EDEDED")
                setOnClickListener { openEmojiPanel(i) }
            }, lp(0, dp(36), 1f, dp(2)))
        }
        root.addView(tabs, lp(-1, dp(40)))

        val items = if (tab == 0) recentEmoji() else emojiCats[tab - 1].second.split(" ").filter { it.isNotEmpty() }
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(2), dp(2), dp(2), dp(2)) }
        if (items.isEmpty()) {
            grid.addView(TextView(this).apply {
                text = "還沒有最近使用的表情"; textSize = 14f; setTextColor(color(R.color.kb_text_secondary))
                gravity = Gravity.CENTER; setPadding(0, dp(40), 0, 0)
            })
        }
        val cols = 8
        var i = 0
        while (i < items.size) {
            val row = LinearLayout(this)
            for (j in 0 until cols) {
                val e = items.getOrNull(i + j)
                row.addView(TextView(this).apply {
                    if (e != null) {
                        text = e; textSize = 24f; gravity = Gravity.CENTER
                        setOnClickListener {
                            commitAll()
                            ic?.commitText(e, 1)
                            addRecentEmoji(e)
                        }
                    }
                }, lp(0, dp(44), 1f))
            }
            grid.addView(row)
            i += cols
        }
        val sv = ScrollView(this)
        sv.addView(grid)
        root.addView(sv, lp(-1, 0, 1f))

        val bottom = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(color(R.color.kb_popup_bg)) }
        bottom.addView(cell("返回", 15f, "#D0D0D0") { closePanel(); updateTop() }, lp(dp(70), dp(40), 0f, dp(3)))
        bottom.addView(View(this), lp(0, dp(40), 1f))
        bottom.addView(delKey(), lp(dp(70), dp(40), 0f, dp(3)))
        root.addView(bottom, lp(-1, dimen(R.dimen.kb_footer_height)))
        openPanel(root)
    }

    // ---------- 掃描（在鍵盤範圍內） ----------
    private fun toggleScan() { if (scanning) stopScan() else startScan() }

    private fun startScan() {
        if (choosingProduct) {
            choosingProduct = false
            fuzzyCandidates = emptyList()
            notice = false
            showCands()
        }
        commitAll()
        closePanel()
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "請先授權相機", Toast.LENGTH_LONG).show()
            startActivity(Intent(this, PermActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        val h = keyH()
        scanPanel.layoutParams = LinearLayout.LayoutParams(-1, h)
        keyArea.visibility = View.GONE
        scanPanel.visibility = View.VISIBLE
        scanBtn.text = "關閉"
        scanning = true
        scanDone = false
        ocrSeen.clear()
        scanStart = SystemClock.elapsedRealtime()
        lastOcr = 0L
        lastLookupHint = 0L
        setHint("把條碼對準畫面")
        if (outName) Thread { ProductDb.count(this) }.start()
        registry.currentState = Lifecycle.State.STARTED

        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            if (!scanning) return@addListener
            val provider = future.get()
            camProvider = provider
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(pv.surfaceProvider) }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(camExec) { proxy -> analyze(proxy) }
            provider.unbindAll()
            provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
        }, ContextCompat.getMainExecutor(this))
    }

    private fun stopScan() {
        if (!scanning) return
        scanning = false
        try { camProvider?.unbindAll() } catch (_: Exception) {}
        registry.currentState = Lifecycle.State.CREATED
        scanPanel.visibility = View.GONE
        keyArea.visibility = View.VISIBLE
        scanBtn.text = "掃描"
    }

    private fun setHint(t: String) {
        (scanPanel.getChildAt(1) as? TextView)?.text = t
    }

    @SuppressLint("UnsafeOptInUsageError")
    private fun analyze(proxy: ImageProxy) {
        val img = proxy.image
        if (img == null || scanDone || !scanning) {
            proxy.close()
            return
        }
        val input = InputImage.fromMediaImage(img, proxy.imageInfo.rotationDegrees)
        scanner.process(input)
            .addOnSuccessListener { list ->
                val now = SystemClock.elapsedRealtime()
                val values = list.mapNotNull { it.rawValue?.trim()?.takeIf { value -> value.isNotEmpty() } }
                // 品名模式逐一查找完整碼或至少六位的唯一/多候選片段。
                val resolved = values.asSequence()
                    .map { it to ProductDb.findMatches(this, it) }
                    .firstOrNull { it.second.isNotEmpty() }
                val fuzzyResolved = if (resolved == null) {
                    values.asSequence()
                        .map { it to ProductDb.findFallbackMatches(this, it) }
                        .firstOrNull { it.second.isNotEmpty() }
                } else null
                val v = resolved?.first ?: fuzzyResolved?.first ?: values.firstOrNull()
                if (v != null) {
                    val matches = resolved?.second.orEmpty()
                    if (matches.size > 1) {
                        acceptChoices(v, matches)
                    } else if (matches.size == 1) {
                        accept(v)
                    } else if (fuzzyResolved != null) {
                        acceptFuzzyChoices(v, fuzzyResolved.second)
                    } else if (outName) {
                        if (now - lastLookupHint > 2000) {
                            lastLookupHint = now
                            setHint("讀到條碼但未找到可信商品，請繼續掃描…")
                        }
                    } else {
                        accept(v)
                    }
                    proxy.close()
                } else {
                    if (outName && values.isNotEmpty() && now - lastLookupHint > 2000) {
                        lastLookupHint = now
                        setHint("讀到條碼但商品庫未命中，請對準商品條碼；繼續掃描中…")
                    }
                    if (scanning && !scanDone && now - scanStart > 2000 && now - lastOcr > 350) {
                        // 條碼掃不到或目前讀到的條碼未命中：仍嘗試辨識「條碼正下方」印的完整數字
                        lastOcr = now
                        if (values.isEmpty()) setHint("掃不到條碼，正在辨識條碼下方的數字…")
                        val bmp = try {
                            val raw = proxy.toBitmap()
                            val deg = proxy.imageInfo.rotationDegrees
                            if (deg == 0) raw
                            else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(deg.toFloat()) }, true)
                        } catch (e: Exception) {
                            null
                        }
                        if (bmp == null) {
                            proxy.close()
                        } else {
                            ocr.process(InputImage.fromBitmap(bmp, 0))
                                .addOnSuccessListener { t -> handleOcr(t, bmp) }
                                .addOnCompleteListener { proxy.close() }
                        }
                    } else {
                        proxy.close()
                    }
                }
            }
            .addOnFailureListener { proxy.close() }
    }

    private fun accept(v: String) {
        if (scanDone || !scanning) return
        scanDone = true
        handler.post { onScanned(v) }
    }

    private fun acceptChoices(code: String, matches: List<ProductMatcher.Match>) {
        if (scanDone || !scanning) return
        scanDone = true
        handler.post { showProductChoices(code, matches) }
    }

    private fun acceptFuzzyChoices(code: String, candidates: List<FuzzyMatchCandidate>) {
        if (scanDone || !scanning || candidates.isEmpty()) return
        scanDone = true
        handler.post { showFuzzyProductChoices(code, candidates) }
    }

    private fun showFuzzyProductChoices(code: String, candidates: List<FuzzyMatchCandidate>) {
        stopScan()
        stopDelRepeat()
        fuzzyCandidates = candidates
        productCandBar.removeAllViews()
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(4), 0)
        }
        header.addView(TextView(this).apply {
            text = "可能是以下商品（${code.takeLast(6)}），請確認："
            textSize = 13f
            setTextColor(color(R.color.kb_text_secondary))
            gravity = Gravity.CENTER_VERTICAL
        }, LinearLayout.LayoutParams(0, -1, 1f))
        header.addView(TextView(this).apply {
            text = "取消"
            textSize = 12f
            setTextColor(color(R.color.kb_accent))
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = "取消模糊商品候選"
            setPadding(dp(8), 0, dp(8), 0)
            setOnClickListener {
                fuzzyCandidates = emptyList()
                choosingProduct = false
                notice = false
                showCands()
            }
        }, LinearLayout.LayoutParams(-2, -1))
        productCandBar.addView(header, LinearLayout.LayoutParams(-1, dp(30)))
        for (candidate in candidates) {
            productCandBar.addView(TextView(this).apply {
                val origin = if (candidate.origin == FuzzyMatchOrigin.BARCODE_TYPO) "條碼容錯" else "品名容錯"
                val score = (candidate.confidence * 100).toInt().coerceIn(0, 100)
                text = "${candidate.name}\n$origin $score% · 後6碼 ${candidate.code.takeLast(6)}"
                textSize = 12f
                setTextColor(color(R.color.kb_text_primary))
                gravity = Gravity.CENTER_VERTICAL
                maxLines = 2
                isClickable = true
                isFocusable = true
                contentDescription = "${candidate.name}，$origin，信心 $score%，點擊確認"
                setPadding(dp(12), 0, dp(12), 0)
                background = GradientDrawable().apply {
                    setColor(color(R.color.kb_key_bg))
                    cornerRadius = dp(6).toFloat()
                }
                setOnClickListener { onFuzzyCandidateSelected(candidate) }
            }, LinearLayout.LayoutParams(-1, dp(48)).apply {
                setMargins(dp(4), dp(1), dp(4), dp(1))
            })
        }
        choosingProduct = true
        notice = true
        updateTop()
    }

    private fun onFuzzyCandidateSelected(candidate: FuzzyMatchCandidate) {
        if (!choosingProduct || fuzzyCandidates.none { it == candidate }) return
        fuzzyCandidates = emptyList()
        choosingProduct = false
        notice = false
        showCands()
        onScanned(candidate.code, candidate.name)
    }

    private fun showProductChoices(code: String, matches: List<ProductMatcher.Match>) {
        stopScan()
        stopDelRepeat()
        fuzzyCandidates = emptyList()
        productCandBar.removeAllViews()
        productCandBar.addView(TextView(this).apply {
            text = "選擇商品："
            textSize = 13f
            setTextColor(color(R.color.kb_text_secondary))
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(6), 0)
        }, LinearLayout.LayoutParams(-1, dp(28)))
        for (match in matches) {
            productCandBar.addView(TextView(this).apply {
                val matchCode = match.code.trim()
                text = "${match.name}\n後6碼 ${matchCode.takeLast(6)}"
                textSize = 12f
                setTextColor(color(R.color.kb_text_primary))
                gravity = Gravity.CENTER_VERTICAL
                maxLines = 2
                isClickable = true
                isFocusable = true
                contentDescription = "${match.name}，條碼後六碼 ${matchCode.takeLast(6)}"
                setPadding(dp(12), 0, dp(12), 0)
                background = GradientDrawable().apply {
                    setColor(color(R.color.kb_key_bg))
                    cornerRadius = dp(6).toFloat()
                }
                setOnClickListener {
                    choosingProduct = false
                    notice = false
                    showCands()
                    onScanned(match.code, match.name)
                }
            }, LinearLayout.LayoutParams(-1, dp(44)).apply { setMargins(dp(4), dp(1), dp(4), dp(1)) })
        }
        choosingProduct = true
        notice = true
        updateTop()
    }

    /**
     * 只接受「正上方有條碼」的數字行：
     * 1) 找出整行幾乎都是數字的文字行（同一水平帶的數字會合併，EAN-13 常被拆成 3 段）；
     * 2) 檢查該行正上方是不是一排垂直條紋（條碼）；
     * 3) 6–14 位，候選片段需重複確認，以降低誤讀。
     */
    private fun handleOcr(t: Text, bmp: Bitmap) {
        if (scanDone || !scanning) return
        class DL(val text: String, val r: Rect)

        val lines = ArrayList<DL>()
        for (b in t.textBlocks) for (l in b.lines) {
            val r = l.boundingBox ?: continue
            val digits = l.text.filter { it.isDigit() }
            val junk = l.text.count { !it.isDigit() && !it.isWhitespace() }
            if (digits.isNotEmpty() && junk <= 1) lines.add(DL(digits, r))
        }
        if (lines.isEmpty()) return

        val cands = ArrayList<DL>(lines)
        // 合併同一水平帶、由左到右的數字段
        val sorted = lines.sortedBy { it.r.centerY() }
        val used = BooleanArray(sorted.size)
        for (i in sorted.indices) {
            if (used[i]) continue
            val band = ArrayList<DL>()
            band.add(sorted[i])
            for (j in i + 1 until sorted.size) {
                if (!used[j] && abs(sorted[j].r.centerY() - sorted[i].r.centerY()) <= sorted[i].r.height() * 0.6) {
                    band.add(sorted[j]); used[j] = true
                }
            }
            if (band.size > 1) {
                val ordered = band.sortedBy { it.r.left }
                val u = Rect(ordered[0].r)
                for (d in ordered) u.union(d.r)
                cands.add(DL(ordered.joinToString("") { it.text }, u))
            }
        }

        for (c in cands) {
            if (c.text.length !in 6..14) continue
            if (!barcodeAbove(bmp, c.r)) continue
            val matches = ProductDb.findMatches(this, c.text)
            val fuzzy = if (matches.isEmpty()) ProductDb.findFallbackMatches(this, c.text) else emptyList()
            if (outName && matches.isEmpty() && fuzzy.isEmpty()) continue
            val ok = gs1Ok(c.text)
            val n = (ocrSeen[c.text] ?: 0) + 1
            ocrSeen[c.text] = n
            if ((ok && n >= 2) || n >= 3) {
                if (matches.size > 1) acceptChoices(c.text, matches)
                else if (matches.size == 1) accept(c.text)
                else if (fuzzy.isNotEmpty()) acceptFuzzyChoices(c.text, fuzzy)
                else accept(c.text)
                return
            }
        }
    }

    /** 數字行正上方是不是條碼：該區域「左右方向的明暗變化」遠大於「上下方向」，且對比夠強。 */
    private fun barcodeAbove(bmp: Bitmap, r: Rect): Boolean {
        val lh = maxOf(r.height(), 8)
        val x0 = (r.left + r.width() * 0.08f).toInt().coerceIn(0, bmp.width - 2)
        val x1 = (r.right - r.width() * 0.08f).toInt().coerceIn(x0 + 2, bmp.width)
        val y1 = (r.top - lh * 0.2f).toInt().coerceAtMost(bmp.height)
        val y0 = (r.top - lh * 3.0f).toInt().coerceAtLeast(0)
        val w = x1 - x0
        val h = y1 - y0
        if (w < 16 || h < lh) return false
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, x0, y0, w, h)
        val lum = IntArray(w * h)
        for (i in px.indices) {
            val c = px[i]
            lum[i] = (((c shr 16) and 255) * 299 + ((c shr 8) and 255) * 587 + (c and 255) * 114) / 1000
        }
        var gx = 0L
        var gy = 0L
        for (y in 0 until h - 1) {
            val row = y * w
            for (x in 0 until w - 1) {
                val i = row + x
                gx += abs(lum[i + 1] - lum[i])
                gy += abs(lum[i + w] - lum[i])
            }
        }
        val n = ((w - 1) * (h - 1)).toDouble()
        val mx = gx / n
        val my = gy / n
        return mx >= 10.0 && mx >= my * 3.0
    }

    private fun gs1Ok(d: String): Boolean {
        if (d.length != 8 && d.length != 12 && d.length != 13 && d.length != 14) return false
        var sum = 0
        for (i in 0 until d.length - 1) {
            val v = d[d.length - 2 - i] - '0'
            sum += if (i % 2 == 0) v * 3 else v
        }
        return (10 - sum % 10) % 10 == d.last() - '0'
    }

    /** 在鍵盤頂部的候選列顯示 4 秒提示（比 Toast 可靠，部分手機會擋掉 Toast）。 */
    private fun notify(msg: String) {
        candBar.removeAllViews()
        candBar.addView(TextView(this).apply {
            text = msg
            textSize = 13f
            setTextColor(color(R.color.kb_error))
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(10), 0)
        }, LinearLayout.LayoutParams(-2, dimen(R.dimen.kb_candidate_height)))
        notice = true
        updateTop()
        handler.postDelayed({ notice = false; showCands() }, 4000)
    }

    /** 掃到後依開關清除或保留原內容，再貼上數字／商品名並執行輸入動作。 */
    private fun onScanned(code: String, selectedName: String? = null) {
        stopScan()
        stopDelRepeat()
        // 候選商品的變碼後綴（例如 -1／-x）是商品資料的一部分，不能在輸出前刪掉。
        // 一般相機掃描仍只接受數字條碼；候選商品的變碼後綴則完整保留。
        val fullCode = if (selectedName != null || code.contains('-')) {
            code.trim().filter { it.isDigit() || it == '-' || it.isLetter() }
        } else {
            code.filter { it.isDigit() }
        }
        var text = if (fullCodeEnabled) fullCode else fullCode.takeLast(6)
        val product = ProductDb.lookupProduct(this, code, selectedName)
        val productName = selectedName ?: product?.name
        if (outName) {
            val name = productName
            if (name != null) text = name
            else notify(
                if (ProductDb.count(this) == 0) "尚未匯入商品庫，已輸出數字"
                else "商品庫(${ProductDb.count(this)}筆)找不到 $code，已輸出數字"
            )
        }
        val emitted = if (scanClearEnabled) {
            replaceAll(text)
        } else {
            val connection = ic ?: return
            connection.commitText(text, 1)
            true
        }
        if (!emitted) return
        // 掃描輸出成功後，自動複製與實際輸出完全相同的品名或條碼。
        try {
            cm.setPrimaryClip(ClipData.newPlainText("Scanner Input", text))
        } catch (_: Exception) { }
        // 等輸入框把新內容處理完，再觸發 Enter／搜尋／送出（只觸發一次）
        handler.postDelayed({ onEnter() }, 200)
    }

    /**
     * 把輸入框的全部內容換成 [text]：一次選取全部再取代，不做大量刪除，
     * 避免部分 App（WebView、自訂輸入框）因 deleteSurroundingText 數量過大而反覆刪除內容。
     */
    private fun replaceAll(text: String): Boolean {
        val c = ic ?: return false
        c.beginBatchEdit()
        try {
            c.finishComposingText()
            var selected = false
            // 方法 1：用 ExtractedText 取得全文長度，精準選取 0..長度
            val et = try { c.getExtractedText(ExtractedTextRequest(), 0) } catch (_: Exception) { null }
            if (et?.text != null) {
                val len = et.startOffset + et.text.length
                selected = c.setSelection(0, len)
            }
            // 方法 2：用「全選」選單動作
            if (!selected) selected = c.performContextMenuAction(android.R.id.selectAll)
            if (selected) {
                c.commitText(text, 1)          // 取代選取範圍
            } else {
                // 方法 3：最後備援，用實際讀到的長度一次刪除
                val before = c.getTextBeforeCursor(100000, 0)?.length ?: 0
                val after = c.getTextAfterCursor(100000, 0)?.length ?: 0
                c.deleteSurroundingText(before, after)
                c.commitText(text, 1)
            }
        } finally {
            c.endBatchEdit()
        }
        return true
    }
}
