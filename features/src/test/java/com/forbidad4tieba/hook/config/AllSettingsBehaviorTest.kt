package com.forbidad4tieba.hook.config

import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import kotlin.random.Random

/** Frozen behavior before the full settings migration, including interacting parent switches. */
class AllSettingsBehaviorTest {
    @Test fun aiImageChoiceRequiresThePerformanceMasterUnlockAndCapability() {
        val p = mapOf<String, Any?>(
            PerformancePreferences.KEY_ENABLE_PERFORMANCE_OPTIMIZATION to true,
            AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED to true,
            PerformancePreferences.KEY_DISABLE_AI_IMAGE_CREATION to true,
        )
        fun enabled(values: Map<String, Any?>, available: Boolean = true, locked: Boolean = false): Boolean =
            EffectiveSettingsPolicy.derive(UserSettings(values), HostCapabilities(mapOf(
                HookFeatureKey.DISABLE_AI_IMAGE_CREATION to if (available) ConfigManager.ScanFeatureAvailabilityState.AVAILABLE
                    else ConfigManager.ScanFeatureAvailabilityState.DISABLED,
            )), RemoteSettingsPolicy(locked)).snapshot.isAiImageCreationDisabled
        assertTrue(enabled(p))
        assertTrue(enabled(p - PerformancePreferences.KEY_DISABLE_AI_IMAGE_CREATION))
        assertFalse(enabled(p + (PerformancePreferences.KEY_DISABLE_AI_IMAGE_CREATION to false)))
        assertFalse(enabled(p + (PerformancePreferences.KEY_ENABLE_PERFORMANCE_OPTIMIZATION to false)))
        assertFalse(enabled(p + (AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED to false)))
        assertFalse(enabled(p, available = false))
        assertFalse(enabled(p, locked = true))
    }

    @Test fun pbSimilarRecommendActivatesUnderEitherAdBlockOrPerformanceMaster() {
        fun enabled(
            values: Map<String, Any?>,
            available: Boolean = true,
            locked: Boolean = false,
        ): Boolean = EffectiveSettingsPolicy.derive(
            UserSettings(values),
            HostCapabilities(
                mapOf(
                    HookFeatureKey.BLOCK_AD to ConfigManager.ScanFeatureAvailabilityState.AVAILABLE,
                    HookFeatureKey.FILTER_PB_SIMILAR_RECOMMEND to if (available) {
                        ConfigManager.ScanFeatureAvailabilityState.AVAILABLE
                    } else {
                        ConfigManager.ScanFeatureAvailabilityState.DISABLED
                    },
                ),
            ),
            RemoteSettingsPolicy(locked),
        ).snapshot.isPbSimilarRecommendFilterEnabled

        val base = mapOf<String, Any?>(
            AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED to true,
        )
        assertFalse(enabled(emptyMap()))
        assertFalse(enabled(base))
        assertTrue(enabled(base + (AdPreferences.KEY_BLOCK_AD to true)))
        assertTrue(enabled(base + (PerformancePreferences.KEY_ENABLE_PERFORMANCE_OPTIMIZATION to true)))
        assertFalse(enabled(base + (AdPreferences.KEY_BLOCK_AD to true) + (AdPreferences.KEY_FILTER_PB_SIMILAR_RECOMMEND to false)))
        assertFalse(enabled(base + (PerformancePreferences.KEY_ENABLE_PERFORMANCE_OPTIMIZATION to true), available = false))
        assertFalse(enabled(base + (AdPreferences.KEY_BLOCK_AD to true), locked = true))
        assertFalse(enabled(base + (AdPreferences.KEY_BLOCK_AD to true) + (AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED to false)))
    }

