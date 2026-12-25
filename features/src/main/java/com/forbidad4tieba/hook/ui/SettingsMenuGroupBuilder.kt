package com.forbidad4tieba.hook.ui

import com.forbidad4tieba.hook.config.AccountPreferences
import com.forbidad4tieba.hook.config.BottomTabLiquidGlassPreferences
import com.forbidad4tieba.hook.config.FreeCopyPreferences
import com.forbidad4tieba.hook.config.ImageMediaPreferences
import com.forbidad4tieba.hook.config.ReplyPreferences
import com.forbidad4tieba.hook.config.AdPreferences
import com.forbidad4tieba.hook.config.ExtensionPreferences
import com.forbidad4tieba.hook.config.LzlStylePreferences
import com.forbidad4tieba.hook.config.PerformancePreferences
import com.forbidad4tieba.hook.config.TabPreferences
import com.forbidad4tieba.hook.config.PostFilterPreferences
import com.forbidad4tieba.hook.config.SimpleToggle
import com.forbidad4tieba.hook.config.CommentFilterPreferences

internal data class SettingsMenuGroupActions(
    val onAdBlock: (List<SwitchItem>) -> Unit,
    val onCustomPostFilter: (List<SwitchItem>) -> Unit,
    val onCommentLevelFilter: (List<SwitchItem>) -> Unit,
    val onCustomPostModelScore: () -> Unit,
    val onCustomPostFilterKeyword: () -> Unit,
    val onCustomPostFilterContentKeyword: () -> Unit,
    val onCustomPostFilterUserId: (List<SwitchItem>) -> Unit,
    val onCommentFilterKeyword: () -> Unit,
    val onPbLikeAutoReply: () -> Unit,
    val onFreeCopy: (List<SwitchItem>) -> Unit,
    val onImageMedia: (List<SwitchItem>) -> Unit,
    val onPerformanceOptimization: (List<SettingGroup>) -> Unit,
    val onAutoSignIn: () -> Unit,
    val onReplyVisibilityProbe: () -> Unit,
    val onTabCustomization: (List<SwitchItem>) -> Unit,
    val onHomeTopTab: () -> Unit,
    val onBottomTab: () -> Unit,
    val onBottomTabLiquidGlass: () -> Unit,
    val onNativeOfflineTrial: () -> Unit,
    val onLzlStyle: (List<SwitchItem>) -> Unit,
)

internal object SettingsMenuGroupBuilder {
    fun build(
        restrictedFeaturesUnlocked: Boolean,
        actions: SettingsMenuGroupActions,
    ): List<SettingGroup> {
        val adBlockItems = adBlockItems()
        val customPostFilterItems = customPostFilterItems(restrictedFeaturesUnlocked, actions)
        val contentBlockItems = contentBlockItems(restrictedFeaturesUnlocked, actions, adBlockItems, customPostFilterItems)
        val extensionItems = extensionItems(restrictedFeaturesUnlocked, actions)
        return listOf(
            SettingGroup(UiText.Settings.GROUP_CONTENT_BLOCK, contentBlockItems),
            SettingGroup(UiText.Settings.GROUP_UI_OPTIMIZE, uiOptimizeItems(actions)),
            SettingGroup(UiText.Settings.GROUP_EXTENSION, extensionItems),
        )
    }

    private fun adBlockItems(): List<SwitchItem> = listOf(
        SwitchItem(AdPreferences.BLOCK_AD_FEED),
        SwitchItem(AdPreferences.BLOCK_AD_POST_PAGE),
        SwitchItem(AdPreferences.BLOCK_AD_FORUM_PAGE),
        SwitchItem(AdPreferences.BLOCK_AD_CLOUD_DIALOGS),
        SwitchItem(AdPreferences.BLOCK_AD_STRATEGY),
        SwitchItem(AdPreferences.BLOCK_AD_SEARCH_BOX_TEXT),
        SwitchItem(AdPreferences.BLOCK_AD_HOME_TOP_BAR),
        SwitchItem(AdPreferences.BLOCK_AD_MINE_TAB_WEB),
        SwitchItem(AdPreferences.BLOCK_AD_HOME_SIDE_BAR_WEB),
        SwitchItem(AdPreferences.BLOCK_AD_HOME_BOTTOM_EASTER_EGG),
        SwitchItem(AdPreferences.FILTER_PB_SIMILAR_RECOMMEND),
        SwitchItem(ExtensionPreferences.FILTER_ENTER_FORUM_WEB),
    )

