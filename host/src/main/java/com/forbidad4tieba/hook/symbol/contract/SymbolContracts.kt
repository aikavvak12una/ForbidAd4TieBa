package com.forbidad4tieba.hook.symbol.contract

/** Explicit registration: a feature contributes its complete contract once. */
internal object SymbolContracts {
    val all: List<SymbolContract> = listOf(
        CommentFilterContract,
        NativeOfflineTrialContract,
        NativeOfflineFavoriteArchiveContract,
        CommentShortcutContract,
        PerformanceContract,
        AiImageCreationContract,
        VideoDisableContract,
        YyBackgroundContract,
        SwanPreloadContract,
        CrashReportContract,
        DefaultPopupsContract,
        ProfileContract,
        LoggingContract,
        PostPageAdContract,
        AdFamilyContract,
        HomeTabsContract,
        SettingsContract,
        FeedContract,
        BannerAdContract,
        CloudDialogContract,
        StrategyAdContract,
        HomeBottomEasterEggContract,
        SearchBoxContract,
        HomeAnchorsContract,
        HomeRightSlotContract,
        PbFallingContract,
        PbBottomBannerContract,
        PbTopEnterBarContract,
        InputMemeBarContract,
        PbEarlyAdContract,
        PbFirstFloorRecommendContract,
        PbAdRequestContract,
        PostAdDataContract,
        EnterForumContract,
        PlainUrlContract,
        PrivateReadReceiptContract,
        MountCardContract,
        MineTabWebContract,
        HomeSidebarContract,
        AutoSignInContract,
        ForumTopShiftContract,
        AutoRefreshContract,
        AutoLoadMoreContract,
        PbGestureScaleContract,
        PbLikeAutoReplyContract,
        CollectionContract,
        HistoryContract,
        MessageTabContract,
        LzlSortContract,
        LzlStyleContract,
        FreeCopyContract,
        MainTabsContract,
        OriginalImageContract,
        ImageSharingContract,
        ForumPageAdContract,
        ReplyLogContract,
        AgreeLogContract,
        ReplyVisibilityContract,
    )

    init {
        val keys = all.flatMap { it.fields }.map { it.cacheKey }
        require(keys.size == keys.distinct().size) { "A cached symbol has multiple owners" }
    }

    private val pointOwners = all.flatMap { it.pointOwners }.sortedByDescending { it.pattern.length }

    fun featuresForPoint(name: String): List<String> = pointOwners
        .firstOrNull { it.matches(name) }?.features.orEmpty()
}
