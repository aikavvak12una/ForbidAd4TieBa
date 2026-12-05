package com.forbidad4tieba.hook.config

import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.LzlStyleExperiment
import com.forbidad4tieba.hook.ui.UiText

enum class LzlStyle(val storedValue: Int, val experiment: LzlStyleExperiment) {
    NEW(0, LzlStyleExperiment.C),
    OLD(1, LzlStyleExperiment.D),
}

object LzlStylePreferences {
    const val KEY_ENABLED = "enable_lzl_style"
    const val KEY_STYLE = "lzl_style"
    const val KEY_DEFAULT_EARLIEST = "default_lzl_earliest"

    internal val ENABLED = BooleanPreference(
        KEY_ENABLED, false, PreferenceUse.SWITCH, HookFeatureKey.LZL_STYLE,
        SwitchPresentation(UiText.Settings.LZL_STYLE_TITLE, UiText.Settings.LZL_STYLE_DESC),
    )
    internal val STYLE = IntPreference(KEY_STYLE, LzlStyle.NEW.storedValue, PreferenceUse.FORM)
    internal val DEFAULT_EARLIEST = BooleanPreference(
        KEY_DEFAULT_EARLIEST, false, PreferenceUse.SWITCH, HookFeatureKey.DEFAULT_LZL_EARLIEST,
        SwitchPresentation(UiText.Settings.DEFAULT_LZL_EARLIEST_LABEL, UiText.Settings.DEFAULT_LZL_EARLIEST_DESC),
    )
    internal val preferences: List<Preference<*>> = listOf(ENABLED, STYLE, DEFAULT_EARLIEST)

    internal fun readStyle(values: SettingsValues): LzlStyle {
        val value = STYLE.read(values)
        return LzlStyle.entries.singleOrNull { it.storedValue == value } ?: LzlStyle.NEW
    }
}
