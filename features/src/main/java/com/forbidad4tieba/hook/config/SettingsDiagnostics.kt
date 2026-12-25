package com.forbidad4tieba.hook.config

import com.forbidad4tieba.hook.config.PerformancePreferences.KEY_ENABLE_PERFORMANCE_OPTIMIZATION

object SettingsDiagnostics {
    fun formatPerformanceStatusLines(settings: SettingsSnapshot = ConfigManager.snapshot()): List<String> {
        val currentPrefs = ConfigManager.currentValues()

        fun configured(setting: BooleanPreference, absentDefault: Boolean = setting.defaultValue): Boolean {
            val p = currentPrefs ?: return absentDefault
            return if (p.contains(setting.key)) setting.read(p) else absentDefault
        }

        fun onOff(value: Boolean): String = if (value) "ON" else "OFF"

        fun scanState(key: String): String = if (SettingsCatalog.capabilityFor(key) == null) {
            "NOT_REQUIRED"
        } else {
            ConfigManager.getScanFeatureAvailabilityState(key).toString()
        }

        fun masterReason(configured: Boolean, active: Boolean): String {
            return when {
                active -> "active"
                !settings.areRestrictedFeaturesUnlocked -> "restricted_locked"
                !configured -> "config_off"
                !ConfigManager.isScanFeatureAvailable(KEY_ENABLE_PERFORMANCE_OPTIMIZATION) -> "scan_unavailable"
                else -> "inactive"
            }
        }

        fun childReason(key: String, configured: Boolean, active: Boolean): String {
            return when {
                active -> "active"
                !settings.areRestrictedFeaturesUnlocked -> "restricted_locked"
                !settings.isPerformanceOptimizationEnabled -> "master_off"
                !ConfigManager.isScanFeatureAvailable(key) -> "scan_unavailable"
                !configured -> "config_off"
                else -> "inactive"
            }
        }

        fun childLine(setting: BooleanPreference, active: Boolean, absentDefault: Boolean = setting.defaultValue): String {
            val key = setting.key
            val configured = configured(setting, absentDefault)
            return "PerformanceFeature[$key] config=${onOff(configured)} " +
                "master=${onOff(settings.isPerformanceOptimizationEnabled)} " +
                "active=${onOff(active)} scan=${scanState(key)} " +
                "reason=${childReason(key, configured, active)}"
        }

        val masterConfigured = configured(PerformancePreferences.ENABLE_PERFORMANCE_OPTIMIZATION)
        val cloudDialogMasterConfigured = configured(AdPreferences.BLOCK_AD)
        val cloudDialogWhitelistConfigured = configured(AdPreferences.BLOCK_AD_CLOUD_DIALOGS)
        val cloudDialogMode = when {
            !settings.isCloudDialogAdBlockEnabled -> "inactive"
            settings.isCloudDialogWhitelistEnabled -> "whitelist"
            else -> "blacklist"
        }
        val cloudDialogReason = when {
            settings.isCloudDialogAdBlockEnabled -> "active"
            !settings.areRestrictedFeaturesUnlocked -> "restricted_locked"
            !cloudDialogMasterConfigured -> "master_off"
            !ConfigManager.isScanFeatureAvailable(AdPreferences.KEY_BLOCK_AD_CLOUD_DIALOGS) -> "scan_unavailable"
            else -> "inactive"
        }

        return listOf(
            "PerformanceFeature[$KEY_ENABLE_PERFORMANCE_OPTIMIZATION] " +
                "config=${onOff(masterConfigured)} active=${onOff(settings.isPerformanceOptimizationEnabled)} " +
                "scan=${scanState(KEY_ENABLE_PERFORMANCE_OPTIMIZATION)} " +
                "restricted=${onOff(settings.areRestrictedFeaturesUnlocked)} " +
                "reason=${masterReason(masterConfigured, settings.isPerformanceOptimizationEnabled)}",
            childLine(PerformancePreferences.COOKIE_SYNC_DEDUP, settings.isCookieSyncDedupEnabled),
            childLine(PerformancePreferences.OPTIMIZE_AB_FLAGS, settings.isAbFlagsOptimized),
            childLine(PerformancePreferences.BLOCK_CLOUD_HOT_UPDATE, settings.isCloudHotUpdateBlocked),
            childLine(PerformancePreferences.DISABLE_AD_SDK_COMPONENTS, settings.isAdSdkComponentsDisabled),
            childLine(PerformancePreferences.DISABLE_VIDEO_COMPONENTS, settings.isVideoPreloadDisabled),
            childLine(PerformancePreferences.DISABLE_YY_BACKGROUND, settings.isYyBackgroundDisabled),
            childLine(PerformancePreferences.DISABLE_SWAN_PRELOAD, settings.isSwanPreloadDisabled),
            childLine(PerformancePreferences.DISABLE_SMALL_APP_PRELOAD, settings.isSmallAppPreloadDisabled),
            childLine(PerformancePreferences.DISABLE_AI_IMAGE_CREATION, settings.isAiImageCreationDisabled),
            childLine(PerformancePreferences.OPTIMIZE_PB_SCROLL_POOL, settings.isPbScrollPoolOptimized),
            "PerformanceFeature[${AdPreferences.KEY_FILTER_PB_SIMILAR_RECOMMEND}] " +
                "config=${onOff(configured(AdPreferences.FILTER_PB_SIMILAR_RECOMMEND))} " +
                "ad_master=${onOff(settings.isAdBlockEnabled)} " +
                "perf_master=${onOff(settings.isPerformanceOptimizationEnabled)} " +
                "active=${onOff(settings.isPbSimilarRecommendFilterEnabled)} " +
                "scan=${scanState(AdPreferences.KEY_FILTER_PB_SIMILAR_RECOMMEND)}",
            "PerformanceFeature[${PerformancePreferences.KEY_DISABLE_PB_FLOOR_DECORATIONS}] " +
                "config=${onOff(configured(PerformancePreferences.DISABLE_PB_FLOOR_DECORATIONS))} " +
                "master=${onOff(settings.isPerformanceOptimizationEnabled)} " +
                "ui_config=${onOff(configured(ExtensionPreferences.DISABLE_PB_FLOOR_DECORATIONS))} " +
                "active=${onOff(settings.isPbFloorDecorationsDisabled)} " +
                "scan=${scanState(PerformancePreferences.KEY_DISABLE_PB_FLOOR_DECORATIONS)}",
            "AdFeature[${AdPreferences.KEY_BLOCK_AD_CLOUD_DIALOGS}] " +
                "root=${onOff(settings.areRestrictedFeaturesUnlocked)} " +
                "master=${onOff(settings.isAdBlockEnabled)} master_config=${onOff(cloudDialogMasterConfigured)} " +
                "whitelist_config=${onOff(cloudDialogWhitelistConfigured)} " +
                "mode=$cloudDialogMode active=${onOff(settings.isCloudDialogAdBlockEnabled)} " +
                "scan=${scanState(AdPreferences.KEY_BLOCK_AD_CLOUD_DIALOGS)} reason=$cloudDialogReason",
        )
    }
}