    @Test fun pbFloorDecorationsWorksIndependentlyFromUiOptimizeAndRespectsCapability() {
        fun enabled(values: Map<String, Any?>, available: Boolean = true, locked: Boolean = false): Boolean =
            EffectiveSettingsPolicy.derive(
                UserSettings(values),
                HostCapabilities(
                    mapOf(
                        HookFeatureKey.DISABLE_PB_FLOOR_DECORATIONS to if (available) {
                            ConfigManager.ScanFeatureAvailabilityState.AVAILABLE
                        } else {
                            ConfigManager.ScanFeatureAvailabilityState.DISABLED
                        },
                    ),
                ),
                RemoteSettingsPolicy(locked),
            ).snapshot.isPbFloorDecorationsDisabled

        val enabledChoice = mapOf<String, Any?>(
            ExtensionPreferences.KEY_DISABLE_PB_FLOOR_DECORATIONS to true,
        )
        assertFalse(enabled(emptyMap()))
        assertTrue(enabled(enabledChoice))
        assertTrue(enabled(enabledChoice, locked = true))
        assertFalse(enabled(enabledChoice, available = false))
        assertFalse(enabled(mapOf(ExtensionPreferences.KEY_DISABLE_PB_FLOOR_DECORATIONS to false)))

        val performance = mapOf<String, Any?>(
            PerformancePreferences.KEY_ENABLE_PERFORMANCE_OPTIMIZATION to true,
            AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED to true,
        )
        val childOff = performance + (PerformancePreferences.KEY_DISABLE_PB_FLOOR_DECORATIONS to false)
        assertTrue(enabled(performance))
        assertFalse(enabled(performance, locked = true))
        assertFalse(enabled(performance, available = false))
        assertFalse(enabled(childOff))
        assertTrue(enabled(childOff + enabledChoice))
    }

    @Test fun pbDoubleClickLikeDisableIsIndependentAndRespectsCapability() {
        fun enabled(values: Map<String, Any?>, available: Boolean = true, locked: Boolean = false): Boolean =
            EffectiveSettingsPolicy.derive(
                UserSettings(values),
                HostCapabilities(
                    mapOf(
                        HookFeatureKey.DISABLE_PB_DOUBLE_CLICK_LIKE to if (available) {
                            ConfigManager.ScanFeatureAvailabilityState.AVAILABLE
                        } else {
                            ConfigManager.ScanFeatureAvailabilityState.DISABLED
                        },
                    ),
                ),
                RemoteSettingsPolicy(locked),
            ).snapshot.isPbDoubleClickLikeDisabled

        val enabledChoice = mapOf<String, Any?>(
            ExtensionPreferences.KEY_DISABLE_PB_DOUBLE_CLICK_LIKE to true,
        )
        assertFalse(enabled(emptyMap()))
        assertTrue(enabled(enabledChoice))
        assertTrue(enabled(enabledChoice, locked = true))
        assertFalse(enabled(enabledChoice, available = false))
        assertFalse(enabled(mapOf(ExtensionPreferences.KEY_DISABLE_PB_DOUBLE_CLICK_LIKE to false)))
    }

