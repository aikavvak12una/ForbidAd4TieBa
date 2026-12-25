package com.forbidad4tieba.hook.config

import android.content.SharedPreferences
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.ui.UiText

object PerformancePreferences {
    const val KEY_ENABLE_PERFORMANCE_OPTIMIZATION = "enable_performance_optimization"
    // Preserve the saved choice while narrowing the former AB bundle to Cookie deduplication.
    const val KEY_COOKIE_SYNC_DEDUP = "force_host_performance_flags"
    const val KEY_OPTIMIZE_AB_FLAGS = "optimize_ab_flags"
    const val KEY_BLOCK_CLOUD_HOT_UPDATE = "block_cloud_hot_update"
    const val KEY_DISABLE_AD_SDK_COMPONENTS = "disable_ad_sdk_components"
    const val KEY_DISABLE_VIDEO_COMPONENTS = "disable_video_components"
    const val KEY_DISABLE_YY_BACKGROUND = "disable_yy_background"
    const val KEY_DISABLE_SWAN_PRELOAD = "disable_swan_preload"
    const val KEY_DISABLE_SMALL_APP_PRELOAD = "disable_small_app_preload"
    const val KEY_DISABLE_AI_IMAGE_CREATION = "disable_ai_image_creation"
    const val KEY_OPTIMIZE_PB_SCROLL_POOL = "optimize_pb_scroll_pool"
    const val KEY_DISABLE_PB_FLOOR_DECORATIONS = "performance_disable_pb_floor_decorations"

    internal val ENABLE_PERFORMANCE_OPTIMIZATION = BooleanPreference(
        KEY_ENABLE_PERFORMANCE_OPTIMIZATION, false, PreferenceUse.SWITCH, null,
        SwitchPresentation(UiText.Settings.GROUP_PERFORMANCE, UiText.Settings.PERFORMANCE_OPTIMIZATION_DESC),
    )
    internal val COOKIE_SYNC_DEDUP = BooleanPreference(
        KEY_COOKIE_SYNC_DEDUP, true, PreferenceUse.SWITCH, HookFeatureKey.COOKIE_SYNC_DEDUP,
        SwitchPresentation(UiText.Settings.COOKIE_SYNC_DEDUP_LABEL, UiText.Settings.COOKIE_SYNC_DEDUP_DESC),
    )
    internal val OPTIMIZE_AB_FLAGS = BooleanPreference(
        KEY_OPTIMIZE_AB_FLAGS, true, PreferenceUse.SWITCH, HookFeatureKey.OPTIMIZE_AB_FLAGS,
        SwitchPresentation(UiText.Settings.OPTIMIZE_AB_FLAGS_LABEL, UiText.Settings.OPTIMIZE_AB_FLAGS_DESC),
    )
    internal val BLOCK_CLOUD_HOT_UPDATE = BooleanPreference(
        KEY_BLOCK_CLOUD_HOT_UPDATE, false, PreferenceUse.SWITCH, HookFeatureKey.BLOCK_CLOUD_HOT_UPDATE,
        SwitchPresentation(UiText.Settings.BLOCK_CLOUD_HOT_UPDATE_LABEL, UiText.Settings.BLOCK_CLOUD_HOT_UPDATE_DESC),
    )
    internal val DISABLE_AD_SDK_COMPONENTS = BooleanPreference(
        KEY_DISABLE_AD_SDK_COMPONENTS, true, PreferenceUse.SWITCH, HookFeatureKey.DISABLE_AD_SDK_COMPONENTS,
        SwitchPresentation(UiText.Settings.DISABLE_AD_SDK_COMPONENTS_LABEL, UiText.Settings.DISABLE_AD_SDK_COMPONENTS_DESC),
    )
    internal val DISABLE_VIDEO_COMPONENTS = BooleanPreference(
        KEY_DISABLE_VIDEO_COMPONENTS, true, PreferenceUse.SWITCH, HookFeatureKey.DISABLE_VIDEO_COMPONENTS,
        SwitchPresentation(UiText.Settings.DISABLE_VIDEO_COMPONENTS_LABEL, UiText.Settings.DISABLE_VIDEO_COMPONENTS_DESC),
    )

