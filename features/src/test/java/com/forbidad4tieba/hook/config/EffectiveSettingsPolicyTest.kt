package com.forbidad4tieba.hook.config

import com.forbidad4tieba.hook.config.ConfigManager.ScanFeatureAvailabilityState
import com.forbidad4tieba.hook.config.TabPreferences.BottomTabSelection
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectiveSettingsPolicyTest {
    @Test
    fun parentMastersGateOnlyTheirOwnChildrenAndSavedChoicesStayIntact() {
        val values = mutableMapOf<String, Any>(
            AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED to true,
            PostFilterPreferences.KEY_ENABLE_CUSTOM_POST_FILTER to true,
            PostFilterPreferences.KEY_FILTER_POST_VOTE to true,
            PostFilterPreferences.KEY_FILTER_POST_LOTTERY to true,
            PerformancePreferences.KEY_ENABLE_PERFORMANCE_OPTIMIZATION to true,
            PerformancePreferences.KEY_DISABLE_VIDEO_COMPONENTS to true,
            TabPreferences.KEY_ENABLE_TAB_CUSTOMIZATION to true,
            TabPreferences.KEY_CUSTOM_BOTTOM_TABS to true,
            TabPreferences.KEY_BOTTOM_TAB_MESSAGE to false,
        )
        val capabilities = HostCapabilities(mapOf(
            HookFeatureKey.ENABLE_CUSTOM_POST_FILTER to ScanFeatureAvailabilityState.AVAILABLE,
            HookFeatureKey.DISABLE_VIDEO_COMPONENTS to ScanFeatureAvailabilityState.AVAILABLE,
            HookFeatureKey.SIMPLIFY_BOTTOM_TABS to ScanFeatureAvailabilityState.AVAILABLE,
        ))
        val enabled = EffectiveSettingsPolicy.derive(
            UserSettings(values),
            capabilities,
            RemoteSettingsPolicy(false),
        ).snapshot
        assertTrue(enabled.isCustomPostFilterEnabled)
        assertTrue(enabled.isPostVoteFilterEnabled)
        assertTrue(enabled.isPostLotteryFilterEnabled)
        assertTrue(enabled.isPerformanceOptimizationEnabled)
        assertTrue(enabled.isVideoPreloadDisabled)
        assertTrue(enabled.isBottomTabsCustomEnabled)
        assertFalse(enabled.isBottomTabMessageEnabled)

        val disabled = EffectiveSettingsPolicy.derive(
            UserSettings(
                values + mapOf(
                    PostFilterPreferences.KEY_ENABLE_CUSTOM_POST_FILTER to false,
                    PerformancePreferences.KEY_ENABLE_PERFORMANCE_OPTIMIZATION to false,
                    TabPreferences.KEY_ENABLE_TAB_CUSTOMIZATION to false,
                ),
            ),
            capabilities,
            RemoteSettingsPolicy(false),
        ).snapshot
        assertFalse(disabled.isCustomPostFilterEnabled)
        assertFalse(disabled.isPostVoteFilterEnabled)
        assertFalse(disabled.isPerformanceOptimizationEnabled)
        assertFalse(disabled.isVideoPreloadDisabled)
        assertFalse(disabled.isBottomTabsCustomEnabled)
        assertEquals(true, values[PostFilterPreferences.KEY_FILTER_POST_VOTE])
        assertEquals(true, values[PerformancePreferences.KEY_DISABLE_VIDEO_COMPONENTS])
        assertEquals(false, values[TabPreferences.KEY_BOTTOM_TAB_MESSAGE])
    }

    @Test
    fun unknownFailsClosedWhilePartialAndRemoteLocksRemainIndependent() {
        val user = UserSettings(mapOf(
            AccountPreferences.KEY_ENABLE_AUTO_SIGN_IN to true,
            AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED to true,
            ReplyPreferences.KEY_VERIFY_REPLY_AFTER_POST to true,
        ))
        assertFalse(
            EffectiveSettingsPolicy.derive(user, HostCapabilities(emptyMap()), RemoteSettingsPolicy(false))
                .snapshot.isAutoSignInEnabled,
        )
        val partial = HostCapabilities(mapOf(
            HookFeatureKey.AUTO_SIGN_IN to ScanFeatureAvailabilityState.PARTIAL,
            HookFeatureKey.VERIFY_REPLY_AFTER_POST to ScanFeatureAvailabilityState.PARTIAL,
        ))
        assertTrue(
            EffectiveSettingsPolicy.derive(user, partial, RemoteSettingsPolicy(false))
                .snapshot.isAutoSignInEnabled,
        )
        assertFalse(
            EffectiveSettingsPolicy.derive(user, partial, RemoteSettingsPolicy(true))
                .snapshot.isReplyVisibilityProbeEnabled,
        )
        assertTrue(user.getBoolean(AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED, false))
    }

    @Test
    fun commentMasterGatesLevelContentAndShortcutIndependently() {
        val host = HostCapabilities(mapOf(
            HookFeatureKey.COMMENT_LEVEL_FILTER to ScanFeatureAvailabilityState.AVAILABLE,
            HookFeatureKey.COMMENT_SHORTCUT to ScanFeatureAvailabilityState.AVAILABLE,
        ))
        val choices = mapOf(
            CommentFilterPreferences.KEY_ENABLE to true,
            CommentFilterPreferences.KEY_LEVEL_ENABLE to false,
            CommentFilterPreferences.KEY_MINIMUM_LEVEL to 8,
            CommentFilterPreferences.KEY_CONTENT_KEYWORD_ENABLE to true,
            CommentFilterPreferences.KEY_CONTENT_KEYWORD_LIST to "广告",
        )
        fun derive(values: Map<String, Any>) = EffectiveSettingsPolicy.derive(
            UserSettings(values), host, RemoteSettingsPolicy(false),
        ).snapshot

        val contentOnly = derive(choices)
        assertFalse(contentOnly.commentLevelFilter.hidesByLevel(false, false) { error("Disabled level read") })
        assertNotNull(contentOnly.commentLevelFilter.contentKeywords.firstHit("广告"))
        assertFalse(contentOnly.isCommentShortcutEnabled)

        val withShortcut = choices + (CommentFilterPreferences.KEY_SHORTCUT to true)
        val shortcut = derive(withShortcut)
        assertTrue(shortcut.isCommentShortcutEnabled)
        assertFalse(shortcut.commentLevelFilter.enabled)
        assertEquals(8, shortcut.commentLevelFilter.minimumLevel)

        val all = withShortcut + (CommentFilterPreferences.KEY_LEVEL_ENABLE to true)
        val disabled = derive(all + (CommentFilterPreferences.KEY_ENABLE to false))
        assertFalse(disabled.commentLevelFilter.isActive)
        assertFalse(disabled.isCommentShortcutEnabled)
        val restored = derive(all)
        assertTrue(restored.commentLevelFilter.hidesByLevel(false, false) { 1 })
        assertTrue(restored.commentLevelFilter.contentKeywords.active)
        assertTrue(restored.isCommentShortcutEnabled)
    }

    @Test
    fun floatingBarDoesNotSilentlyEnableTabCustomization() {
        val snapshot = EffectiveSettingsPolicy.derive(
            UserSettings(mapOf(
                TabPreferences.KEY_ENABLE_TAB_CUSTOMIZATION to false,
                TabPreferences.KEY_BOTTOM_TAB_LIQUID_GLASS to false,
                BottomTabLiquidGlassPreferences.POST_REPLY_BAR to false,
                BottomTabLiquidGlassPreferences.ENABLED to true,
                BottomTabLiquidGlassPreferences.POSITION_ADJUSTMENT to 24,
            )),
            HostCapabilities(emptyMap()),
            RemoteSettingsPolicy(true),
        ).snapshot
        assertFalse(snapshot.isBottomTabsCustomEnabled)
        assertTrue(snapshot.isFloatingBottomBarEnabled)
        assertEquals(24, snapshot.bottomTabLiquidGlass.positionAdjustment)
    }

    @Test
    fun freeCopyDefaultsRemainDisabledWithoutExplicitChildChoices() {
        val host = HostCapabilities(mapOf(
            HookFeatureKey.FREE_COPY to ScanFeatureAvailabilityState.AVAILABLE,
            HookFeatureKey.FREE_COPY_POST_BODY to ScanFeatureAvailabilityState.AVAILABLE,
            HookFeatureKey.FREE_COPY_POST_LONG_PRESS to ScanFeatureAvailabilityState.AVAILABLE,
            HookFeatureKey.FREE_COPY_COMMENT_INJECTION to ScanFeatureAvailabilityState.AVAILABLE,
            HookFeatureKey.FREE_COPY_COMMENT_DIALOG to ScanFeatureAvailabilityState.AVAILABLE,
        ))
        fun derive(values: Map<String, Any>) = EffectiveSettingsPolicy.derive(
            UserSettings(values),
            host,
            RemoteSettingsPolicy(false),
        ).snapshot

        val empty = derive(emptyMap())
        assertFalse(empty.isFreeCopyEnabled)
        assertFalse(empty.isFreeCopyPostBodyEnabled)
        assertFalse(empty.isFreeCopyPostLongPressEnabled)
        assertFalse(empty.isFreeCopyCommentInjectionEnabled)
        assertFalse(empty.isFreeCopyCommentDialogEnabled)

        val masterOnly = derive(mapOf(FreeCopyPreferences.KEY_ENABLE_FREE_COPY to true))
        assertTrue(masterOnly.isFreeCopyEnabled)
        assertFalse(masterOnly.isFreeCopyPostBodyEnabled)
        assertFalse(masterOnly.isFreeCopyPostLongPressEnabled)
        assertFalse(masterOnly.isFreeCopyCommentInjectionEnabled)
        assertFalse(masterOnly.isFreeCopyCommentDialogEnabled)

        val childrenWithoutMaster = derive(mapOf(
            FreeCopyPreferences.KEY_FREE_COPY_POST_BODY to true,
            FreeCopyPreferences.KEY_FREE_COPY_COMMENT_INJECTION to true,
            FreeCopyPreferences.KEY_FREE_COPY_COMMENT_DIALOG to true,
        ))
        assertFalse(childrenWithoutMaster.isFreeCopyEnabled)
        assertFalse(childrenWithoutMaster.isFreeCopyPostBodyEnabled)
        assertFalse(childrenWithoutMaster.isFreeCopyPostLongPressEnabled)
        assertFalse(childrenWithoutMaster.isFreeCopyCommentInjectionEnabled)
        assertFalse(childrenWithoutMaster.isFreeCopyCommentDialogEnabled)
    }

    @Test
    fun policyInputsAreStableAndBottomNormalizationIsAnEffect() {
        val values = mutableMapOf<String, Any>(
            TabPreferences.KEY_ENABLE_TAB_CUSTOMIZATION to true,
            TabPreferences.KEY_CUSTOM_BOTTOM_TABS to true,
            TabPreferences.KEY_BOTTOM_TAB_HOME to false,
            TabPreferences.KEY_BOTTOM_TAB_ENTER_FORUM to false,
            TabPreferences.KEY_BOTTOM_TAB_RETAIL_STORE to false,
            TabPreferences.KEY_BOTTOM_TAB_MESSAGE to false,
            TabPreferences.KEY_BOTTOM_TAB_MINE to false,
        )
        val user = UserSettings(values)
        val host = HostCapabilities(mapOf(HookFeatureKey.SIMPLIFY_BOTTOM_TABS to ScanFeatureAvailabilityState.AVAILABLE))
        values.clear()
        val evaluation = EffectiveSettingsPolicy.derive(user, host, RemoteSettingsPolicy(false))
        assertTrue(evaluation.snapshot.isBottomTabHomeEnabled)
        assertFalse(evaluation.snapshot.isBottomTabEnterForumEnabled)
        assertFalse(evaluation.snapshot.isBottomTabRetailStoreEnabled)
        assertFalse(evaluation.snapshot.isBottomTabMessageEnabled)
        assertFalse(evaluation.snapshot.isBottomTabMineEnabled)
        assertEquals(
            BottomTabSelection(
                homeEnabled = true,
                enterForumEnabled = false,
                retailStoreEnabled = false,
                messageEnabled = false,
                mineEnabled = false,
            ),
            evaluation.normalizedBottomTabs,
        )
        assertNull(
            EffectiveSettingsPolicy.derive(
                UserSettings(mapOf(TabPreferences.KEY_ENABLE_TAB_CUSTOMIZATION to false)),
                host,
                RemoteSettingsPolicy(false),
            ).normalizedBottomTabs,
        )
    }

    @Test
    fun cloudDialogModeRequiresMasterAndOwnCapabilityIndependentOfTheWhitelistToggle() {
        val values = mapOf<String, Any?>(
            AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED to true,
            AdPreferences.KEY_BLOCK_AD to true,
        )
        val cloudOnly = HostCapabilities(mapOf(
            HookFeatureKey.BLOCK_AD to ScanFeatureAvailabilityState.DISABLED,
            HookFeatureKey.BLOCK_AD_CLOUD_DIALOGS to ScanFeatureAvailabilityState.AVAILABLE,
        ))

        val whitelist = EffectiveSettingsPolicy.derive(
            UserSettings(values),
            cloudOnly,
            RemoteSettingsPolicy(false),
        ).snapshot
        assertFalse(whitelist.isAdBlockEnabled)
        assertTrue(whitelist.isCloudDialogAdBlockEnabled)
        assertTrue(whitelist.isCloudDialogWhitelistEnabled)

        val blacklist = EffectiveSettingsPolicy.derive(
            UserSettings(values + (AdPreferences.KEY_BLOCK_AD_CLOUD_DIALOGS to false)),
            cloudOnly,
            RemoteSettingsPolicy(false),
        ).snapshot
        assertTrue(blacklist.isCloudDialogAdBlockEnabled)
        assertFalse(blacklist.isCloudDialogWhitelistEnabled)

        val masterOff = EffectiveSettingsPolicy.derive(
            UserSettings(values + (AdPreferences.KEY_BLOCK_AD to false)),
            cloudOnly,
            RemoteSettingsPolicy(false),
        ).snapshot
        assertFalse(masterOff.isCloudDialogAdBlockEnabled)
        assertFalse(masterOff.isCloudDialogWhitelistEnabled)

        val cloudUnavailable = EffectiveSettingsPolicy.derive(
            UserSettings(values + (AdPreferences.KEY_BLOCK_AD_CLOUD_DIALOGS to true)),
            HostCapabilities(mapOf(
                HookFeatureKey.BLOCK_AD to ScanFeatureAvailabilityState.AVAILABLE,
                HookFeatureKey.BLOCK_AD_CLOUD_DIALOGS to ScanFeatureAvailabilityState.DISABLED,
            )),
            RemoteSettingsPolicy(false),
        ).snapshot
        assertFalse(cloudUnavailable.isCloudDialogAdBlockEnabled)
        assertFalse(cloudUnavailable.isCloudDialogWhitelistEnabled)

        val cloudPartial = EffectiveSettingsPolicy.derive(
            UserSettings(values),
            HostCapabilities(mapOf(
                HookFeatureKey.BLOCK_AD_CLOUD_DIALOGS to ScanFeatureAvailabilityState.PARTIAL,
            )),
            RemoteSettingsPolicy(false),
        ).snapshot
        assertTrue(cloudPartial.isCloudDialogAdBlockEnabled)
        assertTrue(cloudPartial.isCloudDialogWhitelistEnabled)

        val remoteLocked = EffectiveSettingsPolicy.derive(
            UserSettings(values + (AdPreferences.KEY_BLOCK_AD_CLOUD_DIALOGS to true)),
            cloudOnly,
            RemoteSettingsPolicy(true),
        ).snapshot
        assertFalse(remoteLocked.isCloudDialogAdBlockEnabled)
        assertFalse(remoteLocked.isCloudDialogWhitelistEnabled)

        val bootstrap = SettingsSnapshot.bootstrap()
        assertFalse(bootstrap.isCloudDialogAdBlockEnabled)
        assertFalse(bootstrap.isCloudDialogWhitelistEnabled)
    }
}
