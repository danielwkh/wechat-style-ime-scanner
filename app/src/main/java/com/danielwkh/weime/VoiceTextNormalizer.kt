package com.danielwkh.weime

import android.content.Context

/** 依使用者設定套用語音數字與標點正規化。 */
object VoiceTextNormalizer {
    private const val PREFS = "kb"
    const val NUMBER_MODE_KEY = "voiceNumberMode"
    const val PUNCTUATION_MODE_KEY = "voicePunctuationMode"
    const val CUSTOM_PUNCTUATION_KEY = "voiceCustomPunctuation"
    const val CURRENCY_MODE_KEY = "voiceCurrencyMode"
    const val PERCENT_MODE_KEY = "voicePercentMode"
    const val ENGLISH_MODE_KEY = "voiceEnglishMode"
    const val CUSTOM_ENGLISH_KEY = "voiceCustomEnglish"

    fun normalize(context: Context, text: String): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        var result = text
        if (prefs.getBoolean(PUNCTUATION_MODE_KEY, true)) {
            result = VoicePunctuationNormalizer.normalize(
                result,
                VoicePunctuationNormalizer.parseCustomAliases(
                    prefs.getString(CUSTOM_PUNCTUATION_KEY, null)
                )
            )
        }
        if (prefs.getBoolean(ENGLISH_MODE_KEY, true)) {
            result = VoiceEnglishNormalizer.normalize(
                result,
                VoiceEnglishNormalizer.parseCustomReplacements(
                    prefs.getString(CUSTOM_ENGLISH_KEY, null)
                )
            )
        }
        if (prefs.getBoolean(NUMBER_MODE_KEY, true)) {
            result = VoiceDateNormalizer.normalize(result)
                ?: VoicePhoneNormalizer.normalize(result)
                ?: VoiceTimeNormalizer.normalize(result)
                ?: VoiceNumberNormalizer.normalize(result)
        }
        if (prefs.getBoolean(CURRENCY_MODE_KEY, true)) {
            result = VoiceCurrencyNormalizer.normalize(result) ?: result
        }
        if (prefs.getBoolean(PERCENT_MODE_KEY, true)) {
            result = VoicePercentNormalizer.normalize(result) ?: result
        }
        return result
    }
}
