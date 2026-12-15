package com.forbidad4tieba.hook.config

import android.content.SharedPreferences

internal object BackupPreferences {
    private val declarations = SettingsCatalog.backupPreferences.associateBy { it.key }

    fun collect(values: SettingsValues): Map<String, Any?> = declarations.filterValues {
        it.use != PreferenceUse.LOCAL_CONFIRMATION && (it !is StringPreference || it.exportSafe)
    }.mapValuesTo(LinkedHashMap()) { (key, entry) ->
        if (values.contains(key)) entry.read(values) else null
    }.apply {
        this[TabPreferences.HOME_TOP_TAB_DISABLED_KEYS.key] = TabPreferences.backupHomeTopTabDisabledKeys(values)
    }

    fun recognize(keys: Sequence<String>, read: (String) -> Any?): Map<String, Any?> = buildMap {
        for (key in keys) {
            val entry = declarations[key] ?: continue
            val value = read(key)
            require(value == null || when (entry) {
                is BooleanPreference -> value is Boolean
                is IntPreference -> value is Int
                is StringPreference -> value is String
            }) { "Invalid backup preference type" }
            put(key, value)
        }
        require(isNotEmpty()) { "No recognized settings" }
        removeDerivedThresholds(this)
    }

    fun prepareReplace(
        prefs: SharedPreferences,
        values: Map<String, Any?>,
    ): Pair<SharedPreferences.Editor, SharedPreferences.Editor> {
        require(declarations.keys.containsAll(values.keys)) { "Unsupported backup preference" }
        val stored = prefs.all
        val replacement = values.toMutableMap()
        reconcilePartialModelScoreRestore(replacement, UserSettings(stored))
        val commentLevel = CommentFilterPreferences.LEVEL_ENABLE
        if (CommentFilterPreferences.KEY_ENABLE in replacement && commentLevel.key !in replacement) {
            replacement[commentLevel.key] = replacement[CommentFilterPreferences.KEY_ENABLE]
        }
        if (commentLevel.key in replacement && replacement[commentLevel.key] == null) {
            replacement[commentLevel.key] = commentLevel.defaultValue
        }
        // Older backups used the UI key for both controls. Record the performance choice
        // before initialization so an explicit reset to its new default also survives restore.
        val performanceFloor = PerformancePreferences.DISABLE_PB_FLOOR_DECORATIONS
        val uiFloorKey = ExtensionPreferences.KEY_DISABLE_PB_FLOOR_DECORATIONS
        if (performanceFloor.key !in replacement && uiFloorKey in replacement) {
            replacement[performanceFloor.key] = replacement[uiFloorKey] ?: performanceFloor.defaultValue
        } else if (performanceFloor.key in replacement && replacement[performanceFloor.key] == null) {
            replacement[performanceFloor.key] = performanceFloor.defaultValue
        }
        val keys = replacement.keys.toMutableSet()
        if (TabPreferences.HOME_TOP_TAB_DISABLED_KEYS.key in values) {
            TabPreferences.legacyHomeTopTabPreferences().mapTo(keys) { it.key }
        }
        if (BottomTabLiquidGlassPreferences.ENABLED in values) {
            BottomTabLiquidGlassPreferences.legacyEnablementPreferences().mapTo(keys) { it.key }
        }
        return edit(prefs.edit(), keys, replacement) to edit(prefs.edit(), keys, stored)
    }

    private fun reconcilePartialModelScoreRestore(settings: MutableMap<String, Any?>, stored: SettingsValues) {
        val thresholds = PostFilterPreferences.FILTER_POST_MODEL_SCORE_THRESHOLDS
        val percentiles = PostFilterPreferences.FILTER_POST_MODEL_SCORE_AUTO_PERCENTILES
        val replacesThresholds = thresholds.key in settings
        val replacesPercentiles = percentiles.key in settings
        if (replacesThresholds == replacesPercentiles) return

        val localPercentiles = percentiles.read(stored)
        if (replacesThresholds) {
            settings[thresholds.key] = ModelScoreSettings.backupManualThresholds(
                settings[thresholds.key] as String?, localPercentiles,
            )
        } else {
            val oldRules = ModelScoreSettings.parseModelScoreAutoPercentiles(localPercentiles)
            val newRules = ModelScoreSettings.parseModelScoreAutoPercentiles(settings[percentiles.key] as String?)
            val changedKeys = (oldRules.keys + newRules.keys).filterTo(HashSet()) { oldRules[it] != newRules[it] }
            val localThresholds = thresholds.read(stored)
            val remaining = ModelScoreSettings.withoutThresholds(localThresholds, changedKeys)
            if (remaining != localThresholds) settings[thresholds.key] = remaining
        }
    }

    private fun edit(
        prefs: SharedPreferences.Editor,
        keys: Set<String>,
        values: Map<String, *>,
    ): SharedPreferences.Editor {
        for (key in keys) {
            when (val value = values[key]) {
                is Boolean -> prefs.putBoolean(key, value)
                is Int -> prefs.putInt(key, value)
                is String -> prefs.putString(key, value)
                null -> prefs.remove(key)
                else -> error("Invalid stored preference type")
            }
        }
        return prefs
    }

    private fun removeDerivedThresholds(settings: MutableMap<String, Any?>) {
        val thresholdKey = PostFilterPreferences.FILTER_POST_MODEL_SCORE_THRESHOLDS.key
        if (thresholdKey !in settings) return
        settings[thresholdKey] = ModelScoreSettings.backupManualThresholds(
            settings[thresholdKey] as String?,
            settings[PostFilterPreferences.FILTER_POST_MODEL_SCORE_AUTO_PERCENTILES.key] as String?,
        )
    }
}