    private fun customPostFilterItems(
        restrictedFeaturesUnlocked: Boolean,
        actions: SettingsMenuGroupActions,
    ): List<SwitchItem> {
        val items = mutableListOf(
            SwitchItem(PostFilterPreferences.FILTER_POST_VOTE),
            SwitchItem(PostFilterPreferences.FILTER_POST_VIDEO),
            SwitchItem(PostFilterPreferences.FILTER_POST_LIVE),
            SwitchItem(PostFilterPreferences.FILTER_POST_REPLY),
            SwitchItem(PostFilterPreferences.FILTER_POST_HOT),
            SwitchItem(PostFilterPreferences.FILTER_POST_GOODS),
            SwitchItem(PostFilterPreferences.FILTER_POST_GAME_BOOKING),
            SwitchItem(PostFilterPreferences.FILTER_POST_HELP),
            SwitchItem(PostFilterPreferences.FILTER_POST_SCORE),
            SwitchItem(PostFilterPreferences.FILTER_POST_LOTTERY),
            SwitchItem(PostFilterPreferences.FILTER_POST_RECOMMEND_FORUM),
        )
        if (restrictedFeaturesUnlocked) {
            items.add(
                SwitchItem(
                    PostFilterPreferences.FILTER_POST_MODEL_SCORE,
                    actionIcon = UiText.Settings.ACTION_ICON_SETTINGS,
                    onActionClick = actions.onCustomPostModelScore,
                )
            )
        }
        items.add(SwitchItem(PostFilterPreferences.FILTER_POST_UNFOLLOWED_FORUM))
        items.add(
            SwitchItem(
                PostFilterPreferences.FILTER_POST_FORUM_KEYWORD,
                actionIcon = UiText.Settings.ACTION_ICON_SETTINGS,
                onActionClick = actions.onCustomPostFilterKeyword,
            )
        )
        items.add(
            SwitchItem(
                PostFilterPreferences.FILTER_POST_CONTENT_KEYWORD,
                actionIcon = UiText.Settings.ACTION_ICON_SETTINGS,
                onActionClick = actions.onCustomPostFilterContentKeyword,
            )
        )
        items.add(
            SwitchItem(
                PostFilterPreferences.FILTER_POST_USER_ID,
                actionIcon = UiText.Settings.ACTION_ICON_SETTINGS,
                onActionClick = {
                    actions.onCustomPostFilterUserId(listOf(SwitchItem(PostFilterPreferences.FILTER_POST_USER_ID_COMMENTS)))
                },
            )
        )
        return items
    }

    private fun contentBlockItems(
        restrictedFeaturesUnlocked: Boolean,
        actions: SettingsMenuGroupActions,
        adBlockItems: List<SwitchItem>,
        customPostFilterItems: List<SwitchItem>,
    ): List<SwitchItem> {
        val items = mutableListOf<SwitchItem>()
        val commentChildren = listOf(
            SwitchItem(CommentFilterPreferences.LEVEL_ENABLE),
            SwitchItem(CommentFilterPreferences.KEEP_WITH_REPLIES),
            SwitchItem(CommentFilterPreferences.SKIP_NESTED),
            SwitchItem(CommentFilterPreferences.SHORTCUT),
            SwitchItem(
                CommentFilterPreferences.CONTENT_KEYWORD_ENABLE,
                actionIcon = UiText.Settings.ACTION_ICON_SETTINGS,
                onActionClick = actions.onCommentFilterKeyword,
            ),
        )
        items.add(
            SwitchItem(
                CommentFilterPreferences.ENABLE,
                actionIcon = UiText.Settings.ACTION_ICON_SETTINGS,
                childPrefKeys = commentChildren.map { it.prefKey },
            ) {
                actions.onCommentLevelFilter(commentChildren)
            },
        )
        if (restrictedFeaturesUnlocked) {
            items.add(
                SwitchItem(
                    AdPreferences.BLOCK_AD,
                    actionIcon = UiText.Settings.ACTION_ICON_SETTINGS,
                    childPrefKeys = adBlockItems.map { it.prefKey },
                ) {
                    actions.onAdBlock(adBlockItems)
                }
            )
        }
        items.add(
            SwitchItem(
                PostFilterPreferences.ENABLE_CUSTOM_POST_FILTER,
                actionIcon = UiText.Settings.ACTION_ICON_SETTINGS,
                childPrefKeys = customPostFilterItems.map { it.prefKey } + PostFilterPreferences.FILTER_POST_USER_ID_COMMENTS.key,
            ) {
                actions.onCustomPostFilter(customPostFilterItems)
            }
        )
        return items
    }