    internal val DISABLE_YY_BACKGROUND = BooleanPreference(
        KEY_DISABLE_YY_BACKGROUND, true, PreferenceUse.SWITCH, HookFeatureKey.DISABLE_YY_BACKGROUND,
        SwitchPresentation(UiText.Settings.DISABLE_YY_BACKGROUND_LABEL, UiText.Settings.DISABLE_YY_BACKGROUND_DESC),
    )
    internal val DISABLE_SWAN_PRELOAD = BooleanPreference(
        KEY_DISABLE_SWAN_PRELOAD, true, PreferenceUse.SWITCH, HookFeatureKey.DISABLE_SWAN_PRELOAD,
        SwitchPresentation(UiText.Settings.DISABLE_SWAN_PRELOAD_LABEL, UiText.Settings.DISABLE_SWAN_PRELOAD_DESC),
    )
    internal val DISABLE_SMALL_APP_PRELOAD = BooleanPreference(
        KEY_DISABLE_SMALL_APP_PRELOAD, true, PreferenceUse.SWITCH, HookFeatureKey.DISABLE_SMALL_APP_PRELOAD,
        SwitchPresentation(UiText.Settings.DISABLE_SMALL_APP_PRELOAD_LABEL, UiText.Settings.DISABLE_SMALL_APP_PRELOAD_DESC),
    )
    internal val DISABLE_AI_IMAGE_CREATION = BooleanPreference(
        KEY_DISABLE_AI_IMAGE_CREATION, true, PreferenceUse.SWITCH, HookFeatureKey.DISABLE_AI_IMAGE_CREATION,
        SwitchPresentation(UiText.Settings.DISABLE_AI_IMAGE_CREATION_LABEL, UiText.Settings.DISABLE_AI_IMAGE_CREATION_DESC),
    )
    internal val OPTIMIZE_PB_SCROLL_POOL = BooleanPreference(
        KEY_OPTIMIZE_PB_SCROLL_POOL, true, PreferenceUse.SWITCH, HookFeatureKey.OPTIMIZE_PB_SCROLL_POOL,
        SwitchPresentation(UiText.Settings.OPTIMIZE_PB_SCROLL_POOL_LABEL, UiText.Settings.OPTIMIZE_PB_SCROLL_POOL_DESC),
    )
    internal val DISABLE_PB_FLOOR_DECORATIONS = BooleanPreference(
        KEY_DISABLE_PB_FLOOR_DECORATIONS, true, PreferenceUse.SWITCH, HookFeatureKey.DISABLE_PB_FLOOR_DECORATIONS,
        SwitchPresentation(UiText.Settings.DISABLE_PB_FLOOR_DECORATIONS_LABEL, UiText.Settings.DISABLE_PB_FLOOR_DECORATIONS_PERF_DESC),
    )

    /** Seed the formerly shared choice once, before the UI and performance switches can be edited independently. */
    internal fun initializeFloorDecorations(prefs: SharedPreferences) {
        if (prefs.contains(KEY_DISABLE_PB_FLOOR_DECORATIONS)) return
        val enabled = prefs.getBoolean(ExtensionPreferences.KEY_DISABLE_PB_FLOOR_DECORATIONS, DISABLE_PB_FLOOR_DECORATIONS.defaultValue)
        prefs.edit().putBoolean(KEY_DISABLE_PB_FLOOR_DECORATIONS, enabled).apply()
    }

    private val retiredKeys = listOf(
        "force_pb_preload",
        "disable_ai_components",
        "disable_monitor_sync_components",
        "enable_pb_performance_mode",
        "enable_pb_scroll_coalesce",
        "disable_host_slide_animation",
        "force_host_feed_cold_opt",
        "disable_apsaras_schedule",
        "disable_flutter_preinit",
        "force_low_end_device_config",
        "block_titan_patch",
    )

    /** Upgrade cleanup at the existing initialization boundary; retired keys have no consumers. */
    internal fun removeRetiredSettings(prefs: SharedPreferences) {
        val present = retiredKeys.filter(prefs::contains)
        if (present.isEmpty()) return
        val editor = prefs.edit()
        present.forEach { editor.remove(it) }
        editor.apply()
    }

    internal val preferences: List<Preference<*>> = listOf(
        ENABLE_PERFORMANCE_OPTIMIZATION,
        COOKIE_SYNC_DEDUP,
        OPTIMIZE_AB_FLAGS,
        BLOCK_CLOUD_HOT_UPDATE,
        DISABLE_AD_SDK_COMPONENTS,
        DISABLE_VIDEO_COMPONENTS,
        DISABLE_YY_BACKGROUND,
        DISABLE_SWAN_PRELOAD,
        DISABLE_SMALL_APP_PRELOAD,
        DISABLE_AI_IMAGE_CREATION,
        OPTIMIZE_PB_SCROLL_POOL,
        DISABLE_PB_FLOOR_DECORATIONS,
    )
}
