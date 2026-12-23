package com.forbidad4tieba.hook.config

import com.forbidad4tieba.hook.symbol.model.HookFeatureKey

/** Aggregates domain declarations. No reflection, preference IO or callback use. */
internal object SettingsCatalog {
    val preferences: List<Preference<*>> = listOf(
        FirstInstallWarningState.preferences,
        RemoteEnvironmentState.preferences,
        BottomTabLiquidGlassPreferences.preferences,
        AdPreferences.preferences,
        TabPreferences.preferences,
        ExtensionPreferences.preferences,
        LzlStylePreferences.preferences,
        NativeOfflineReaderPreferences.preferences,
        FreeCopyPreferences.preferences,
        ImageMediaPreferences.preferences,
        ReplyPreferences.preferences,
        AccountPreferences.preferences,
        PerformancePreferences.preferences,
        PostFilterPreferences.preferences,
        CommentFilterPreferences.preferences,
    ).flatten() + SimpleToggle.entries.map { it.preference }
    private val byKey = preferences.associateBy { it.key }

    val backupPreferences: List<Preference<*>> = preferences.filter { preference ->
        when (preference.use) {
            PreferenceUse.SWITCH, PreferenceUse.FORM, PreferenceUse.LOCAL_CONFIRMATION -> true
            PreferenceUse.AUTOMATIC, PreferenceUse.LEGACY, PreferenceUse.MODULE_STATE -> false
        }
    }

    fun capabilityFor(key: String): String? {
        val setting = byKey[key]
        if (setting != null) return setting.capabilityKey
        // Callers can also ask about host capabilities that have no persisted preference.
        return key.takeIf { it in HookFeatureKey.orderedKeys }
    }
}
