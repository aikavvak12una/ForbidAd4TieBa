package com.forbidad4tieba.hook.symbol.contract

/** Explicit registration: a feature contributes its complete contract once. */
internal object SymbolContracts {
    val all: List<SymbolContract> = listOf(
        CommentFilterContract,
        NativeOfflineTrialContract,
        NativeOfflineFavoriteArchiveContract,
        CommentShortcutContract,
        PerformanceContract,
        AbTestOptContract,
        CloudHotUpdateContract,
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
        PbSimilarRecommendContract,
        PbFloorDecorationsContract,
        PbScrollPoolContract,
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
        LzlFontScaleContract,
        FreeCopyContract,
        MainTabsContract,
        OriginalImageContract,
        ImageSharingContract,
        ForumPageAdContract,
        ReplyLogContract,
        AgreeLogContract,
        ReplyVisibilityContract,
    )

    val allFields: List<SymbolField<*>> = all.flatMap { it.fields }

    val fieldsByKey: Map<String, SymbolField<*>> = HashMap<String, SymbolField<*>>(allFields.size * 2).apply {
        for (field in allFields) {
            require(put(field.cacheKey, field) == null) { "A cached symbol has multiple owners: ${field.cacheKey}" }
        }
    }

    private val pointOwners = all.flatMap { it.pointOwners }.sortedByDescending { it.pattern.length }

    fun featuresForPoint(name: String): List<String> = pointOwners
        .firstOrNull { it.matches(name) }?.features.orEmpty()
}
