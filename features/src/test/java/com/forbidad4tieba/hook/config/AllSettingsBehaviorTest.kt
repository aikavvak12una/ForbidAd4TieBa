package com.forbidad4tieba.hook.config

import com.forbidad4tieba.hook.config.ConfigManager.ScanFeatureAvailabilityState
import com.forbidad4tieba.hook.config.ModelScoreSettings.ModelScoreThreshold
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Effective settings for persisted choices, parent switches and host capabilities. */
class AllSettingsBehaviorTest {
    @Test fun performanceChildrenRequireTheirOwnCapabilityAndAnUnlockedMaster() {
        checkPerformanceChild(
            PerformancePreferences.KEY_DISABLE_AI_IMAGE_CREATION,
            HookFeatureKey.DISABLE_AI_IMAGE_CREATION,
            SettingsSnapshot::isAiImageCreationDisabled,
        )
        checkPerformanceChild(
            PerformancePreferences.KEY_OPTIMIZE_PB_SCROLL_POOL,
            HookFeatureKey.OPTIMIZE_PB_SCROLL_POOL,
            SettingsSnapshot::isPbScrollPoolOptimized,
        )
    }

    private fun availability(available: Boolean) =
        if (available) ScanFeatureAvailabilityState.AVAILABLE else ScanFeatureAvailabilityState.DISABLED

    private fun evaluate(
        values: Map<String, Any?>, capability: String, available: Boolean, locked: Boolean,
    ) = EffectiveSettingsPolicy.derive(
        UserSettings(values), HostCapabilities(mapOf(capability to availability(available))), RemoteSettingsPolicy(locked),
    ).snapshot

