package com.forbidad4tieba.hook.config

import com.forbidad4tieba.hook.config.TabPreferences.BottomTabSelection
import com.forbidad4tieba.hook.config.TabPreferences.HOME_TOP_TAB_LEGACY_RECOMMEND_KEYS
import com.forbidad4tieba.hook.config.TabPreferences.HomeTopTabSelection
import com.forbidad4tieba.hook.config.TabPreferences.KEY_HOME_TOP_TAB_DISABLED_KEYS
import com.forbidad4tieba.hook.config.ReplyPreferences.MAX_REPLY_VISIBILITY_PROBE_INTERVAL_MS
import com.forbidad4tieba.hook.config.ReplyPreferences.MAX_REPLY_VISIBILITY_PROBE_MAX_ATTEMPTS
import com.forbidad4tieba.hook.config.ModelScoreSettings.MIN_MODEL_SCORE_STATS_POST_LIMIT
import com.forbidad4tieba.hook.config.ReplyPreferences.MIN_REPLY_VISIBILITY_PROBE_INTERVAL_MS
import com.forbidad4tieba.hook.config.ReplyPreferences.MIN_REPLY_VISIBILITY_PROBE_MAX_ATTEMPTS
import com.forbidad4tieba.hook.config.TabPreferences.normalizeBottomTabSelection
import com.forbidad4tieba.hook.config.FreeCopyPreferences.normalizeFreeCopyPostModes
import com.forbidad4tieba.hook.config.ModelScoreSettings.parseModelScoreAutoPercentiles
import com.forbidad4tieba.hook.config.ModelScoreSettings.parseModelScoreThresholds
import com.forbidad4tieba.hook.config.TabPreferences.readHomeTopTabDisabledKeys

