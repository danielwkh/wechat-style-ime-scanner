package com.danielwkh.weime

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat

class SettingsActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var updateBtn: Button
    private var newer: Updater.Release? = null
    private lateinit var dbStatus: TextView
    private lateinit var asrStatus: TextView
    private lateinit var asrBtn: Button
    private var asrBusy = false
    private lateinit var punctStatus: TextView
    private lateinit var punctBtn: Button
    private var punctBusy = false

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Appearance.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "設定"
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(48), dp(24), dp(24))
        }
        val kbPrefs = getSharedPreferences("kb", MODE_PRIVATE)
        fun styleChoiceButton(button: TextView, label: String, selected: Boolean) {
            button.text = if (selected) "✓ $label" else label
            button.contentDescription = if (selected) "$label，已選取" else label
            button.setTextColor(ContextCompat.getColor(this, if (selected) R.color.kb_text_on_accent else R.color.kb_text_primary))
            val fill = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(ContextCompat.getColor(this@SettingsActivity, if (selected) R.color.kb_accent else R.color.kb_key_bg_special))
            }
            val ripple = ContextCompat.getColor(this, if (selected) R.color.kb_accent_pressed else R.color.kb_key_bg_pressed)
            button.background = RippleDrawable(ColorStateList.valueOf(ripple), fill, null)
        }
        fun addSectionHeader(icon: String, title: String, subtitle: String) {
            val header = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(ContextCompat.getColor(this@SettingsActivity, R.color.kb_popup_bg))
                }
            }
            header.addView(TextView(this).apply {
                text = icon
                textSize = 21f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.kb_text_on_accent))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(ContextCompat.getColor(this@SettingsActivity, R.color.kb_accent))
                }
            }, LinearLayout.LayoutParams(dp(40), dp(40)))
            val labels = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
            }
            labels.addView(TextView(this).apply {
                text = title
                textSize = 18f
                setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.kb_text_primary))
            })
            labels.addView(TextView(this).apply {
                text = subtitle
                textSize = 12f
                setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.kb_text_secondary))
                setPadding(0, dp(3), 0, 0)
            })
            header.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
            col.addView(header, LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = dp(12)
                bottomMargin = dp(6)
            })
        }
        fun addSubheading(icon: String, title: String) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(16), 0, dp(8))
            }
            row.addView(TextView(this).apply {
                text = icon
                textSize = 17f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.kb_accent))
            }, LinearLayout.LayoutParams(dp(28), dp(28)))
            row.addView(TextView(this).apply {
                text = title
                textSize = 16f
                setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.kb_text_primary))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            col.addView(row)
        }
        addSectionHeader("⌨", "中文輸入法", "選擇可用的拼音、速成、倉頡及筆劃鍵盤")
        addSubheading("◐", "鍵盤外觀")
        val appearanceRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val appearanceButtons = mutableListOf<TextView>()
        val appearanceOptions = listOf(
            Appearance.FOLLOW_SYSTEM to "跟隨系統",
            Appearance.LIGHT to "淺色",
            Appearance.DARK to "深色"
        )
        fun refreshAppearance() {
            val selected = Appearance.mode(this)
            appearanceOptions.forEachIndexed { index, (value, _) ->
                val button = appearanceButtons[index]
                val on = selected == value
                styleChoiceButton(button, appearanceOptions[index].second, on)
            }
        }
        appearanceOptions.forEach { (value, label) ->
            val button = TextView(this).apply {
                text = label
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(12), dp(8), dp(12))
                setOnClickListener {
                    Appearance.save(this@SettingsActivity, value)
                    recreate()
                }
            }
            appearanceButtons += button
            appearanceRow.addView(button, LinearLayout.LayoutParams(0, -2, 1f).apply {
                setMargins(dp(3), 0, dp(3), 0)
            })
        }
        col.addView(appearanceRow)
        col.addView(TextView(this).apply {
            text = "跟隨系統會依手機的淺色／深色模式切換；選擇後會立即套用到設定頁，鍵盤下次開啟時套用。"
            textSize = 12f
            setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.kb_text_secondary))
            setPadding(0, dp(6), 0, 0)
        })
        refreshAppearance()
        val schemeNames = listOf("拼音", "速成", "倉頡（五代）", "筆劃（橫豎撇點折）")
        val schemeBits = kbPrefs.getInt("schemes2", kbPrefs.getInt("schemes", 7) or 8)
        for (i in 0..3) {
            col.addView(android.widget.CheckBox(this).apply {
                text = schemeNames[i]
                textSize = 16f
                setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.kb_text_primary))
                isChecked = schemeBits and (1 shl i) != 0
                minHeight = dp(48)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(8), dp(8), dp(8))
                buttonTintList = ColorStateList(
                    arrayOf(
                        intArrayOf(android.R.attr.state_checked),
                        intArrayOf()
                    ),
                    intArrayOf(
                        ContextCompat.getColor(this@SettingsActivity, R.color.kb_accent),
                        ContextCompat.getColor(this@SettingsActivity, R.color.kb_text_secondary)
                    )
                )
                background = RippleDrawable(
                    ColorStateList.valueOf(ContextCompat.getColor(this@SettingsActivity, R.color.kb_key_bg_pressed)),
                    null,
                    null
                )
                setOnCheckedChangeListener { _, on ->
                    val cur = kbPrefs.getInt("schemes2", kbPrefs.getInt("schemes", 7) or 8)
                    kbPrefs.edit()
                        .putInt("schemes2", if (on) cur or (1 shl i) else cur and (1 shl i).inv())
                        .apply()
                }
            })
        }
        col.addView(TextView(this).apply {
            text = "速成／倉頡／筆劃的碼表來自 Rime（rime-cangjie、rime-stroke、rime-essay，LGPL），編譯時自動下載。"
            textSize = 13f
            setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.kb_text_secondary))
            setPadding(0, dp(8), 0, dp(48))
        })
        addSectionHeader("▦", "商品庫", "匯入及管理掃描時使用的商品資料")
        dbStatus = TextView(this).apply {
            textSize = 15f
            setPadding(0, dp(16), 0, dp(8))
            text = "商品庫：${ProductDb.count(this@SettingsActivity)} 筆（匯入會補全：相同的略過、沒有的新增）"
        }
        col.addView(dbStatus)
        val syncBtn = Button(this).apply {
            text = "⇩  同步商品庫"
            // 收埋：未啟用過就唔顯示，長按商品庫狀態行先出現
            visibility = if (kbPrefs.getLong("lastCloudSync", 0L) > 0L) android.view.View.VISIBLE else android.view.View.GONE
        }
        col.addView(syncBtn)
        dbStatus.setOnLongClickListener {
            syncBtn.visibility = android.view.View.VISIBLE
            true
        }
        fun runCloudSync() {
            syncBtn.isEnabled = false
            dbStatus.text = "同步商品庫中…"
            Thread {
                try {
                    val r = ProductDb.syncCloud(this) { msg -> runOnUiThread { dbStatus.text = msg } }
                    kbPrefs.edit().putLong("lastCloudSync", System.currentTimeMillis())
                        .putBoolean("outName", true).apply()
                    runOnUiThread {
                        syncBtn.isEnabled = true
                        dbStatus.text = "商品庫已同步：共 ${r.count} 筆（新增 ${r.added}、更新 ${r.updated}、相同略過 ${r.skipped}）"
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        syncBtn.isEnabled = true
                        dbStatus.text = "同步失敗：${e.message}（原有商品庫冇變）"
                    }
                }
            }.start()
        }
        syncBtn.setOnClickListener { runCloudSync() }
        // 自動同步要親手撳過一次先啟用（lastCloudSync > 0），
        // 之後超過一日冇同步，開設定頁自動同步；未撳過永遠唔自動。
        val lastSync = kbPrefs.getLong("lastCloudSync", 0L)
        if (lastSync > 0L && System.currentTimeMillis() - lastSync > 24L * 60 * 60 * 1000) {
            runCloudSync()
        }
        col.addView(Button(this).apply {
            text = "⇩  匯入商品庫（XLSX）"
            setOnClickListener {
                startActivityForResult(
                    Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),
                    1001
                )
            }
        })
        addSectionHeader("◉", "離線語音輸入", "粵語、普通話及英文，下載模型後可完全離線使用")
        asrStatus = TextView(this).apply {
            textSize = 15f
            setPadding(0, dp(16), 0, dp(8))
        }
        col.addView(asrStatus)
        asrBtn = Button(this).apply { setOnClickListener { onAsrClick() } }
        col.addView(asrBtn)

        punctStatus = TextView(this).apply {
            textSize = 15f
            setPadding(0, dp(16), 0, dp(8))
        }
        col.addView(punctStatus)
        punctBtn = Button(this).apply { setOnClickListener { onPunctClick() } }
        col.addView(punctBtn)

        fun addVoiceChoiceGroup(title: String, key: String, defaultValue: Int, options: List<Pair<String, Int>>) {
            addSubheading("◷", title)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val buttons = mutableListOf<TextView>()
            fun refresh() {
                val selected = kbPrefs.getInt(key, defaultValue)
                options.forEachIndexed { index, (label, value) ->
                    val button = buttons[index]
                    val on = selected == value
                    styleChoiceButton(button, label, on)
                }
            }
            options.forEach { (label, value) ->
                val button = TextView(this).apply {
                    text = label
                    textSize = 14f
                    gravity = Gravity.CENTER
                    setPadding(dp(8), dp(12), dp(8), dp(12))
                    setOnClickListener {
                        kbPrefs.edit().putInt(key, value).apply()
                        refresh()
                    }
                }
                buttons += button
                row.addView(button, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    setMargins(dp(3), 0, dp(3), 0)
                })
            }
            col.addView(row)
            col.addView(TextView(this).apply {
                text = "停頓時間越長，錄音越不容易被打斷，但也越容易收進背景噪音。"
                textSize = 12f
                setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.kb_text_secondary))
                setPadding(0, dp(6), 0, 0)
            })
            refresh()
        }

        addVoiceChoiceGroup(
            "停頓多久自動結束", "vadPauseMs", 3000,
            listOf("2 秒" to 2000, "3 秒" to 3000, "5 秒" to 5000, "不自動" to 0)
        )
        addVoiceChoiceGroup(
            "最長錄音時間", "vadMaxMs", 120000,
            listOf("60 秒" to 60000, "120 秒" to 120000, "180 秒" to 180000)
        )

        addSubheading("123", "語音辨識格式")
        fun addVoiceToggle(label: String, key: String, defaultValue: Boolean, description: String) {
            col.addView(android.widget.CheckBox(this).apply {
                text = label
                textSize = 16f
                setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.kb_text_primary))
                isChecked = kbPrefs.getBoolean(key, defaultValue)
                minHeight = dp(48)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(8), dp(8), dp(8))
                buttonTintList = ColorStateList(
                    arrayOf(
                        intArrayOf(android.R.attr.state_checked),
                        intArrayOf()
                    ),
                    intArrayOf(
                        ContextCompat.getColor(this@SettingsActivity, R.color.kb_accent),
                        ContextCompat.getColor(this@SettingsActivity, R.color.kb_text_secondary)
                    )
                )
                background = RippleDrawable(
                    ColorStateList.valueOf(ContextCompat.getColor(this@SettingsActivity, R.color.kb_key_bg_pressed)),
                    null,
                    null
                )
                setOnCheckedChangeListener { _, on -> kbPrefs.edit().putBoolean(key, on).apply() }
            })
            col.addView(TextView(this).apply {
                text = description
                textSize = 12f
                setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.kb_text_secondary))
                setPadding(dp(8), 0, dp(8), dp(4))
            })
        }
        addVoiceToggle(
            "中文數字轉阿拉伯數字",
            VoiceTextNormalizer.NUMBER_MODE_KEY,
            true,
            "例如「一二三」、「洞幺六」會轉成 123、016；一般混合句會保留原文。"
        )
        addVoiceToggle(
            "語音標點別名替換",
            VoiceTextNormalizer.PUNCTUATION_MODE_KEY,
            true,
            "例如「逗號」、「句號」、「問號」、「換行」會轉成對應符號。"
        )
        addVoiceToggle(
            "英文大小寫及全半形統一",
            VoiceTextNormalizer.ENGLISH_MODE_KEY,
            true,
            "例如「ＡＢＣ」會轉成 ABC；「A B C」會合併為 ABC，原有大小寫會保留。"
        )
        col.addView(TextView(this).apply {
            text = "英文自訂替換（每行一筆：語音詞=標準文字）"
            textSize = 13f
            setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.kb_text_secondary))
            setPadding(dp(8), dp(8), dp(8), dp(4))
        })
        val customEnglish = EditText(this).apply {
            setText(kbPrefs.getString(VoiceTextNormalizer.CUSTOM_ENGLISH_KEY, ""))
            hint = "double you tee eff=wtf\nbee tee double you=btw"
            textSize = 15f
            minLines = 2
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.kb_text_primary))
            setHintTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.kb_text_secondary))
            background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(ContextCompat.getColor(this@SettingsActivity, R.color.kb_key_bg_special))
                setStroke(dp(1), ContextCompat.getColor(this@SettingsActivity, R.color.kb_key_bg_pressed))
            }
            setOnFocusChangeListener { _, hasFocus ->
                if (!hasFocus) kbPrefs.edit()
                    .putString(VoiceTextNormalizer.CUSTOM_ENGLISH_KEY, text.toString())
                    .apply()
            }
        }
        col.addView(customEnglish, LinearLayout.LayoutParams(-1, dp(88)).apply {
            setMargins(dp(8), 0, dp(8), dp(8))
        })
        addVoiceToggle(
            "貨幣格式轉換",
            VoiceTextNormalizer.CURRENCY_MODE_KEY,
            true,
            "例如「一百二十元」會轉成 120元；「港幣一百元」會轉成 HK$100。"
        )
        addVoiceToggle(
            "百分比格式轉換",
            VoiceTextNormalizer.PERCENT_MODE_KEY,
            true,
            "例如「百分之三點五」或「三點五百分比」會轉成 3.5%。"
        )
        col.addView(TextView(this).apply {
            text = "自訂標點別名（每行一筆：別名=符號；例如 破折號=——）"
            textSize = 13f
            setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.kb_text_secondary))
            setPadding(dp(8), dp(8), dp(8), dp(4))
        })
        val customPunctuation = EditText(this).apply {
            setText(kbPrefs.getString(VoiceTextNormalizer.CUSTOM_PUNCTUATION_KEY, ""))
            hint = "破折號=——\n星號=*"
            textSize = 15f
            minLines = 2
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.kb_text_primary))
            setHintTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.kb_text_secondary))
            background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(ContextCompat.getColor(this@SettingsActivity, R.color.kb_key_bg_special))
                setStroke(dp(1), ContextCompat.getColor(this@SettingsActivity, R.color.kb_key_bg_pressed))
            }
            setOnFocusChangeListener { _, hasFocus ->
                if (!hasFocus) kbPrefs.edit()
                    .putString(VoiceTextNormalizer.CUSTOM_PUNCTUATION_KEY, text.toString())
                    .apply()
            }
        }
        col.addView(customPunctuation, LinearLayout.LayoutParams(-1, dp(88)).apply {
            setMargins(dp(8), 0, dp(8), dp(8))
        })

        col.addView(Button(this).apply {
            text = "◉  授權麥克風"
            setOnClickListener {
                startActivity(Intent(this@SettingsActivity, PermActivity::class.java).putExtra("perm", "mic"))
            }
        })
        col.addView(Button(this).apply {
            text = "⌫  刪除語音模型（釋放空間）"
            setOnClickListener {
                if (!asrBusy) { Asr.delete(this@SettingsActivity); refreshAsr() }
            }
        })
        refreshAsr()
        refreshPunct()
        addSectionHeader("↻", "版本更新", "檢查並安裝最新版本的 APK")
        status = TextView(this).apply {
            textSize = 16f
            setPadding(0, dp(16), 0, dp(16))
            text = "目前版本 ${Updater.currentVersion(this@SettingsActivity)}"
        }
        col.addView(status)
        updateBtn = Button(this).apply {
            text = "↻  檢查更新"
            setOnClickListener { onUpdateClick() }
        }
        col.addView(updateBtn)
        setContentView(ScrollView(this).apply { addView(col) })
        checkUpdate()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 1001 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        dbStatus.text = "匯入中…"
        Thread {
            try {
                val r = ProductDb.import(this, uri)
                getSharedPreferences("kb", MODE_PRIVATE).edit().putBoolean("outName", true).apply()
                runOnUiThread {
                    dbStatus.text = "商品庫：共 ${r.count} 筆（新增 ${r.added}、更新名稱 ${r.updated}、相同略過 ${r.skipped}）\n名稱欄＝${r.nameLabel}；條碼欄＝${r.codeLabels}\n掃描輸出已切換為商品名稱。"
                }
            } catch (e: Exception) {
                runOnUiThread { dbStatus.text = "匯入失敗：${e.message}" }
            }
        }.start()
    }

    private fun refreshAsr() {
        if (asrBusy) return
        if (Asr.installed(this)) {
            asrStatus.text = "語音模型：已安裝（${Asr.sizeMb(this)} MB），完全離線。鍵盤 🎤 → 選「粵語／普通話／自動」說話。"
            asrBtn.text = "⇩  重新下載語音模型"
        } else {
            asrStatus.text = "語音模型：尚未下載（約 166MB，建議用 Wi-Fi，下載一次後完全離線）"
            asrBtn.text = "⇩  下載語音模型"
        }
        asrBtn.isEnabled = true
    }

    private fun onAsrClick() {
        if (asrBusy) {              // 下載中再按＝取消
            Asr.cancel = true
            return
        }
        asrBusy = true
        asrBtn.text = "×  取消下載"
        asrStatus.text = "下載中… 0%"
        Thread {
            try {
                Asr.download(this) { p -> runOnUiThread { asrStatus.text = "下載並解壓中… $p%" } }
                runOnUiThread { asrBusy = false; refreshAsr() }
            } catch (e: Exception) {
                runOnUiThread {
                    asrBusy = false
                    refreshAsr()
                    asrStatus.text = "下載失敗：${e.message}"
                }
            }
        }.start()
    }

    private fun refreshPunct() {
        if (punctBusy) return
        if (Asr.punctInstalled(this)) {
            punctStatus.text = "自動標點：已安裝（" + Asr.punctSizeMb(this) + " MB）。語音輸入會自動加入逗號、句號，完全離線。"
            punctBtn.text = "⌫  刪除自動標點模型"
            punctBtn.isEnabled = true
        } else {
            punctStatus.text = "自動標點：尚未下載（約 65 MB）。安裝後語音輸入會自動加逗號、句號，不用自己說標點。"
            punctBtn.text = "⇩  下載自動標點模型"
            punctBtn.isEnabled = !punctBusy
        }
    }

    private fun onPunctClick() {
        if (punctBusy) {
            Asr.cancel = true
            return
        }
        if (Asr.punctInstalled(this)) {
            Asr.deletePunct(this)
            refreshPunct()
            return
        }
        punctBusy = true
        punctBtn.text = "×  取消下載"
        punctBtn.isEnabled = true
        punctStatus.text = "下載中… 0%"
        Thread {
            try {
                Asr.downloadPunct(this) { p -> runOnUiThread { punctStatus.text = "下載並解壓中… " + p + "%" } }
                runOnUiThread { punctBusy = false; refreshPunct() }
            } catch (e: Exception) {
                runOnUiThread {
                    punctBusy = false
                    refreshPunct()
                    punctStatus.text = "下載失敗：" + e.message
                }
            }
        }.start()
    }

    private fun onUpdateClick() {
        val r = newer
        if (r == null) checkUpdate() else startDownload(r)
    }

    private fun checkUpdate() {
        val cur = Updater.currentVersion(this)
        status.text = "目前版本 $cur，檢查更新中…"
        Thread {
            try {
                val r = Updater.fetchLatest()
                runOnUiThread {
                    if (Updater.isNewer(r.tag, cur)) {
                        newer = r
                        status.text = "發現新版本 ${r.tag}（目前 $cur）"
                        updateBtn.text = "⇩  下載並安裝"
                    } else {
                        newer = null
                        status.text = "已是最新版本（$cur）"
                        updateBtn.text = "↻  檢查更新"
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { status.text = "目前版本 $cur。檢查更新失敗：${e.message}" }
            }
        }.start()
    }

    private fun startDownload(r: Updater.Release) {
        if (!packageManager.canRequestPackageInstalls()) {
            status.text = "請先允許本 App 安裝應用程式，返回後再按一次「下載並安裝」"
            startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
            )
            return
        }
        updateBtn.isEnabled = false
        Thread {
            try {
                val f = Updater.download(this, r.apkUrl) { p ->
                    runOnUiThread { status.text = "下載中… $p%" }
                }
                runOnUiThread {
                    status.text = "下載完成，請在彈出畫面按「安裝」"
                    updateBtn.isEnabled = true
                    Updater.install(this, f)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "下載失敗：${e.message}"
                    updateBtn.isEnabled = true
                }
            }
        }.start()
    }
}
