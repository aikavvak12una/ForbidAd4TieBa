package com.forbidad4tieba.hook

import com.forbidad4tieba.hook.config.SettingsSnapshot
import com.forbidad4tieba.hook.feature.comment.CommentLevelFilterFeature
import com.forbidad4tieba.hook.feature.comment.CommentShortcutFeature
import com.forbidad4tieba.hook.feature.account.AccountListDedupFeature
import com.forbidad4tieba.hook.feature.ad.FeedAdFeature
import com.forbidad4tieba.hook.feature.ad.BannerAdFeature
import com.forbidad4tieba.hook.feature.ad.CloudDialogFeature
import com.forbidad4tieba.hook.feature.ad.FeedInfoLogFeature
import com.forbidad4tieba.hook.feature.ad.ForumPageAdBlockFeature
import com.forbidad4tieba.hook.feature.ad.HomeBottomEasterEggAdFeature
import com.forbidad4tieba.hook.feature.ad.PbAdRequestBlockFeature
import com.forbidad4tieba.hook.feature.ad.PbEarlyAdBlockFeature
import com.forbidad4tieba.hook.feature.ad.PbFallingAdFeature
import com.forbidad4tieba.hook.feature.ad.PbFirstFloorRecommendBlockFeature
import com.forbidad4tieba.hook.feature.ad.PbSimilarRecommendFeature
import com.forbidad4tieba.hook.feature.ad.PostAdFeature
import com.forbidad4tieba.hook.feature.ad.SearchBoxTextAdFeature
import com.forbidad4tieba.hook.feature.ad.StrategyAdStaticFeature
import com.forbidad4tieba.hook.feature.ad.StrategyAdSymbolsFeature
import com.forbidad4tieba.hook.feature.diagnostic.AgreeServerResponseLogFeature
import com.forbidad4tieba.hook.feature.diagnostic.ReplyServerResponseLogFeature
import com.forbidad4tieba.hook.feature.diagnostic.ReplyVisibilityProbeFeature
import com.forbidad4tieba.hook.feature.diagnostic.TiebaHostLogFeature
import com.forbidad4tieba.hook.feature.im.PrivateReadReceiptBlockFeature
import com.forbidad4tieba.hook.feature.ad.PostPageAdAbFeature
import com.forbidad4tieba.hook.feature.perf.AbTestOptFeature
import com.forbidad4tieba.hook.feature.perf.CloudHotUpdateBlockFeature
import com.forbidad4tieba.hook.feature.perf.CloudHotUpdateEarlyTitanFeature
import com.forbidad4tieba.hook.feature.perf.PbScrollPoolFeature
import com.forbidad4tieba.hook.feature.perf.PerformanceFeature
import com.forbidad4tieba.hook.feature.perf.VideoComponentsFeature
import com.forbidad4tieba.hook.feature.privacy.CrashReportBlockFeature
import com.forbidad4tieba.hook.feature.privacy.MsaoaidsecBlockFeature
import com.forbidad4tieba.hook.feature.share.ImageViewerNativeShareFeature
import com.forbidad4tieba.hook.feature.share.ShareTrackingParamCleanerFeature
import com.forbidad4tieba.hook.feature.ui.AutoLoadMoreFeature
import com.forbidad4tieba.hook.feature.ui.AutoRefreshFeature
import com.forbidad4tieba.hook.feature.ui.CollectionSearchFeature
import com.forbidad4tieba.hook.feature.ui.NativeOfflineTrialFeature
import com.forbidad4tieba.hook.feature.ui.NativeOfflineFavoriteArchiveFeature
import com.forbidad4tieba.hook.feature.ui.NativeOfflineTrialViewerFeature
import com.forbidad4tieba.hook.feature.ui.CommentAvatarDirectProfileFeature
import com.forbidad4tieba.hook.feature.ui.CommentAvatarDirectProfileHook
import com.forbidad4tieba.hook.feature.ui.DefaultOriginalImageFeature
import com.forbidad4tieba.hook.feature.ui.DefaultLzlEarliestFeature
import com.forbidad4tieba.hook.feature.ui.LzlFontScaleFeature
import com.forbidad4tieba.hook.feature.ui.LzlStyleFeature
import com.forbidad4tieba.hook.feature.ui.FirstLikePopupBlockFeature
import com.forbidad4tieba.hook.feature.ui.ForumNativeTopShiftBlockFeature
import com.forbidad4tieba.hook.feature.ui.FreeCopyCommentInjectionFeature
import com.forbidad4tieba.hook.feature.ui.FreeCopyNativeFeature
import com.forbidad4tieba.hook.feature.ui.HistorySearchFeature
import com.forbidad4tieba.hook.feature.ui.HomeBottomTabAutoHideFeature
import com.forbidad4tieba.hook.feature.ui.HomeFeedPromptBarBlockFeature
import com.forbidad4tieba.hook.feature.ui.RecommendSearchBoxFeature
import com.forbidad4tieba.hook.feature.ui.HomeSideBarSettingsEntryFeature
import com.forbidad4tieba.hook.feature.ui.HomeTabFeature
import com.forbidad4tieba.hook.feature.ui.HomeTabRedDotBlockFeature
import com.forbidad4tieba.hook.feature.ui.HomeTopBarRightSlotFeature
import com.forbidad4tieba.hook.feature.ui.HomeTopTabAutoHideFeature
import com.forbidad4tieba.hook.feature.ui.ImageViewerSwipeEnterForumBlockFeature
import com.forbidad4tieba.hook.feature.ui.InputMemeBarBlockFeature
import com.forbidad4tieba.hook.feature.ui.MainTabBottomFeature
import com.forbidad4tieba.hook.feature.ui.PublishEntryFeature
import com.forbidad4tieba.hook.feature.ui.MsgTabDefaultNotifyFeature
import com.forbidad4tieba.hook.feature.ui.NotificationGuideBlockFeature
import com.forbidad4tieba.hook.feature.ui.PbBottomEnterBarHotTopicGuideFeature
import com.forbidad4tieba.hook.feature.ui.PbBottomEnterBarStableFeature
import com.forbidad4tieba.hook.feature.ui.PbTopEnterBarBlockFeature
import com.forbidad4tieba.hook.feature.ui.PbFloorDecorationsFeature
import com.forbidad4tieba.hook.feature.ui.PbCommentAutoLoadFeature
import com.forbidad4tieba.hook.feature.ui.PbDisableGestureFontScaleFeature
import com.forbidad4tieba.hook.feature.ui.PbLikeAutoReplyFeature
import com.forbidad4tieba.hook.feature.ui.UpgradePopWindowBlockFeature
import com.forbidad4tieba.hook.feature.ui.SystemSplashFeature
import com.forbidad4tieba.hook.feature.ui.LaunchSplashFeature
import com.forbidad4tieba.hook.feature.ui.liquidglass.BottomTabLiquidGlassFeature
import com.forbidad4tieba.hook.feature.ui.liquidglass.PostReplyLiquidGlassFeature
import com.forbidad4tieba.hook.feature.web.EnterForumWebFeature
import com.forbidad4tieba.hook.feature.web.FollowedTabWebFeature
import com.forbidad4tieba.hook.feature.web.HelpCenterFooterBlockFeature
import com.forbidad4tieba.hook.feature.web.HomeSideBarWebBlockFeature
import com.forbidad4tieba.hook.feature.web.MineTabWebBlockFeature
import com.forbidad4tieba.hook.feature.web.plainUrlDirectBrowserFeature
import com.forbidad4tieba.hook.symbol.model.HookSymbols
import com.forbidad4tieba.hook.ui.SettingsMenuFeature
import com.forbidad4tieba.hook.feature.perf.YyBackgroundFeature
import com.forbidad4tieba.hook.feature.perf.SwanPreloadFeature
import com.forbidad4tieba.hook.feature.perf.AiImageCreationFeature