    @Test fun contentKeywordAndUserIdCommentFiltersRespectMasterAndCapabilities() {
        fun derive(
            values: Map<String, Any?>,
            postAvailable: Boolean = true,
            commentAvailable: Boolean = true,
        ) = EffectiveSettingsPolicy.derive(
            UserSettings(values),
            HostCapabilities(
                mapOf(
                    HookFeatureKey.ENABLE_CUSTOM_POST_FILTER to if (postAvailable) {
                        ConfigManager.ScanFeatureAvailabilityState.AVAILABLE
                    } else {
                        ConfigManager.ScanFeatureAvailabilityState.DISABLED
                    },
                    HookFeatureKey.COMMENT_LEVEL_FILTER to if (commentAvailable) {
                        ConfigManager.ScanFeatureAvailabilityState.AVAILABLE
                    } else {
                        ConfigManager.ScanFeatureAvailabilityState.DISABLED
                    },
                ),
            ),
            RemoteSettingsPolicy(false),
        ).snapshot

        val postKeyword = mapOf<String, Any?>(
            PostFilterPreferences.KEY_ENABLE_CUSTOM_POST_FILTER to true,
            PostFilterPreferences.KEY_FILTER_POST_CONTENT_KEYWORD to true,
            PostFilterPreferences.KEY_FILTER_POST_CONTENT_KEYWORD_LIST to "Foo, 推广；foo\n",
        )
        val postOn = derive(postKeyword)
        assertTrue(postOn.isPostContentKeywordFilterEnabled)
        assertEquals(listOf("foo", "推广"), postOn.postContentKeywordList.literals)
        assertFalse(derive(postKeyword + (PostFilterPreferences.KEY_ENABLE_CUSTOM_POST_FILTER to false)).isPostContentKeywordFilterEnabled)
        assertFalse(derive(postKeyword, postAvailable = false).isPostContentKeywordFilterEnabled)

        val commentKeyword = mapOf<String, Any?>(
            CommentFilterPreferences.KEY_ENABLE to true,
            CommentFilterPreferences.KEY_CONTENT_KEYWORD_ENABLE to true,
            CommentFilterPreferences.KEY_CONTENT_KEYWORD_LIST to "Spam;广告",
        )
        assertEquals(listOf("spam", "广告"), derive(commentKeyword).commentLevelFilter.contentKeywords.literals)
        assertFalse(derive(commentKeyword + (CommentFilterPreferences.KEY_ENABLE to false)).commentLevelFilter.contentKeywords.active)
        assertFalse(derive(commentKeyword, commentAvailable = false).commentLevelFilter.contentKeywords.active)

        val userComments = mapOf<String, Any?>(
            PostFilterPreferences.KEY_ENABLE_CUSTOM_POST_FILTER to true,
            PostFilterPreferences.KEY_FILTER_POST_USER_ID to true,
            PostFilterPreferences.KEY_FILTER_POST_USER_ID_LIST to PostUserFilterSettings.encode(
                listOf(BlockedPostUser("12345", "67890", "Alice")),
            ),
            PostFilterPreferences.KEY_FILTER_POST_USER_ID_COMMENTS to true,
        )
        val userCommentsOn = derive(userComments)
        assertFalse(userCommentsOn.commentLevelFilter.enabled)
        assertEquals(setOf(12345L), userCommentsOn.commentLevelFilter.blockedUserIds)
        assertTrue(userCommentsOn.commentLevelFilter.isActive)
        assertEquals(emptySet<Long>(), derive(userComments, commentAvailable = false).commentLevelFilter.blockedUserIds)
        assertEquals(emptySet<Long>(), derive(userComments + (PostFilterPreferences.KEY_FILTER_POST_USER_ID to false)).commentLevelFilter.blockedUserIds)

        val backup = BackupPreferences.collect(UserSettings(postKeyword + commentKeyword))
        assertEquals("Foo, 推广；foo\n", backup[PostFilterPreferences.KEY_FILTER_POST_CONTENT_KEYWORD_LIST])
        assertEquals("Spam;广告", backup[CommentFilterPreferences.KEY_CONTENT_KEYWORD_LIST])
    }

    @Test fun pbScrollPoolOptimizationRequiresPerformanceMasterUnlockAndCapability() {
        fun enabled(values: Map<String, Any?>, available: Boolean = true, locked: Boolean = false): Boolean =
            EffectiveSettingsPolicy.derive(
                UserSettings(values),
                HostCapabilities(
                    mapOf(
                        HookFeatureKey.OPTIMIZE_PB_SCROLL_POOL to if (available) {
                            ConfigManager.ScanFeatureAvailabilityState.AVAILABLE
                        } else {
                            ConfigManager.ScanFeatureAvailabilityState.DISABLED
                        },
                    ),
                ),
                RemoteSettingsPolicy(locked),
            ).snapshot.isPbScrollPoolOptimized

        val masterOn = mapOf<String, Any?>(
            PerformancePreferences.KEY_ENABLE_PERFORMANCE_OPTIMIZATION to true,
            AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED to true,
        )
        assertTrue(enabled(masterOn))
        assertTrue(enabled(masterOn + (PerformancePreferences.KEY_OPTIMIZE_PB_SCROLL_POOL to true)))
        assertFalse(enabled(masterOn + (PerformancePreferences.KEY_OPTIMIZE_PB_SCROLL_POOL to false)))
        assertFalse(enabled(masterOn + (PerformancePreferences.KEY_ENABLE_PERFORMANCE_OPTIMIZATION to false)))
        assertFalse(enabled(masterOn + (AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED to false)))
        assertFalse(enabled(masterOn, available = false))
        assertFalse(enabled(masterOn, locked = true))
    }

