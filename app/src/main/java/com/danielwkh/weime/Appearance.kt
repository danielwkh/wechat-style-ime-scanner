package com.danielwkh.weime

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources

/**
 * 鍵盤外觀設定：跟隨系統、永遠淺色或永遠深色。
 * 設定沿用鍵盤的 kb SharedPreferences，讓設定頁與 InputMethodService 共用。
 */
object Appearance {
    const val FOLLOW_SYSTEM = 0
    const val LIGHT = 1
    const val DARK = 2
    private const val PREFS = "kb"
    private const val KEY = "appearanceMode"

    fun mode(context: Context): Int = context
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getInt(KEY, FOLLOW_SYSTEM)
        .coerceIn(FOLLOW_SYSTEM, DARK)

    fun save(context: Context, value: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY, value.coerceIn(FOLLOW_SYSTEM, DARK))
            .apply()
    }

    fun wrap(base: Context): Context {
        val selected = mode(base)
        val configuration = Configuration(base.resources.configuration)
        val night = when {
            selected == DARK -> Configuration.UI_MODE_NIGHT_YES
            selected == LIGHT -> Configuration.UI_MODE_NIGHT_NO
            (Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES -> Configuration.UI_MODE_NIGHT_YES
            else -> Configuration.UI_MODE_NIGHT_NO
        }
        configuration.uiMode = (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
        return base.createConfigurationContext(configuration)
    }

    fun label(value: Int): String = when (value) {
        LIGHT -> "永遠淺色"
        DARK -> "永遠深色"
        else -> "跟隨系統"
    }

    /** 回傳目前真正使用的色彩資源分支：0＝淺色，1＝深色。 */
    fun effectiveNight(context: Context): Int {
        return when (mode(context)) {
            DARK -> 1
            LIGHT -> 0
            else -> if ((Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES) 1 else 0
        }
    }
}