    private fun extensionItems(
        restrictedFeaturesUnlocked: Boolean,
        actions: SettingsMenuGroupActions,
    ): List<SwitchItem> {
        val freeCopyItems = freeCopyItems()
        val imageMediaItems = imageMediaItems()
        val items = mutableListOf(
            SwitchItem(ExtensionPreferences.ENABLE_AUTO_LOAD_MORE),
            SwitchItem(
                LzlStylePreferences.ENABLED,
                actionIcon = UiText.Settings.ACTION_ICON_SETTINGS,
                actionContentDescription = UiText.Settings.LZL_STYLE_TITLE,
                childPrefKeys = listOf(LzlStylePreferences.DEFAULT_EARLIEST.key),
                onActionClick = { actions.onLzlStyle(listOf(SwitchItem(LzlStylePreferences.DEFAULT_EARLIEST))) },
            ),
            SwitchItem(
                BottomTabLiquidGlassPreferences.ENABLED_SETTING,
                actionIcon = UiText.Settings.ACTION_ICON_SETTINGS,
                actionContentDescription = UiText.Settings.BOTTOM_BAR_STYLE_TITLE,
                onActionClick = actions.onBottomTabLiquidGlass,
            ),
            SwitchItem(
                FreeCopyPreferences.ENABLE_FREE_COPY,
                actionIcon = UiText.Settings.ACTION_ICON_SETTINGS,
                childPrefKeys = freeCopyItems.map { it.prefKey },
                onActionClick = { actions.onFreeCopy(freeCopyItems) },
            ),
            SwitchItem(
                ImageMediaPreferences.ENABLE_IMAGE_MEDIA,
                actionIcon = UiText.Settings.ACTION_ICON_SETTINGS,
                actionContentDescription = UiText.Settings.IMAGE_MEDIA_LABEL,
                childPrefKeys = imageMediaItems.map { it.prefKey },
                onActionClick = { actions.onImageMedia(imageMediaItems) },
            ),
            SwitchItem(ExtensionPreferences.DISABLE_AUTO_REFRESH),
            SwitchItem(ExtensionPreferences.DISABLE_PB_GESTURE_FONT_SCALE),
            SwitchItem(ExtensionPreferences.DISABLE_PB_DOUBLE_CLICK_LIKE),
            *SimpleToggle.entries.filter { it.group == SimpleToggle.Group.EXTENSION }.map { toggle ->
                if (toggle == SimpleToggle.ARCHIVE_THREAD_ON_FAVORITE) {
                    SwitchItem(
                        toggle.preference,
                        actionIcon = UiText.Settings.ACTION_ICON_SETTINGS,
                        actionContentDescription = UiText.NativeOfflineTrial.TITLE,
                        actionEnabledWhenUnsupported = true,
                        onActionClick = actions.onNativeOfflineTrial,
                    )
                } else {
                    SwitchItem(toggle)
                }
            }.toTypedArray(),
            SwitchItem(ExtensionPreferences.OPEN_WEB_LINK_IN_SYSTEM_BROWSER),
        )
        if (restrictedFeaturesUnlocked) {
            items.add(
                1,
                SwitchItem(
                    ReplyPreferences.ENABLE_PB_LIKE_AUTO_REPLY,
                    actionIcon = UiText.Settings.ACTION_ICON_SETTINGS,
                    onActionClick = actions.onPbLikeAutoReply,
                )
            )
            items.add(
                SwitchItem(ReplyPreferences.ENABLE_COMMENT_AVATAR_DIRECT_PROFILE)
            )
            val performanceGroups = performanceGroups()
            items.add(
                SwitchItem(
                    PerformancePreferences.ENABLE_PERFORMANCE_OPTIMIZATION,
                    actionIcon = UiText.Settings.ACTION_ICON_SETTINGS,
                    childPrefKeys = performanceGroups.flatMap { it.items }.map { it.prefKey },
                ) {
                    actions.onPerformanceOptimization(performanceGroups)
                }
            )
            items.add(
                SwitchItem(
                    AccountPreferences.ENABLE_AUTO_SIGN_IN,
                    actionIcon = UiText.Settings.ACTION_ICON_SETTINGS,
                    actionContentDescription = UiText.AutoSignIn.RESULT_TITLE,
                    onActionClick = actions.onAutoSignIn,
                )
            )
            items.add(
                SwitchItem(AccountPreferences.PRIVATE_READ_RECEIPT_INVISIBLE)
            )
            items.add(
                SwitchItem(
                    ReplyPreferences.VERIFY_REPLY_AFTER_POST,
                    actionIcon = UiText.Settings.ACTION_ICON_SETTINGS,
                    onActionClick = actions.onReplyVisibilityProbe,
                )
            )
        }
        return items
    }