    private fun checkPerformanceChild(key: String, capability: String, enabled: (SettingsSnapshot) -> Boolean) {
        val masterOn = mapOf(
            PerformancePreferences.KEY_ENABLE_PERFORMANCE_OPTIMIZATION to true,
            AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED to true,
        )
        fun active(values: Map<String, Boolean>, available: Boolean = true, locked: Boolean = false) =
            enabled(evaluate(values, capability, available, locked))
        assertFalse(key, active(masterOn + (key to false)))
        for (values in listOf(masterOn, masterOn + (key to true))) {
            assertTrue(key, active(values))
            assertFalse(key, active(values + (PerformancePreferences.KEY_ENABLE_PERFORMANCE_OPTIMIZATION to false)))
            assertFalse(key, active(values + (AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED to false)))
            assertFalse(key, active(values, available = false))
            assertFalse(key, active(values, locked = true))
        }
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
                    HookFeatureKey.BLOCK_AD to ScanFeatureAvailabilityState.AVAILABLE,
                    HookFeatureKey.FILTER_PB_SIMILAR_RECOMMEND to availability(available),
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
        fun enabled(values: Map<String, Any?>, available: Boolean = true, locked: Boolean = false) =
            evaluate(values, HookFeatureKey.DISABLE_PB_FLOOR_DECORATIONS, available, locked).isPbFloorDecorationsDisabled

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
        fun enabled(values: Map<String, Any?>, available: Boolean = true, locked: Boolean = false) =
            evaluate(values, HookFeatureKey.DISABLE_PB_DOUBLE_CLICK_LIKE, available, locked).isPbDoubleClickLikeDisabled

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
                    HookFeatureKey.ENABLE_CUSTOM_POST_FILTER to availability(postAvailable),
                    HookFeatureKey.COMMENT_LEVEL_FILTER to availability(commentAvailable),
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

    @Test fun historicalSettingsKeepTheirEffectiveValues() {
        val cases = legacyInputs()
        for (state in ScanFeatureAvailabilityState.entries) {
            val host = HostCapabilities(HookFeatureKey.orderedKeys.associateWith { state })
            val available = when (state) {
                ScanFeatureAvailabilityState.AVAILABLE, ScanFeatureAvailabilityState.PARTIAL -> true
                ScanFeatureAvailabilityState.UNKNOWN, ScanFeatureAvailabilityState.DISABLED -> false
            }
            for (locked in listOf(false, true)) {
                for ((name, values) in cases) {
                    val result = EffectiveSettingsPolicy.derive(UserSettings(values), host, RemoteSettingsPolicy(locked))
                    try {
                        assertLegacyChoices(values, available, locked, result.snapshot)
                        assertLegacyTabs(values, available, result)
                    } catch (failure: AssertionError) {
                        throw AssertionError("$name/$state/locked=$locked: $failure", failure)
                    }
                }
            }
        }
    }

    private fun assertLegacyChoices(
        values: Map<String, Any?>, available: Boolean, locked: Boolean, snapshot: SettingsSnapshot,
    ) = with(snapshot) {
        fun on(key: String) = values[key] == true
        fun choice(key: String, actual: Boolean, parent: Boolean = true, default: Boolean = false) {
            assertEquals(key, available && parent && (values[key] as? Boolean ?: default), actual)
        }

        val unlocked = on("restricted_features_unlocked") && !locked
        assertEquals("restricted_features_unlocked", unlocked, areRestrictedFeaturesUnlocked)
        val ads = unlocked && on("block_ad")
        assertEquals("block_ad", available && ads, isAdBlockEnabled)
        fun ad(key: String, actual: Boolean) = choice(key, actual, ads, default = true)
        ad("block_ad_feed", isFeedAdBlockEnabled)
        ad("block_ad_post_page", isPostPageAdBlockEnabled)
        ad("block_ad_forum_page", isForumPageAdBlockEnabled)
        ad("block_ad_strategy", isStrategyAdBlockEnabled)
        ad("block_ad_search_box_text", isSearchBoxTextAdBlockEnabled)
        ad("block_ad_home_top_bar", isHomeTopBarAdBlockEnabled)
        ad("block_ad_mine_tab_web", isMineTabWebAdBlockEnabled)
        ad("block_ad_home_side_bar_web", isHomeSideBarWebAdBlockEnabled)
        ad("block_ad_home_bottom_easter_egg", isHomeBottomEasterEggAdBlockEnabled)
        ad("filter_enter_forum_web", isEnterForumWebFilterEnabled)

        val performance = unlocked && on("enable_performance_optimization")
        assertEquals("enable_performance_optimization", performance, isPerformanceOptimizationEnabled)
        choice("disable_ad_sdk_components", isAdSdkComponentsDisabled, performance, default = true)
        choice("disable_video_components", isVideoPreloadDisabled, performance, default = true)
        choice("force_host_performance_flags", isCookieSyncDedupEnabled, performance, default = true)
        val preset = available && performance
        assertEquals("YY", preset, isYyBackgroundDisabled)
        assertEquals("Swan", preset, isSwanPreloadDisabled)
        assertEquals("SmallApp", preset, isSmallAppPreloadDisabled)
        assertEquals("AI image", preset, isAiImageCreationDisabled)
        assertEquals("scroll pool", preset, isPbScrollPoolOptimized)
        assertEquals("AB flags", preset, isAbFlagsOptimized)
        assertFalse(isCloudHotUpdateBlocked)

        val copy = on("enable_free_copy")
        choice("enable_free_copy", isFreeCopyEnabled)
        choice("free_copy_post_body", isFreeCopyPostBodyEnabled, copy && !on("free_copy_post_long_press"))
        choice("free_copy_post_long_press", isFreeCopyPostLongPressEnabled, copy)
        choice("free_copy_comment_injection", isFreeCopyCommentInjectionEnabled, copy)
        choice("free_copy_comment_dialog", isFreeCopyCommentDialogEnabled, copy)
        choice("hide_input_meme_bar", isInputMemeBarHidden)
        choice("open_web_link_in_system_browser", isOpenWebLinkInSystemBrowserEnabled)
        choice("disable_auto_refresh", isAutoRefreshDisabled)
        choice("disable_pb_gesture_font_scale", isPbGestureFontScaleDisabled)
        choice("enable_auto_load_more", isAutoLoadMoreEnabled)
        choice("default_notify_tab", isDefaultNotifyTabEnabled, default = true)
        choice("clean_share_tracking_params", isCleanShareTrackingParamsEnabled, default = true)
        choice("enable_default_original_image", isDefaultOriginalImageEnabled)
        assertFalse(isPreferHighQualityImageEnabled)
        assertFalse(isPreferOriginalUploadEnabled)
        assertFalse(isSafeUploadStripMetadataEnabled)
        assertFalse(isDefaultLzlEarliestEnabled)
        assertTrue(simpleToggles.isEmpty())

        choice("enable_auto_sign_in", isAutoSignInEnabled, unlocked)
        choice("private_read_receipt_invisible", isPrivateReadReceiptInvisibleEnabled, unlocked)
        choice("enable_comment_avatar_direct_profile", isCommentAvatarDirectProfileEnabled, unlocked)
        choice("enable_pb_like_auto_reply", isPbLikeAutoReplyEnabled, unlocked)
        choice("verify_reply_after_post", isReplyVisibilityProbeEnabled, unlocked)
        val customValues = "pb_like_auto_reply_text" in values
        assertEquals(if (customValues && isPbLikeAutoReplyEnabled) "reply" else "", pbLikeAutoReplyText)
        assertEquals(if (customValues) 30 else 10, replyVisibilityProbeMaxAttempts)
        assertEquals(if (customValues) 500 else 1000, replyVisibilityProbeIntervalMs)

        val filter = on("enable_custom_post_filter")
        choice("enable_custom_post_filter", isCustomPostFilterEnabled)
        choice("filter_post_vote", isPostVoteFilterEnabled, filter)
        choice("filter_post_video", isPostVideoFilterEnabled, filter)
        choice("filter_post_reply", isPostReplyFilterEnabled, filter)
        choice("filter_post_hot", isPostHotFilterEnabled, filter)
        choice("filter_post_goods", isPostGoodsFilterEnabled, filter)
        choice("filter_post_game_booking", isPostGameBookingFilterEnabled, filter)
        choice("filter_post_help", isPostHelpFilterEnabled, filter)
        choice("filter_post_score", isPostScoreFilterEnabled, filter)
        choice("filter_post_lottery", isPostLotteryFilterEnabled, filter)
        choice("filter_post_live", isPostLiveFilterEnabled, filter)
        choice("filter_post_recommend_forum", isPostRecommendForumFilterEnabled, filter)
        choice("filter_post_unfollowed_forum", isPostUnfollowedForumFilterEnabled, filter)
        choice("filter_post_forum_keyword", isPostForumKeywordFilterEnabled, filter)
        choice("filter_post_model_score", isPostModelScoreFilterEnabled, filter && unlocked)
        val keywords = if (customValues && available) listOf("a", "b", "c") else emptyList()
        assertEquals(keywords, postForumKeywordList.literals)
        val scores = customValues && available && unlocked
        val thresholds = listOf(ModelScoreThreshold("alpha", 0.1234567), ModelScoreThreshold("beta", 2.0))
        assertEquals(if (scores) thresholds else emptyList(), postModelScoreThresholds)
        assertEquals(if (scores) mapOf("alpha" to 5, "beta" to 20) else emptyMap(), postModelScoreAutoPercentiles)
        assertEquals(if (customValues) 1000 else 5000, postModelScoreStatsPostLimit)
    }

    private fun assertLegacyTabs(
        values: Map<String, Any?>, available: Boolean, result: SettingsEvaluation,
    ) = with(result.snapshot) {
        // Each legacy child implicitly opts in when the master is absent. An explicit false wins.
        val allowed = values["enable_tab_customization"] != false
        assertEquals(allowed && values["auto_hide_home_tab"] == true, isHomeTabAutoHideEnabled)
        assertEquals(values["hide_home_tab_red_dot"] == true, isHomeTabRedDotHidden)
        assertEquals(allowed && values["bottom_tab_liquid_glass"] == true, isFloatingBottomBarEnabled)
        val expectedGlass = BottomTabLiquidGlassConfig(
            homeWidthAdjustment = 0, replyWidthAdjustment = 0, heightAdjustment = 0, positionAdjustment = 0,
            liquidGlassEnabled = true, blurEnabled = false,
        )
        assertEquals(expectedGlass, bottomTabLiquidGlass)

        val top = available && allowed && values["simplify_home_tabs"] == true
        val hidden = top && "home_top_tab_disabled_keys" in values
        assertEquals(top, isHomeTopTabsCustomEnabled)
        assertEquals(top, isHomeTopTabMaterialEnabled)
        assertEquals(top, isHomeTopTabLiveEnabled)
        assertEquals(top && !hidden, isHomeTopTabRecommendEnabled)
        assertEquals(top && !hidden, isHomeTopTabFollowedEnabled)
        val disabled = setOf("code:recommend", "module:followed", "type:1")
        assertEquals(if (hidden) disabled else emptySet(), homeTopTabDisabledKeys)
        assertFalse(isHomeTopTabFixedEnabled)
        assertTrue(homeTopTabFixedKeys.isEmpty())

        val bottom = available && allowed && values["simplify_bottom_tabs"] == true
        fun selected(key: String) = bottom && values[key] != false
        val fallback = bottom && bottomKeys.all { values[it] == false }
        assertEquals(bottom, isBottomTabsCustomEnabled)
        assertEquals(selected("bottom_tab_home") || fallback, isBottomTabHomeEnabled)
        assertEquals(selected("bottom_tab_enter_forum"), isBottomTabEnterForumEnabled)
        assertEquals(selected("bottom_tab_retail_store"), isBottomTabRetailStoreEnabled)
        assertEquals(selected("bottom_tab_message"), isBottomTabMessageEnabled)
        assertEquals(selected("bottom_tab_mine"), isBottomTabMineEnabled)
        val homeOnly = TabPreferences.BottomTabSelection(true, false, false, false, false)
        assertEquals(if (fallback) homeOnly else null, result.normalizedBottomTabs)
    }

    private val bottomKeys = listOf(
        "bottom_tab_enter_forum", "bottom_tab_home", "bottom_tab_message", "bottom_tab_mine",
        "bottom_tab_retail_store",
    )

    // Literal persisted keys keep renames observable. Retired keys remain inputs only.
    private fun legacyInputs(): Map<String, Map<String, Any?>> {
        val keys = (bottomKeys + listOf(
            "auto_hide_home_tab", "block_ad", "block_ad_feed", "block_ad_forum_page",
            "block_ad_home_bottom_easter_egg", "block_ad_home_side_bar_web", "block_ad_home_top_bar",
            "block_ad_mine_tab_web", "block_ad_post_page", "block_ad_search_box_text", "block_ad_strategy",
            "block_titan_patch", "bottom_tab_liquid_glass", "clean_share_tracking_params",
            "default_lzl_earliest", "default_notify_tab", "disable_ad_sdk_components", "disable_ai_components",
            "disable_apsaras_schedule", "disable_auto_refresh", "disable_flutter_preinit",
            "disable_host_slide_animation", "disable_monitor_sync_components", "disable_pb_gesture_font_scale",
            "disable_video_components", "enable_auto_load_more", "enable_auto_sign_in",
            "enable_comment_avatar_direct_profile", "enable_custom_post_filter",
            "enable_default_original_image", "enable_detailed_logging", "enable_free_copy",
            "enable_home_native_glass", "enable_pb_like_auto_reply", "enable_pb_performance_mode",
            "enable_pb_scroll_coalesce", "enable_performance_optimization", "enable_tab_customization",
            "filter_enter_forum_web", "filter_post_forum_keyword", "filter_post_game_booking",
            "filter_post_goods", "filter_post_help", "filter_post_hot", "filter_post_live",
            "filter_post_lottery", "filter_post_model_score", "filter_post_recommend_forum",
            "filter_post_reply", "filter_post_score", "filter_post_unfollowed_forum", "filter_post_video",
            "filter_post_vote", "force_host_feed_cold_opt", "force_host_performance_flags",
            "force_low_end_device_config", "force_pb_preload", "free_copy_comment_dialog",
            "free_copy_comment_injection", "free_copy_post_body", "free_copy_post_long_press",
            "hide_home_tab_red_dot", "hide_input_meme_bar", "open_web_link_in_system_browser",
            "private_read_receipt_invisible", "restricted_features_unlocked", "simplify_bottom_tabs",
            "simplify_home_tabs", "verify_reply_after_post",
        )).sorted()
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
        // Exercise the historical copy preset as explicit choices. The menu test checks today's defaults.
        val legacyCopyPreset = mapOf(
            FreeCopyPreferences.KEY_ENABLE_FREE_COPY to true,
            FreeCopyPreferences.KEY_FREE_COPY_POST_BODY to true,
            FreeCopyPreferences.KEY_FREE_COPY_COMMENT_INJECTION to true,
            FreeCopyPreferences.KEY_FREE_COPY_COMMENT_DIALOG to true,
        )
        return cases.mapValues { (_, values) -> legacyCopyPreset + values }
    }
}