/** Explicit registration order is the only composition policy here. */
internal object FeatureCatalog {
    val definitions: List<FeatureDefinition> = listOf(
        SystemSplashFeature,
        LaunchSplashFeature,
        UpgradePopWindowBlockFeature,
        HomeFeedPromptBarBlockFeature,
        CrashReportBlockFeature,
        MsaoaidsecBlockFeature,
        CloudHotUpdateEarlyTitanFeature,
        FreeCopyCommentInjectionFeature,
        FreeCopyNativeFeature,
        FirstLikePopupBlockFeature,
        NotificationGuideBlockFeature,
        TiebaHostLogFeature,
        PublishEntryFeature,
        StrategyAdStaticFeature,
        HomeTopTabAutoHideFeature,
        HomeBottomTabAutoHideFeature,
        HomeTabRedDotBlockFeature,
        BottomTabLiquidGlassFeature,
        PostReplyLiquidGlassFeature,
        PostPageAdAbFeature,
        PerformanceFeature,
        AbTestOptFeature,
        CloudHotUpdateBlockFeature,
        VideoComponentsFeature,
        YyBackgroundFeature,
        SwanPreloadFeature,
        AiImageCreationFeature,
        CloudDialogFeature,
        HelpCenterFooterBlockFeature,
        AccountListDedupFeature,
        MineTabWebBlockFeature,
        HomeSideBarWebBlockFeature,
        FollowedTabWebFeature,
        ImageViewerNativeShareFeature,
        DefaultOriginalImageFeature,
        NativeOfflineTrialViewerFeature,
        DefaultLzlEarliestFeature,
        LzlStyleFeature,
        LzlFontScaleFeature,
        ImageViewerSwipeEnterForumBlockFeature,
        SettingsMenuFeature,
        HomeSideBarSettingsEntryFeature,
        PbBottomEnterBarStableFeature,
        PbBottomEnterBarHotTopicGuideFeature,
        PbTopEnterBarBlockFeature,
        PbFloorDecorationsFeature,
        PbScrollPoolFeature,
        FeedAdFeature,
        BannerAdFeature,
        PostAdFeature,
        ForumPageAdBlockFeature,
        StrategyAdSymbolsFeature,
        HomeBottomEasterEggAdFeature,
        PbEarlyAdBlockFeature,
        PbFirstFloorRecommendBlockFeature,
        PbSimilarRecommendFeature,
        PbAdRequestBlockFeature,
        PbFallingAdFeature,
        HomeTabFeature,
        MainTabBottomFeature,
        SearchBoxTextAdFeature,
        RecommendSearchBoxFeature,
        HomeTopBarRightSlotFeature,
        EnterForumWebFeature,
        plainUrlDirectBrowserFeature { context, userId -> CommentAvatarDirectProfileHook.openUserId(context, userId) },
        ForumNativeTopShiftBlockFeature,
        AutoRefreshFeature,
        AutoLoadMoreFeature,
        PbCommentAutoLoadFeature,
        PbDisableGestureFontScaleFeature,
        PbLikeAutoReplyFeature,
        InputMemeBarBlockFeature,
        MsgTabDefaultNotifyFeature,
        PrivateReadReceiptBlockFeature,
        CollectionSearchFeature,
        NativeOfflineTrialFeature,
        NativeOfflineFavoriteArchiveFeature,
        HistorySearchFeature,
        ShareTrackingParamCleanerFeature,
        ReplyVisibilityProbeFeature,
        ReplyServerResponseLogFeature,
        AgreeServerResponseLogFeature,
        FeedInfoLogFeature,
        CommentAvatarDirectProfileFeature,
        CommentLevelFilterFeature,
        CommentShortcutFeature,
    )