    private fun freeCopyItems(): List<SwitchItem> = listOf(
        SwitchItem(FreeCopyPreferences.FREE_COPY_POST_BODY),
        SwitchItem(FreeCopyPreferences.FREE_COPY_POST_LONG_PRESS),
        SwitchItem(FreeCopyPreferences.FREE_COPY_COMMENT_INJECTION),
        SwitchItem(FreeCopyPreferences.FREE_COPY_COMMENT_DIALOG),
    )

    private fun imageMediaItems(): List<SwitchItem> = listOf(
        SwitchItem(ImageMediaPreferences.DEFAULT_ORIGINAL_IMAGE),
        SwitchItem(ImageMediaPreferences.PREFER_HIGH_QUALITY_IMAGE),
        SwitchItem(ImageMediaPreferences.PREFER_ORIGINAL_UPLOAD),
        SwitchItem(ImageMediaPreferences.SAFE_UPLOAD_STRIP_METADATA),
    )

    private fun performanceGroups(): List<SettingGroup> = listOf(
        SettingGroup(
            UiText.Settings.GROUP_PERFORMANCE,
            listOf(
                SwitchItem(PerformancePreferences.COOKIE_SYNC_DEDUP),
                SwitchItem(PerformancePreferences.OPTIMIZE_AB_FLAGS),
                SwitchItem(PerformancePreferences.BLOCK_CLOUD_HOT_UPDATE),
                SwitchItem(PerformancePreferences.DISABLE_AD_SDK_COMPONENTS),
                SwitchItem(PerformancePreferences.DISABLE_VIDEO_COMPONENTS),
                SwitchItem(PerformancePreferences.DISABLE_YY_BACKGROUND),
                SwitchItem(PerformancePreferences.DISABLE_SWAN_PRELOAD),
                SwitchItem(PerformancePreferences.DISABLE_SMALL_APP_PRELOAD),
                SwitchItem(PerformancePreferences.DISABLE_AI_IMAGE_CREATION),
                SwitchItem(PerformancePreferences.OPTIMIZE_PB_SCROLL_POOL),
                SwitchItem(
                    AdPreferences.FILTER_PB_SIMILAR_RECOMMEND,
                    descriptionOverride = UiText.Settings.FILTER_PB_SIMILAR_RECOMMEND_PERF_DESC,
                ),
                SwitchItem(PerformancePreferences.DISABLE_PB_FLOOR_DECORATIONS),
            ),
        ),
    )

    private fun uiOptimizeItems(actions: SettingsMenuGroupActions): List<SwitchItem> {
        val tabItems = tabCustomizationItems(actions)
        return listOf(
            SwitchItem(
                TabPreferences.ENABLE_TAB_CUSTOMIZATION,
                actionIcon = UiText.Settings.ACTION_ICON_SETTINGS,
                actionContentDescription = UiText.Settings.TAB_CUSTOMIZATION_LABEL,
                childPrefKeys = tabItems.map { it.prefKey },
                onActionClick = { actions.onTabCustomization(tabItems) },
            ),
            SwitchItem(TabPreferences.HIDE_HOME_TAB_RED_DOT),
            *SimpleToggle.entries.filter { it.group == SimpleToggle.Group.UI_OPTIMIZE }.map(::SwitchItem).toTypedArray(),
            SwitchItem(ExtensionPreferences.HIDE_INPUT_MEME_BAR),
            SwitchItem(ExtensionPreferences.HIDE_PB_TOP_ENTER_BAR),
            SwitchItem(ExtensionPreferences.DISABLE_PB_FLOOR_DECORATIONS),
        )
    }

    private fun tabCustomizationItems(actions: SettingsMenuGroupActions): List<SwitchItem> = listOf(
        SwitchItem(
            TabPreferences.CUSTOM_HOME_TOP_TABS,
            actionIcon = UiText.Settings.ACTION_ICON_SETTINGS,
            actionContentDescription = UiText.Settings.SIMPLIFY_HOME_TAB_LABEL,
            onActionClick = actions.onHomeTopTab,
        ),
        SwitchItem(
            TabPreferences.CUSTOM_BOTTOM_TABS,
            actionIcon = UiText.Settings.ACTION_ICON_SETTINGS,
            actionContentDescription = UiText.Settings.SIMPLIFY_BOTTOM_TAB_LABEL,
            onActionClick = actions.onBottomTab,
        ),
        SwitchItem(TabPreferences.AUTO_HIDE_HOME_TAB),
    )

}