/** Derives runtime state without reading storage, publishing settings, or applying policy effects. */
internal object EffectiveSettingsPolicy {
    fun derive(
        p: UserSettings,
        capabilities: HostCapabilities,
        remote: RemoteSettingsPolicy,
        previous: SettingsSnapshot? = null,
    ): SettingsEvaluation {
        val restrictedUnlocked =
            AccountPreferences.RESTRICTED_FEATURES_UNLOCKED.read(p) && !remote.restrictedFeaturesLocked

        fun featureBoolean(setting: BooleanPreference): Boolean =
            setting.read(p) && capabilities.isAvailable(setting.key)

        fun restrictedBoolean(setting: BooleanPreference): Boolean =
            restrictedUnlocked && featureBoolean(setting)

        val adBlockMasterConfigured = restrictedUnlocked && AdPreferences.BLOCK_AD.read(p)
        val adBlockEnabled = adBlockMasterConfigured && capabilities.isAvailable(AdPreferences.BLOCK_AD.key)
        fun adBlockChildBoolean(setting: BooleanPreference): Boolean =
            adBlockEnabled && featureBoolean(setting)
        val cloudDialogAdBlockEnabled = adBlockMasterConfigured &&
            capabilities.isAvailable(AdPreferences.BLOCK_AD_CLOUD_DIALOGS.key)
        val cloudDialogWhitelistEnabled =
            cloudDialogAdBlockEnabled && AdPreferences.BLOCK_AD_CLOUD_DIALOGS.read(p)

        val performanceOptimizationEnabled = restrictedBoolean(PerformancePreferences.ENABLE_PERFORMANCE_OPTIMIZATION)
        fun performanceChildBoolean(setting: BooleanPreference): Boolean =
            restrictedUnlocked && performanceOptimizationEnabled && featureBoolean(setting)

        val customPostFilterEnabled = featureBoolean(PostFilterPreferences.ENABLE_CUSTOM_POST_FILTER)
        fun customPostFilterChildBoolean(setting: BooleanPreference): Boolean =
            customPostFilterEnabled && featureBoolean(setting)

        val freeCopyEnabled = featureBoolean(FreeCopyPreferences.ENABLE_FREE_COPY)
        fun freeCopyChildBoolean(setting: BooleanPreference): Boolean =
            freeCopyEnabled && featureBoolean(setting)
        val imageMediaEnabled = ImageMediaPreferences.isMasterConfigured(p) &&
            capabilities.isAvailable(ImageMediaPreferences.ENABLE_IMAGE_MEDIA.key)
        fun imageMediaChildBoolean(setting: BooleanPreference): Boolean =
            imageMediaEnabled && featureBoolean(setting)
        val safetyRequested = imageMediaEnabled && ImageMediaPreferences.SAFE_UPLOAD_STRIP_METADATA.read(p)
        val safetyEnabled = safetyRequested && capabilities.isAvailable(ImageMediaPreferences.KEY_SAFE_UPLOAD_STRIP_METADATA)
        val freeCopyPostModes = normalizeFreeCopyPostModes(
            postButtonEnabled = freeCopyChildBoolean(FreeCopyPreferences.FREE_COPY_POST_BODY),
            longPressEnabled = freeCopyChildBoolean(FreeCopyPreferences.FREE_COPY_POST_LONG_PRESS),
        )
        val lzlStyle = if (featureBoolean(LzlStylePreferences.ENABLED)) LzlStylePreferences.readStyle(p) else null
        val lzlFontScalePercent = if (
            LzlStylePreferences.ENABLED.read(p) &&
            capabilities.isAvailable(com.forbidad4tieba.hook.symbol.model.HookFeatureKey.LZL_FONT_SCALE)
        ) {
            LzlStylePreferences.readFontScalePercent(p)
        } else {
            LzlStylePreferences.DEFAULT_FONT_SCALE_PERCENT
        }

        val postForumKeywordFilterEnabled = customPostFilterChildBoolean(PostFilterPreferences.FILTER_POST_FORUM_KEYWORD)
        val postContentKeywordFilterEnabled = customPostFilterChildBoolean(PostFilterPreferences.FILTER_POST_CONTENT_KEYWORD)
        val postUserIdFilterEnabled = customPostFilterChildBoolean(PostFilterPreferences.FILTER_POST_USER_ID)
        val postUserIdList = if (postUserIdFilterEnabled) {
            PostFilterPreferences.parseUserIdList(PostFilterPreferences.FILTER_POST_USER_ID_LIST.read(p))
        } else {
            emptySet()
        }
        val commentFilterEnabled = featureBoolean(CommentFilterPreferences.ENABLE)
        fun commentFilterChildBoolean(setting: BooleanPreference): Boolean =
            commentFilterEnabled && featureBoolean(setting)

        val commentBlockedUserIds = if (postUserIdFilterEnabled &&
            featureBoolean(PostFilterPreferences.FILTER_POST_USER_ID_COMMENTS)
        ) {
            postUserIdList.mapNotNull { it.toLongOrNull() }.filter { it > 0L }.toSet()
        } else {
            emptySet()
        }
        val postModelScoreFilterEnabled = customPostFilterEnabled &&
            restrictedBoolean(PostFilterPreferences.FILTER_POST_MODEL_SCORE)
        val tabCustomizationEnabled = TabCustomizationPreferences.isEnabled(p)
        val homeTopTabsCustomEnabled = tabCustomizationEnabled && featureBoolean(TabPreferences.CUSTOM_HOME_TOP_TABS)
        val homeTopTabSelection = if (homeTopTabsCustomEnabled) {
            val disabledKeys = readHomeTopTabDisabledKeys(p)
            val rawSelection = TabPreferences.legacyHomeTopTabSelection(disabledKeys)
            if (featureBoolean(TabPreferences.HOME_TOP_TAB_FIXED_ENABLED)) {
                TabPreferences.fixedHomeTopTabSelection(
                    TabPreferences.fixedHomeTopTabKeys(TabPreferences.readFixedHomeTopTabs(p)), disabledKeys,
                )
            } else if (p.contains(KEY_HOME_TOP_TAB_DISABLED_KEYS) || rawSelection.hasEnabledTab()) {
                rawSelection
            } else {
                rawSelection.copy(
                    recommendEnabled = true,
                    disabledKeys = rawSelection.disabledKeys - HOME_TOP_TAB_LEGACY_RECOMMEND_KEYS,
                )
            }
        } else {
            HomeTopTabSelection(
                materialEnabled = false,
                recommendEnabled = false,
                liveEnabled = false,
                followedEnabled = false,
                disabledKeys = emptySet(),
            )
        }
        val bottomTabsCustomEnabled = tabCustomizationEnabled && featureBoolean(TabPreferences.CUSTOM_BOTTOM_TABS)
        val floatingBottomBarEnabled = BottomTabLiquidGlassPreferences.isEnabled(p)
        var normalizedBottomTabs: BottomTabSelection? = null
        val bottomTabSelection = if (bottomTabsCustomEnabled) {
            val raw = BottomTabSelection(
                homeEnabled = TabPreferences.BOTTOM_TAB_HOME.read(p),
                enterForumEnabled = TabPreferences.BOTTOM_TAB_ENTER_FORUM.read(p),
                retailStoreEnabled = TabPreferences.BOTTOM_TAB_RETAIL_STORE.read(p),
                messageEnabled = TabPreferences.BOTTOM_TAB_MESSAGE.read(p),
                mineEnabled = TabPreferences.BOTTOM_TAB_MINE.read(p),
            )
            normalizeBottomTabSelection(raw).also { normalized ->
                if (normalized != raw) normalizedBottomTabs = normalized
            }
        } else {
            BottomTabSelection(
                homeEnabled = false,
                enterForumEnabled = false,
                retailStoreEnabled = false,
                messageEnabled = false,
                mineEnabled = false,
            )
        }

        val snapshot = SettingsSnapshot(
            areRestrictedFeaturesUnlocked = restrictedUnlocked,
            isAdBlockEnabled = adBlockEnabled,
            isFeedAdBlockEnabled = adBlockChildBoolean(AdPreferences.BLOCK_AD_FEED),
            isPostPageAdBlockEnabled = adBlockChildBoolean(AdPreferences.BLOCK_AD_POST_PAGE),
            isForumPageAdBlockEnabled = adBlockChildBoolean(AdPreferences.BLOCK_AD_FORUM_PAGE),
            isStrategyAdBlockEnabled = adBlockChildBoolean(AdPreferences.BLOCK_AD_STRATEGY),
            isSearchBoxTextAdBlockEnabled = adBlockChildBoolean(AdPreferences.BLOCK_AD_SEARCH_BOX_TEXT),
            isHomeTopBarAdBlockEnabled = adBlockChildBoolean(AdPreferences.BLOCK_AD_HOME_TOP_BAR),
            isMineTabWebAdBlockEnabled = adBlockChildBoolean(AdPreferences.BLOCK_AD_MINE_TAB_WEB),
            isHomeSideBarWebAdBlockEnabled = adBlockChildBoolean(AdPreferences.BLOCK_AD_HOME_SIDE_BAR_WEB),
            isHomeBottomEasterEggAdBlockEnabled = adBlockChildBoolean(AdPreferences.BLOCK_AD_HOME_BOTTOM_EASTER_EGG),
            isCloudDialogAdBlockEnabled = cloudDialogAdBlockEnabled,
            isCloudDialogWhitelistEnabled = cloudDialogWhitelistEnabled,
            isHomeTopTabsCustomEnabled = homeTopTabsCustomEnabled,
            isHomeTopTabMaterialEnabled = homeTopTabSelection.materialEnabled,
            isHomeTopTabRecommendEnabled = homeTopTabSelection.recommendEnabled,
            isHomeTopTabLiveEnabled = homeTopTabSelection.liveEnabled,
            isHomeTopTabFollowedEnabled = homeTopTabSelection.followedEnabled,
            homeTopTabDisabledKeys = homeTopTabSelection.disabledKeys,
            isHomeTopTabFixedEnabled = homeTopTabSelection.fixedEnabled,
            homeTopTabFixedKeys = homeTopTabSelection.fixedKeys,
            isHomeTabAutoHideEnabled = tabCustomizationEnabled && featureBoolean(TabPreferences.AUTO_HIDE_HOME_TAB),
            isHomeTabRedDotHidden = featureBoolean(TabPreferences.HIDE_HOME_TAB_RED_DOT),
            isInputMemeBarHidden = featureBoolean(ExtensionPreferences.HIDE_INPUT_MEME_BAR),
            isBottomTabsCustomEnabled = bottomTabsCustomEnabled,
            isBottomTabHomeEnabled = bottomTabSelection.homeEnabled,
            isBottomTabEnterForumEnabled = bottomTabSelection.enterForumEnabled,
            isBottomTabRetailStoreEnabled = bottomTabSelection.retailStoreEnabled,
            isBottomTabMessageEnabled = bottomTabSelection.messageEnabled,
            isBottomTabMineEnabled = bottomTabSelection.mineEnabled,
            isFloatingBottomBarEnabled = floatingBottomBarEnabled,
            bottomTabLiquidGlass = if (floatingBottomBarEnabled) {
                BottomTabLiquidGlassPreferences.read(p)
            } else {
                BottomTabLiquidGlassConfig.DEFAULT
            },
            isEnterForumWebFilterEnabled = adBlockChildBoolean(ExtensionPreferences.FILTER_ENTER_FORUM_WEB),
            isOpenWebLinkInSystemBrowserEnabled = featureBoolean(ExtensionPreferences.OPEN_WEB_LINK_IN_SYSTEM_BROWSER),
            isAutoRefreshDisabled = featureBoolean(ExtensionPreferences.DISABLE_AUTO_REFRESH),
            isPbGestureFontScaleDisabled = featureBoolean(ExtensionPreferences.DISABLE_PB_GESTURE_FONT_SCALE),
            isPbDoubleClickLikeDisabled = featureBoolean(ExtensionPreferences.DISABLE_PB_DOUBLE_CLICK_LIKE),
            lzlStyle = lzlStyle,
            isDefaultLzlEarliestEnabled = lzlStyle == LzlStyle.OLD && featureBoolean(LzlStylePreferences.DEFAULT_EARLIEST),
            lzlFontScalePercent = lzlFontScalePercent,
            isAutoLoadMoreEnabled = featureBoolean(ExtensionPreferences.ENABLE_AUTO_LOAD_MORE),
            isFreeCopyEnabled = freeCopyEnabled,
            isFreeCopyPostBodyEnabled = freeCopyPostModes.postButtonEnabled,
            isFreeCopyPostLongPressEnabled = freeCopyPostModes.longPressEnabled,
            isFreeCopyCommentInjectionEnabled = freeCopyChildBoolean(FreeCopyPreferences.FREE_COPY_COMMENT_INJECTION),
            isFreeCopyCommentDialogEnabled = freeCopyChildBoolean(FreeCopyPreferences.FREE_COPY_COMMENT_DIALOG),
            isPbLikeAutoReplyEnabled = restrictedBoolean(ReplyPreferences.ENABLE_PB_LIKE_AUTO_REPLY),
            isCommentAvatarDirectProfileEnabled =
                restrictedBoolean(ReplyPreferences.ENABLE_COMMENT_AVATAR_DIRECT_PROFILE),
            pbLikeAutoReplyText = if (restrictedBoolean(ReplyPreferences.ENABLE_PB_LIKE_AUTO_REPLY)) {
                ReplyPreferences.PB_LIKE_AUTO_REPLY_TEXT.read(p)?.trim().orEmpty()
            } else {
                ""
            },
            isReplyVisibilityProbeEnabled = restrictedBoolean(ReplyPreferences.VERIFY_REPLY_AFTER_POST),
            replyVisibilityProbeMaxAttempts = ReplyPreferences.REPLY_VISIBILITY_PROBE_MAX_ATTEMPTS.read(p).coerceIn(
                MIN_REPLY_VISIBILITY_PROBE_MAX_ATTEMPTS,
                MAX_REPLY_VISIBILITY_PROBE_MAX_ATTEMPTS,
            ),
            replyVisibilityProbeIntervalMs = ReplyPreferences.REPLY_VISIBILITY_PROBE_INTERVAL_MS.read(p).coerceIn(
                MIN_REPLY_VISIBILITY_PROBE_INTERVAL_MS,
                MAX_REPLY_VISIBILITY_PROBE_INTERVAL_MS,
            ),
            isDefaultNotifyTabEnabled = featureBoolean(ExtensionPreferences.DEFAULT_NOTIFY_TAB),
            simpleToggles = SimpleToggle.enabledBy(p, capabilities),
            isAutoSignInEnabled = restrictedBoolean(AccountPreferences.ENABLE_AUTO_SIGN_IN),
            isCleanShareTrackingParamsEnabled = featureBoolean(ExtensionPreferences.CLEAN_SHARE_TRACKING_PARAMS),
            isCustomPostFilterEnabled = customPostFilterEnabled,
            isAdSdkComponentsDisabled = performanceChildBoolean(PerformancePreferences.DISABLE_AD_SDK_COMPONENTS),
            isVideoPreloadDisabled = performanceChildBoolean(PerformancePreferences.DISABLE_VIDEO_COMPONENTS),
            isYyBackgroundDisabled = performanceChildBoolean(PerformancePreferences.DISABLE_YY_BACKGROUND),
            isSwanPreloadDisabled = performanceChildBoolean(PerformancePreferences.DISABLE_SWAN_PRELOAD),
            isSmallAppPreloadDisabled = performanceChildBoolean(PerformancePreferences.DISABLE_SMALL_APP_PRELOAD),
            isAiImageCreationDisabled = performanceChildBoolean(PerformancePreferences.DISABLE_AI_IMAGE_CREATION),
            isPerformanceOptimizationEnabled = performanceOptimizationEnabled,
            isCookieSyncDedupEnabled = performanceChildBoolean(PerformancePreferences.COOKIE_SYNC_DEDUP),
            isAbFlagsOptimized = performanceChildBoolean(PerformancePreferences.OPTIMIZE_AB_FLAGS),
            isCloudHotUpdateBlocked = performanceChildBoolean(PerformancePreferences.BLOCK_CLOUD_HOT_UPDATE),
            isPrivateReadReceiptInvisibleEnabled = restrictedBoolean(AccountPreferences.PRIVATE_READ_RECEIPT_INVISIBLE),
            isPostVoteFilterEnabled = customPostFilterChildBoolean(PostFilterPreferences.FILTER_POST_VOTE),
            isPostVideoFilterEnabled = customPostFilterChildBoolean(PostFilterPreferences.FILTER_POST_VIDEO),
            isPostReplyFilterEnabled = customPostFilterChildBoolean(PostFilterPreferences.FILTER_POST_REPLY),
            isPostHotFilterEnabled = customPostFilterChildBoolean(PostFilterPreferences.FILTER_POST_HOT),
            isPostGoodsFilterEnabled = customPostFilterChildBoolean(PostFilterPreferences.FILTER_POST_GOODS),
            isPostGameBookingFilterEnabled = customPostFilterChildBoolean(PostFilterPreferences.FILTER_POST_GAME_BOOKING),
            isPostHelpFilterEnabled = customPostFilterChildBoolean(PostFilterPreferences.FILTER_POST_HELP),
            isPostScoreFilterEnabled = customPostFilterChildBoolean(PostFilterPreferences.FILTER_POST_SCORE),
            isPostLotteryFilterEnabled = customPostFilterChildBoolean(PostFilterPreferences.FILTER_POST_LOTTERY),
            isPostLiveFilterEnabled = customPostFilterChildBoolean(PostFilterPreferences.FILTER_POST_LIVE),
            isPostRecommendForumFilterEnabled = customPostFilterChildBoolean(PostFilterPreferences.FILTER_POST_RECOMMEND_FORUM),
            isPostUnfollowedForumFilterEnabled = customPostFilterChildBoolean(PostFilterPreferences.FILTER_POST_UNFOLLOWED_FORUM),
            isPostForumKeywordFilterEnabled = postForumKeywordFilterEnabled,
            postForumKeywordList = if (postForumKeywordFilterEnabled) {
                PostFilterPreferences.forumRules.read(p, previous?.postForumKeywordList)
            } else {
                KeywordRules.EMPTY
            },
            isPostContentKeywordFilterEnabled = postContentKeywordFilterEnabled,
            postContentKeywordList = if (postContentKeywordFilterEnabled) {
                PostFilterPreferences.contentRules.read(p, previous?.postContentKeywordList)
            } else {
                KeywordRules.EMPTY
            },
            isPostModelScoreFilterEnabled = postModelScoreFilterEnabled,
            isPostUserIdFilterEnabled = postUserIdFilterEnabled,
            postUserIdList = postUserIdList,
            postModelScoreThresholds = if (postModelScoreFilterEnabled) {
                parseModelScoreThresholds(PostFilterPreferences.FILTER_POST_MODEL_SCORE_THRESHOLDS.read(p))
            } else {
                emptyList()
            },
            postModelScoreAutoPercentiles = if (postModelScoreFilterEnabled) {
                parseModelScoreAutoPercentiles(PostFilterPreferences.FILTER_POST_MODEL_SCORE_AUTO_PERCENTILES.read(p))
            } else {
                emptyMap()
            },
            postModelScoreStatsPostLimit = PostFilterPreferences.FILTER_POST_MODEL_SCORE_STATS_POST_LIMIT.read(p).coerceAtLeast(MIN_MODEL_SCORE_STATS_POST_LIMIT),
            commentLevelFilter = CommentLevelFilterSettings(
                enabled = commentFilterChildBoolean(CommentFilterPreferences.LEVEL_ENABLE),
                minimumLevel = CommentFilterPreferences.MINIMUM_LEVEL.read(p).coerceIn(
                    CommentFilterPreferences.MIN_LEVEL, CommentFilterPreferences.MAX_LEVEL,
                ),
                keepWithReplies = CommentFilterPreferences.KEEP_WITH_REPLIES.read(p),
                skipNested = CommentFilterPreferences.SKIP_NESTED.read(p),
                contentKeywords = if (commentFilterChildBoolean(CommentFilterPreferences.CONTENT_KEYWORD_ENABLE)) {
                    CommentFilterPreferences.contentRules.read(p, previous?.commentLevelFilter?.contentKeywords)
                } else {
                    KeywordRules.EMPTY
                },
                blockedUserIds = commentBlockedUserIds,
            ),
            isCommentShortcutEnabled = commentFilterChildBoolean(CommentFilterPreferences.SHORTCUT),
            isPbTopEnterBarHidden = featureBoolean(ExtensionPreferences.HIDE_PB_TOP_ENTER_BAR),
            isPbSimilarRecommendFilterEnabled =
                (adBlockEnabled || performanceOptimizationEnabled) &&
                    featureBoolean(AdPreferences.FILTER_PB_SIMILAR_RECOMMEND),
            isPbFloorDecorationsDisabled = featureBoolean(ExtensionPreferences.DISABLE_PB_FLOOR_DECORATIONS) ||
                performanceChildBoolean(PerformancePreferences.DISABLE_PB_FLOOR_DECORATIONS),
            isPbScrollPoolOptimized = performanceChildBoolean(PerformancePreferences.OPTIMIZE_PB_SCROLL_POOL),
            isImageMediaEnabled = imageMediaEnabled,
            isDefaultOriginalImageEnabled = imageMediaChildBoolean(ImageMediaPreferences.DEFAULT_ORIGINAL_IMAGE),
            isPreferHighQualityImageEnabled = imageMediaChildBoolean(ImageMediaPreferences.PREFER_HIGH_QUALITY_IMAGE),
            isPreferOriginalUploadEnabled = imageMediaChildBoolean(ImageMediaPreferences.PREFER_ORIGINAL_UPLOAD) &&
                (!safetyRequested || safetyEnabled),
            isSafeUploadStripMetadataEnabled = safetyEnabled,
        )
        return SettingsEvaluation(snapshot, normalizedBottomTabs)
    }


}
