package com.forbidad4tieba.hook.config

import android.content.SharedPreferences

object NativeOfflineReaderPreferences {
    const val KEY_FONT_SCALE_PERCENT = "native_offline_reader_font_percent"

    const val MIN_FONT_SCALE_PERCENT = 85
    const val MAX_FONT_SCALE_PERCENT = 150
    const val DEFAULT_FONT_SCALE_PERCENT = 100

    val fontSizes: IntRange = MIN_FONT_SCALE_PERCENT..MAX_FONT_SCALE_PERCENT

    internal val FONT_SCALE_PERCENT = IntPreference(
        KEY_FONT_SCALE_PERCENT,
        DEFAULT_FONT_SCALE_PERCENT,
        PreferenceUse.FORM,
    )

    internal val preferences: List<Preference<*>> = listOf(FONT_SCALE_PERCENT)

    internal fun normalizeFontScalePercent(raw: Int): Int =
        raw.coerceIn(MIN_FONT_SCALE_PERCENT, MAX_FONT_SCALE_PERCENT)

    internal fun readFontScalePercent(values: SettingsValues): Int =
        normalizeFontScalePercent(FONT_SCALE_PERCENT.read(values))

    internal fun readFontScalePercent(prefs: SharedPreferences): Int =
        normalizeFontScalePercent(FONT_SCALE_PERCENT.read(prefs))

    internal fun writeFontScalePercent(prefs: SharedPreferences, percent: Int): Boolean {
        require(percent in fontSizes)
        val current = readFontScalePercent(prefs)
        if (current == percent && (percent == DEFAULT_FONT_SCALE_PERCENT || prefs.contains(KEY_FONT_SCALE_PERCENT))) {
            return true
        }
        return prefs.edit().putInt(KEY_FONT_SCALE_PERCENT, percent).commit()
    }
}