    @Test fun allSettingsPreserveTheAcceptedBehaviorMatrix() {
        val keys = listOf(
            "auto_hide_home_tab",
            "block_ad",
            "block_ad_feed",
            "block_ad_forum_page",
            "block_ad_home_bottom_easter_egg",
            "block_ad_home_side_bar_web",
            "block_ad_home_top_bar",
            "block_ad_mine_tab_web",
            "block_ad_post_page",
            "block_ad_search_box_text",
            "block_ad_strategy",
            "block_titan_patch",
            "bottom_tab_enter_forum",
            "bottom_tab_home",
            "bottom_tab_liquid_glass",
            "bottom_tab_message",
            "bottom_tab_mine",
            "bottom_tab_retail_store",
            "clean_share_tracking_params",
            "default_lzl_earliest",
            "default_notify_tab",
            "disable_ad_sdk_components",
            "disable_ai_components",
            "disable_apsaras_schedule",
            "disable_auto_refresh",
            "disable_flutter_preinit",
            "disable_host_slide_animation",
            "disable_monitor_sync_components",
            "disable_pb_gesture_font_scale",
            "disable_video_components",
            "enable_auto_load_more",
            "enable_auto_sign_in",
            "enable_comment_avatar_direct_profile",
            "enable_custom_post_filter",
            "enable_default_original_image",
            "enable_detailed_logging",
            "enable_free_copy",
            "enable_home_native_glass",
            "enable_pb_like_auto_reply",
            "enable_pb_performance_mode",
            "enable_pb_scroll_coalesce",
            "enable_performance_optimization",
            "enable_tab_customization",
            "filter_enter_forum_web",
            "filter_post_forum_keyword",
            "filter_post_game_booking",
            "filter_post_goods",
            "filter_post_help",
            "filter_post_hot",
            "filter_post_live",
            "filter_post_lottery",
            "filter_post_model_score",
            "filter_post_recommend_forum",
            "filter_post_reply",
            "filter_post_score",
            "filter_post_unfollowed_forum",
            "filter_post_video",
            "filter_post_vote",
            "force_host_feed_cold_opt",
            "force_host_performance_flags",
            "force_low_end_device_config",
            "force_pb_preload",
            "free_copy_comment_dialog",
            "free_copy_comment_injection",
            "free_copy_post_body",
            "free_copy_post_long_press",
            "hide_home_tab_red_dot",
            "hide_input_meme_bar",
            "open_web_link_in_system_browser",
            "private_read_receipt_invisible",
            "restricted_features_unlocked",
            "simplify_bottom_tabs",
            "simplify_home_tabs",
            "verify_reply_after_post",
        )
        val all = keys.associateWith { true }
        val cases = linkedMapOf<String, Map<String, Any?>>()
        cases["empty"] = emptyMap()
        cases["enabled"] = all
        keys.forEach { key ->
            cases["only/$key"] = mapOf(key to true)
            cases["disabled/$key"] = all + (key to false)
            cases["absent/$key"] = all - key
        }
        cases["values"] = all + mapOf(
            "pb_like_auto_reply_text" to "  reply  ",
            "reply_visibility_probe_max_attempts" to 999,
            "reply_visibility_probe_interval_ms" to -3,
            "filter_post_forum_keyword_list" to " A；b, A\n C ",
            "filter_post_model_score_thresholds" to "alpha=0.1234567;beta:2;bad=-1",
            "filter_post_model_score_auto_percentiles" to "alpha=P5;beta=20;bad=7",
            "filter_post_model_score_stats_post_limit" to 1,
            "home_top_tab_disabled_keys" to "[\"code:recommend\",\"module:followed\"]",
            "bottom_tab_liquid_glass_height_dp" to 999,
            "bottom_tab_liquid_glass_width_percent" to 5,
            "bottom_tab_liquid_glass_bottom_gap_dp" to -9,
        )
        val random = Random(101)
        repeat(32) { i -> cases["mixed/$i"] = keys.filter { random.nextBoolean() }.associateWith { random.nextBoolean() } }
        val results = mutableListOf<String>()
        // Exercise the historical copy preset as explicit choices. The menu test checks today's defaults.
        val legacyCopyPreset = mapOf(
            FreeCopyPreferences.KEY_ENABLE_FREE_COPY to true,
            FreeCopyPreferences.KEY_FREE_COPY_POST_BODY to true,
            FreeCopyPreferences.KEY_FREE_COPY_COMMENT_INJECTION to true,
            FreeCopyPreferences.KEY_FREE_COPY_COMMENT_DIALOG to true,
        )
        for ((name, values) in cases) for (state in ConfigManager.ScanFeatureAvailabilityState.entries) {
            for (locked in listOf(false, true)) {
                val host = HostCapabilities(HookFeatureKey.orderedKeys.associateWith { state })
                val result = EffectiveSettingsPolicy.derive(UserSettings(legacyCopyPreset + values), host, RemoteSettingsPolicy(locked))
                assertFalse(result.snapshot.isHomeTopTabFixedEnabled)
                assertTrue(result.snapshot.homeTopTabFixedKeys.isEmpty())
                // Project the renamed shared gate and retired material fields into the frozen baseline.
                // The new gate's migration and independence are covered by the domain/feature-plan tests.
                assertTrue(result.snapshot.bottomTabLiquidGlass.liquidGlassEnabled)
                assertFalse(result.snapshot.bottomTabLiquidGlass.blurEnabled)
                assertEquals(0, result.snapshot.bottomTabLiquidGlass.homeWidthAdjustment)
                assertEquals(0, result.snapshot.bottomTabLiquidGlass.replyWidthAdjustment)
                assertEquals(0, result.snapshot.bottomTabLiquidGlass.heightAdjustment)
                assertEquals(0, result.snapshot.bottomTabLiquidGlass.positionAdjustment)
                assertEquals(BottomTabLiquidGlassConfig.DEFAULT_BLUR_PERCENT, result.snapshot.bottomTabLiquidGlass.blurPercent)
                assertEquals(BottomTabLiquidGlassConfig.DEFAULT_SURFACE_ALPHA_PERCENT, result.snapshot.bottomTabLiquidGlass.surfaceAlphaPercent)
                val legacyHeight = if (result.snapshot.isFloatingBottomBarEnabled)
                    ((values["bottom_tab_liquid_glass_height_dp"] as? Int) ?: 64).coerceIn(48, 120) else 64
                val legacyWidth = if (result.snapshot.isFloatingBottomBarEnabled)
                    ((values["bottom_tab_liquid_glass_width_percent"] as? Int) ?: 0)
                        .let { if (it == 0) 0 else it.coerceIn(60, 100) } else 0
                val legacyGap = if (result.snapshot.isFloatingBottomBarEnabled)
                    ((values["bottom_tab_liquid_glass_bottom_gap_dp"] as? Int) ?: -1).coerceIn(-1, 120) else -1
                // Keep the frozen comparison for every unrelated setting. Retired geometry inputs
                // are reconstructed only for this projection; the domain tests assert they are ignored.
                val legacyStyle = "BottomTabLiquidGlassConfig(heightDp=$legacyHeight, widthPercent=$legacyWidth, " +
                    "bottomGapDp=$legacyGap, blurEnabled=true, " +
                    "refractionEnabled=true, highlightEnabled=true, shadowEnabled=true, tiltEnabled=true, pressEffectEnabled=true)"
                // The 22.13.1.1 convergence retires ten controls and narrows the former host AB bundle to Cookie deduplication.
                // Keep all original cases/hashes. Only these explicitly retired fields are
                // reconstructed; every other surviving value still comes from the real snapshot.
                // Do not ask the new catalog about removed capabilities: it no longer owns them.
                val scanAvailable = state in listOf(
                    ConfigManager.ScanFeatureAvailabilityState.AVAILABLE,
                    ConfigManager.ScanFeatureAvailabilityState.PARTIAL,
                )
                fun oldPerformanceValue(key: String, requiresScan: Boolean, default: Boolean = true): Boolean =
                    result.snapshot.areRestrictedFeaturesUnlocked && result.snapshot.isPerformanceOptimizationEnabled &&
                        (values[key] as? Boolean ?: default) && (!requiresScan || scanAvailable)

                // The user also authorized verified-target gating for these two retained controls.
                // Assert the new behavior in EVERY frozen case before projecting their old values.
                val oldAdSdk = oldPerformanceValue("disable_ad_sdk_components", requiresScan = false)
                val oldVideo = oldPerformanceValue("disable_video_components", requiresScan = false)
                assertEquals("ad SDK capability: $name/$state/$locked",
                    oldAdSdk && scanAvailable, result.snapshot.isAdSdkComponentsDisabled)
                assertEquals("video capability: $name/$state/$locked",
                    oldVideo && scanAvailable, result.snapshot.isVideoPreloadDisabled)
                val backgroundDefaultsEnabled = result.snapshot.areRestrictedFeaturesUnlocked &&
                    result.snapshot.isPerformanceOptimizationEnabled && scanAvailable
                assertEquals("YY default: $name/$state/$locked", backgroundDefaultsEnabled, result.snapshot.isYyBackgroundDisabled)
                assertEquals("Swan default: $name/$state/$locked", backgroundDefaultsEnabled, result.snapshot.isSwanPreloadDisabled)
                assertEquals("PB scroll pool default: $name/$state/$locked", backgroundDefaultsEnabled, result.snapshot.isPbScrollPoolOptimized)
                assertEquals("AI image default: $name/$state/$locked", backgroundDefaultsEnabled, result.snapshot.isAiImageCreationDisabled)
                val savedEnterForum = values[ExtensionPreferences.KEY_FILTER_ENTER_FORUM_WEB] as? Boolean
                assertEquals("Enter-forum ad child: $name/$state/$locked",
                    result.snapshot.isAdBlockEnabled && scanAvailable && (savedEnterForum ?: true),
                    result.snapshot.isEnterForumWebFilterEnabled)

                val retiredBeforeDefaultNotify =
                    ", isPbScrollCoalesceEnabled=${oldPerformanceValue("enable_pb_scroll_coalesce", true)}"
                val retiredBeforePostFilter =
                    ", isAiComponentsDisabled=${oldPerformanceValue("disable_ai_components", true)}"
                val retiredBeforePerformanceMaster =
                    ", isMonitorSyncComponentsDisabled=${oldPerformanceValue("disable_monitor_sync_components", true)}" +
                        ", isPbPerformanceModeEnabled=${oldPerformanceValue("enable_pb_performance_mode", true)}"
                val retiredBeforePrivateReceipt =
                    ", isPbPreloadForced=${oldPerformanceValue("force_pb_preload", true)}" +
                        ", isHostSlideAnimationDisabled=${oldPerformanceValue("disable_host_slide_animation", false)}" +
                        ", isHostFeedColdOptEnabled=${oldPerformanceValue("force_host_feed_cold_opt", true)}" +
                        ", isApsarasScheduleDisabled=${oldPerformanceValue("disable_apsaras_schedule", true)}" +
                        ", isFlutterPreinitDisabled=${oldPerformanceValue("disable_flutter_preinit", false)}" +
                        ", isLowEndDeviceConfigForced=${oldPerformanceValue("force_low_end_device_config", true)}" +
                        ", isTitanPatchBlockEnabled=${oldPerformanceValue("block_titan_patch", false, false)}"
                val retiredBackgroundStyle = "HomeNativeGlassStyleConfig(backgroundImagePath=, blurCacheImagePath=, " +
                    "tintColor=0, autoTintColor=0, tintPalette=, tintAlphaPercent=0, cardBlurPercent=72, " +
                    "cardRadiusDp=24, strokeEnabled=true, shadowStrengthPercent=100)"
                val retiredBackgroundProjection =
                    ", isHomeNativeGlassEnabled=${scanAvailable && values["enable_home_native_glass"] == true}" +
                        ", isHomeTabDynamicTintEnabled=true, homeNativeGlassLightStyle=$retiredBackgroundStyle" +
                        ", homeNativeGlassDarkStyle=$retiredBackgroundStyle"
                // The user made earliest sort an old-style child. These frozen inputs have no style
                // selection, so assert it is inactive, then reconstruct only its former independent
                // toggle for the unchanged golden comparison. The domain test covers both choices.
                assertFalse(result.snapshot.isDefaultLzlEarliestEnabled)
                assertEquals(backgroundDefaultsEnabled, result.snapshot.isAbFlagsOptimized)
                assertFalse(result.snapshot.isCloudHotUpdateBlocked)
                assertEquals(scanAvailable && values["enable_default_original_image"] == true, result.snapshot.isDefaultOriginalImageEnabled)
                assertFalse(result.snapshot.isPreferHighQualityImageEnabled)
                assertFalse(result.snapshot.isPreferOriginalUploadEnabled)
                assertFalse(result.snapshot.isSafeUploadStripMetadataEnabled)
                val legacySimpleToggles = SimpleToggle.entries.mapNotNull { toggle -> when {
                    toggle in result.snapshot.simpleToggles -> toggle.name
                    else -> null
                } }.toMutableList().apply {
                    if (result.snapshot.isDefaultOriginalImageEnabled) {
                        add(0, "DEFAULT_ORIGINAL_IMAGE")
                    }
                    if (scanAvailable && values["default_lzl_earliest"] == true) {
                        add(if ("DEFAULT_ORIGINAL_IMAGE" in this) 1 else 0, "DEFAULT_LZL_EARLIEST")
                    }
                }
                // Preserve the pre-cloud-dialog baseline; its independent behavior is covered by EffectiveSettingsPolicyTest.
                val performanceProjection = result.snapshot.toString()
                    .replace("simpleToggles=${result.snapshot.simpleToggles}", "simpleToggles=$legacySimpleToggles")
                    .replace(Regex(", isCloudDialogAdBlockEnabled=(?:true|false), isCloudDialogWhitelistEnabled=(?:true|false)"), "")
                    .replace(", isAiImageCreationDisabled=$backgroundDefaultsEnabled", "")
                    .replace(", isAbFlagsOptimized=$backgroundDefaultsEnabled, isCloudHotUpdateBlocked=false", "")
                    .replace("isEnterForumWebFilterEnabled=${result.snapshot.isEnterForumWebFilterEnabled}",
                        "isEnterForumWebFilterEnabled=${scanAvailable && savedEnterForum == true}")
                    .replace(", isYyBackgroundDisabled=$backgroundDefaultsEnabled, isSwanPreloadDisabled=$backgroundDefaultsEnabled", "")
                    .replace("isVideoPreloadDisabled=", "isVideoComponentsDisabled=")
                    .replace("isCookieSyncDedupEnabled=", "isHostPerformanceFlagsForced=")
                    .replace("isVideoComponentsDisabled=${result.snapshot.isVideoPreloadDisabled}", "isVideoComponentsDisabled=$oldVideo")
                    .replace("isAdSdkComponentsDisabled=${result.snapshot.isAdSdkComponentsDisabled}", "isAdSdkComponentsDisabled=$oldAdSdk")
                    .replace(", isDefaultNotifyTabEnabled=", "$retiredBeforeDefaultNotify, isDefaultNotifyTabEnabled=")
                    .replace(", isCustomPostFilterEnabled=", "$retiredBeforePostFilter, isCustomPostFilterEnabled=")
                    .replace(", isPerformanceOptimizationEnabled=", "$retiredBeforePerformanceMaster, isPerformanceOptimizationEnabled=")
                    .replace(", isPrivateReadReceiptInvisibleEnabled=", "$retiredBeforePrivateReceipt, isPrivateReadReceiptInvisibleEnabled=")
                    .replace(", isAutoRefreshDisabled=", "$retiredBackgroundProjection, isAutoRefreshDisabled=")
                    .replace(Regex(", isPbDoubleClickLikeDisabled=(?:true|false)"), "")
                val retiredDetailedLogging =
                    ", isDetailedLoggingEnabled=${result.snapshot.areRestrictedFeaturesUnlocked && values["enable_detailed_logging"] == true}"
                val legacySnapshot = performanceProjection.substringBefore(", commentLevelFilter=")
                    .replace(", isHomeTopTabFixedEnabled=false, homeTopTabFixedKeys=[]", "")
                    .replace("isFloatingBottomBarEnabled=", "isBottomTabLiquidGlassEnabled=")
                    .replace(result.snapshot.bottomTabLiquidGlass.toString(), legacyStyle) + retiredDetailedLogging + ")"
                val text = legacySnapshot + "/" + result.normalizedBottomTabs
                val hash = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
                results += "$name/$state/$locked=$hash"
            }
        }
        val actual = results.joinToString("\n", postfix = "\n")
        val file = File(System.getProperty("project.root"), "features/src/test/resources/settings-behavior-baseline.txt")
        assertEquals("Settings behavior changed", file.readText(), actual)
        assertEquals(2056, results.size)
    }
}
