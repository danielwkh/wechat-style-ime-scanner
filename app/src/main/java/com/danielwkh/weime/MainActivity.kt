package com.danielwkh.weime

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
        }
        col.addView(TextView(this).apply {
            text = "1. 按「啟用輸入法」並打開開關\n2. 按「切換輸入法」選擇本輸入法\n3. 按「授權相機」一次；之後鍵盤的「掃描」會在鍵盤範圍內開相機，掃到後自動清除輸入框、貼上並按 Enter\n\n鍵盤頂部工具欄：📋剪貼板、繁／简切換、😀表情、🎤語音、⚙設定"
            textSize = 18f
        })
        col.addView(Button(this).apply {
            text = "啟用輸入法"
            setOnClickListener { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        })
        col.addView(Button(this).apply {
            text = "切換輸入法"
            setOnClickListener {
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
            }
        })
        col.addView(Button(this).apply {
            text = "授權相機"
            setOnClickListener { startActivity(Intent(this@MainActivity, PermActivity::class.java)) }
        })
        col.addView(Button(this).apply {
            text = "設定（匯入商品庫）"
            setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
        })

        // 檢查更新放第一頁：開 App 自動檢查，有新版直接喺度下載安裝。
        val updateStatus = TextView(this).apply {
            text = "目前版本 v${Updater.currentVersion(this@MainActivity)}"
            textSize = 16f
            setPadding(0, 48, 0, 12)
        }
        col.addView(updateStatus)
        var pendingRelease: Updater.Release? = null
        var busy = false
        val updateButton = Button(this).apply { text = "檢查更新" }
        fun checkUpdate(manual: Boolean) {
            if (busy) return
            busy = true
            updateButton.isEnabled = false
            updateStatus.text = "檢查更新中…"
            Thread {
                try {
                    val release = Updater.fetchLatest()
                    val current = Updater.currentVersion(this@MainActivity)
                    runOnUiThread {
                        if (isFinishing) return@runOnUiThread
                        busy = false
                        updateButton.isEnabled = true
                        if (Updater.isNewer(release.tag, current)) {
                            pendingRelease = release
                            updateStatus.text = "有新版本 ${release.tag}（目前 v$current）"
                            updateButton.text = "下載並安裝 ${release.tag}"
                        } else {
                            pendingRelease = null
                            updateStatus.text = "已是最新版本 v$current"
                            updateButton.text = "檢查更新"
                        }
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        if (isFinishing) return@runOnUiThread
                        busy = false
                        updateButton.isEnabled = true
                        updateStatus.text = if (manual) "檢查更新失敗：${e.message}" else "目前版本 v${Updater.currentVersion(this@MainActivity)}"
                    }
                }
            }.start()
        }
        updateButton.setOnClickListener {
            val release = pendingRelease
            if (release == null) {
                checkUpdate(manual = true)
            } else if (!busy) {
                busy = true
                updateButton.isEnabled = false
                updateStatus.text = "下載 ${release.tag} 中… 0%"
                Thread {
                    try {
                        val apk = Updater.download(this@MainActivity, release.apkUrl) { percent ->
                            runOnUiThread {
                                if (!isFinishing) updateStatus.text = "下載 ${release.tag} 中… $percent%"
                            }
                        }
                        runOnUiThread {
                            if (isFinishing) return@runOnUiThread
                            busy = false
                            updateButton.isEnabled = true
                            updateStatus.text = "下載完成，開啟安裝程式…"
                            Updater.install(this@MainActivity, apk)
                        }
                    } catch (e: Exception) {
                        runOnUiThread {
                            if (isFinishing) return@runOnUiThread
                            busy = false
                            updateButton.isEnabled = true
                            updateStatus.text = "下載失敗：${e.message}"
                        }
                    }
                }.start()
            }
        }
        col.addView(updateButton)
        setContentView(col)
        checkUpdate(manual = false)
    }
}