    fun shouldHandleProcess(processName: String): Boolean =
        shouldInstallAttachHook(processName) || !staticPlan(processName).isEmpty()

    fun shouldInstallAttachHook(processName: String): Boolean =
        HookProcess.isVideoPlaybackProcess(processName)

    fun staticPlan(processName: String): HookInstallPlan =
        plan(FeaturePhase.STATIC, processName, null, SettingsSnapshot.bootstrap())

    fun postAttachPlan(processName: String, symbols: HookSymbols, settings: SettingsSnapshot): HookInstallPlan =
        plan(FeaturePhase.POST_ATTACH, processName, symbols, settings)

    fun postAttachImmediatePlan(processName: String, symbols: HookSymbols, settings: SettingsSnapshot): HookInstallPlan =
        plan(FeaturePhase.POST_ATTACH, processName, symbols, settings, deferred = false)

    fun postAttachDeferredPlan(processName: String, symbols: HookSymbols, settings: SettingsSnapshot): HookInstallPlan =
        plan(FeaturePhase.POST_ATTACH, processName, symbols, settings, deferred = true)

    fun symbolPlan(processName: String, symbols: HookSymbols, settings: SettingsSnapshot): HookInstallPlan =
        plan(FeaturePhase.SYMBOL, processName, symbols, settings)

    fun symbolImmediatePlan(processName: String, symbols: HookSymbols, settings: SettingsSnapshot): HookInstallPlan =
        plan(FeaturePhase.SYMBOL, processName, symbols, settings, deferred = false)

    fun symbolDeferredPlan(processName: String, symbols: HookSymbols, settings: SettingsSnapshot): HookInstallPlan =
        plan(FeaturePhase.SYMBOL, processName, symbols, settings, deferred = true)

    private fun plan(
        phase: FeaturePhase,
        processName: String,
        symbols: HookSymbols?,
        settings: SettingsSnapshot,
        deferred: Boolean? = null,
    ): HookInstallPlan {
        val context = HookInstallContext(processName, symbols)
        val entries = ArrayList<HookInstallEntry>()
        for (definition in definitions) {
            if (definition.phase == phase && (deferred == null || definition.deferAfterLaunch == deferred)) {
                entries.addAll(definition.entries(context, settings))
            }
        }
        return HookInstallPlan(processName, phase.diagnosticName, entries)
    }
}
