package com.forbidad4tieba.hook.core

/**
 * Stable target-app symbols that are intentionally kept out of obfuscation scanning.
 *
 * Allowed evidence:
 * - AndroidX / Android framework classes: public SDK or library APIs shipped by the host.
 * - Tieba public package classes: readable package names that have stayed stable across inspected
 *   host versions and are still verified by install-time class/method lookup.
 * - Version-risk host classes: readable package names used as anchors only. When one of these
 *   becomes ambiguous, obfuscated, or repeatedly missing, migrate that hook point into
 *   HookSymbolResolver and expose it through HookPoint[...] status instead of adding fallbacks here.
 *
 * Obfuscated classes, fields, methods, target resource IDs, and version-specific guesses do not
 * belong in this file.
 */
object StableTiebaHookPoints {
    // Host activity, tab, feed, forum, and post-browser view classes with readable package names.
    const val MAIN_TAB_ACTIVITY_CLASS = "com.baidu.tieba.tblauncher.MainTabActivity"
    const val FRAGMENT_TAB_HOST_CLASS = "com.baidu.tbadk.core.tabHost.FragmentTabHost"
    const val FRAGMENT_TAB_WIDGET_CLASS = "com.baidu.tbadk.core.tabHost.FragmentTabWidget"
    const val MAIN_TAB_BOTTOM_INDICATOR_CLASS = "com.baidu.tbadk.mainTab.MaintabBottomIndicator"
    const val MAIN_TAB_BOTTOM_OPT_INDICATOR_CLASS = "com.baidu.tbadk.mainTab.MainTabBottomOptIndicator"
    const val FEED_TEMPLATE_ADAPTER_CLASS = "com.baidu.tieba.feed.list.FeedTemplateAdapter"
    const val HOME_TEMPLATE_ADAPTER_CLASS = "com.baidu.tieba.homepage.personalize.HomeTemplateAdapter"
    const val FORUM_TEMPLATE_ADAPTER_CLASS = "com.baidu.tieba.forum.template.FrsTemplateAdapter"
    const val FORUM_FEED_FRAGMENT_CLASS = "com.baidu.tieba.forum.tab.FrsFeedFragment"
    const val TEMPLATE_ADAPTER_CLASS = "com.baidu.tieba.feed.list.TemplateAdapter"
    const val FEED_CARD_VIEW_CLASS = "com.baidu.tieba.feed.card.FeedCardView"
    const val FEED_CARD_REPLY_VIEW_CLASS = "com.baidu.tieba.feed.component.CardReplyView"
    const val FEED_CARD_VOTE_VIEW_CLASS = "com.baidu.tieba.feed.component.CardVoteView"
    const val FEED_CARD_INPUT_GUIDE_VIEW_CLASS = "com.baidu.tieba.feed.component.CardInputGuideView"
    const val FEED_CARD_PIC_VIEW_CLASS = "com.baidu.tieba.feed.component.CardPicView"
    const val FEED_CARD_ORIGIN_MOUNT_VIEW_CLASS =
        "com.baidu.tieba.feed.component.mount.CardOriginMountView"
    const val FORUM_ACTIVITY_CLASS = "com.baidu.tieba.forum.ForumActivity"
    const val HOME_SWIPE_REFRESH_LAYOUT_CLASS =
        "com.baidu.tieba.homepage.personalize.bigday.BigdaySwipeRefreshLayout"
    const val FORUM_BOTTOM_SHEET_VIEW_CLASS =
        "com.baidu.tieba.forum.widget.TbBottomSheetView"
    const val FORUM_BOTTOM_SHEET_SETUP_METHOD = "setup"
    const val FORUM_BOTTOM_SHEET_SMOOTH_INIT_GETTER = "getSmoothInit"
    const val FORUM_BOTTOM_SHEET_MAX_SCROLL_GETTER = "getMaxScroll"
    const val TYPE_ADAPTER_CLASS = "com.baidu.adp.widget.ListView.TypeAdapter"
    const val RECYCLER_VIEW_TYPE_ADAPTER_CLASS =
        "com.baidu.adp.widget.ListView.RecyclerViewTypeAdapter"
    const val TYPE_ADAPTER_VIEW_HOLDER_CLASS = "$TYPE_ADAPTER_CLASS\$ViewHolder"
    const val BD_LIST_VIEW_CLASS = "com.baidu.adp.widget.ListView.BdListView"
    const val BD_RECYCLER_VIEW_CLASS = "com.baidu.adp.widget.ListView.BdRecyclerView"
    const val BD_TYPE_RECYCLER_VIEW_CLASS = "com.baidu.adp.widget.ListView.BdTypeRecyclerView"
    const val PB_FIRST_FLOOR_RECOMMEND_ADAPTER_CLASS =
        "com.baidu.tieba.pb.widget.adapter.PbFirstFloorRecommendAdapter"
    const val PB_FIRST_FLOOR_RECOMMEND_DATA_CLASS =
        "com.baidu.tieba.pb.data.PbFirstFloorRecommendData"
    const val PB_FIRST_FLOOR_DOUBLE_CLICK_ANIMATION_CLASS =
        "com.baidu.tieba.pb.PbFirstFloorDoubleClickAnimation"
    const val PB_LEGACY_HEADER_BUSINESS_KT_CLASS =
        "com.baidu.tieba.pb.legacy.header.LegacyHeaderBusinessKt"
    const val PB_POST_DATA_CLASS = "com.baidu.tieba.tbadkcore.data.PostData"
    const val PB_COMMON_WEB_VIEW_CLASS =
        "com.baidu.tieba.pb.pb.main.view.PbCommonWebView"

    // PB page and comment UI classes. These are version-risk anchors; hook-specific methods still
    // need structural verification or HookSymbolResolver status when they are not stable by name.
    const val PB_ACTIVITY_CLASS = "com.baidu.tieba.pb.pb.main.PbActivity"
    const val PB_ABS_ACTIVITY_CLASS = "com.baidu.tieba.pb.pb.main.AbsPbActivity"
    const val PB_COMMENT_FLOAT_ACTIVITY_CLASS = "com.baidu.tieba.pb.pb.main.PbCommentFloatActivity"
    const val PB_FRAGMENT_CLASS = "com.baidu.tieba.pb.pb.main.PbFragment"
    const val PB_ITEM_FRAME_VIEW_CLASS = "com.baidu.tieba.pb.view.ItemFrameView"
    const val PB_ITEM_RELATIVE_VIEW_CLASS = "com.baidu.tieba.pb.view.ItemRelativeView"
    const val PB_EXTENSION_PB_VIEW_CLASS = "com.baidu.tieba.pb.widget.view.ExtensionPbView"
    const val PB_SUB_PB_LAYOUT_CLASS = "com.baidu.tieba.pb.sub.view.SubPbLayout"
    const val PB_PAGE_BROWSER_RECYCLER_VIEW_CLASS =
        "com.baidu.tieba.pb.pagebrowser.ui.PageBrowserRecyclerView"
    const val PB_COMMENT_RECYCLER_VIEW_CLASS =
        "com.baidu.tieba.pb.pagebrowser.comment.ui.CommentRecyclerView"
    const val PB_COMMENT_FLOOR_VIEW_CLASS =
        "com.baidu.tieba.pb.pagebrowser.comment.floor.CommentFloorView"
    const val PB_COMMENT_FLOOR_USER_VIEW_CLASS =
        "com.baidu.tieba.pb.pagebrowser.comment.floor.user.CommentFloorUserView"
    const val PB_COMMENT_FLOOR_CONTENT_VIEW_CLASS =
        "com.baidu.tieba.pb.pagebrowser.comment.floor.content.CommentFloorContentView"
    const val PB_COMMENT_FLOOR_SUB_FULL_VIEW_CLASS =
        "com.baidu.tieba.pb.pagebrowser.comment.floor.sub.subfloor.CommentFloorSubFloorFullView"
    val PB_PAGE_BROWSER_DOUBLE_CLICK_OWNERS = listOf(
        PB_COMMENT_FLOOR_VIEW_CLASS,
        PB_COMMENT_FLOOR_CONTENT_VIEW_CLASS,
        PB_COMMENT_FLOOR_SUB_FULL_VIEW_CLASS,
    )
    const val PB_COMMENT_FLOOR_SUB_VIEW_CLASS =
        "com.baidu.tieba.pb.pagebrowser.comment.floor.sub.CommentFloorSubView"
    const val PB_THREAD_SKIN_VIEW_CLASS = "com.baidu.tieba.pb.ThreadSkinView"
    const val THEME_BUBBLE_DATA_CLASS = "com.baidu.tieba.tbadkcore.data.ThemeBubbleData"
    const val TB_PAGE_CONTEXT_CLASS = "com.baidu.tbadk.TbPageContext"
    const val TBCLIENT_SKIN_INFO_CLASS = "tbclient.SkinInfo"
    const val PB_REPLY_TITLE_VIEW_HOLDER_CLASS =
        "com.baidu.tieba.pb.pb.main.PbReplyTitleViewHolder"
    const val PB_FALLING_VIEW_CLASS = "com.baidu.tieba.pb.view.PbFallingView"

    // tbadk core widgets and utilities that are referenced by public package/class names.
    const val AGREE_VIEW_CLASS = "com.baidu.tbadk.core.view.AgreeView"
    const val AGREE_DATA_CLASS = "com.baidu.tieba.tbadkcore.data.AgreeData"
    const val METHOD_SET_AGREE_SOURCE = "setAgreeSource"
    const val PB_NEW_INPUT_CONTAINER_CLASS = "com.baidu.tbadk.editortools.pb.PbNewInputContainerV2"
    const val MESSAGE_RED_DOT_VIEW_CLASS = "com.baidu.tbadk.core.view.MessageRedDotView"
    const val SUB_PB_REPLY_ADAPTER_CLASS =
        "com.baidu.tieba.pb.pb.sub.adapter.SubPbReplyAdapter"
    const val NEW_SUB_PB_ACTIVITY_CLASS = "com.baidu.tieba.pb.pb.sub.NewSubPbActivity"
    const val SUB_PB_VIEW_CLASS = "com.baidu.tieba.pb.pb.sub.SubPbView"
    const val UBS_AB_TEST_HELPER_CLASS = "com.baidu.tbadk.abtest.UbsABTestHelper"
    const val SKIN_MANAGER_CLASS = "com.baidu.tbadk.core.util.SkinManager"
    const val EM_MANAGER_CLASS = "com.baidu.tbadk.core.elementsMaven.EMManager"
    const val CORE_DIALOG_ROUND_LINEAR_LAYOUT_CLASS = "com.baidu.tbadk.core.dialog.RoundLinearLayout"

    // Home page anchors. Class names are readable, but method/field details should stay in
    // HookSymbolResolver unless the host exposes a stable public method name.
    const val HOME_PERSONALIZE_PAGE_VIEW_CLASS =
        "com.baidu.tieba.homepage.personalize.PersonalizePageView"
    const val REC_PERSONALIZE_MODEL_CLASS =
        "com.baidu.tieba.homepage.personalize.model.RecPersonalizePageModel"
    const val LOW_SCORE_SCHEDULER_CLASS = "com.baidu.tieba.parser.LowScoreScheduler"
    const val HOME_SEARCH_BOX_OWNER_CLASS =
        "com.baidu.tieba.homepage.personalize.PersonalizeHeaderViewController"
    const val HOME_PRELOAD_CONFIG_PARSER_CLASS =
        "com.baidu.tieba.homepage.switchs.HomePreloadMoreConfigParser"
    const val HOME_SCROLL_TAB_BAR_LAYOUT_CLASS =
        "com.baidu.tieba.homepage.framework.indicator.ScrollTabBarLayout"
    const val HOME_FIXED_APP_BAR_LAYOUT_CLASS =
        "com.baidu.tieba.homepage.framework.indicator.FixedAppBarLayout"
    const val HOME_SLIDING_INDEX_TAB_VIEW_CLASS =
        "com.baidu.tieba.homepage.framework.indicator.SlidingIndexTabView"

    // Host widgets plus AndroidX / support-library classes bundled by the host.
    const val TB_SEARCH_BOX_VIEW_CLASS = "com.baidu.tbadk.widget.TbSearchBoxView"
    const val CUSTOM_VIEW_PAGER_CLASS = "com.baidu.tbadk.widget.CustomViewPager"
    const val VIEW_PAGER_CLASS = "androidx.viewpager.widget.ViewPager"
    const val RECYCLER_VIEW_CLASS = "androidx.recyclerview.widget.RecyclerView"
    const val RECYCLER_VIEW_POOL_CLASS = "$RECYCLER_VIEW_CLASS\$RecycledViewPool"
    const val TB_LIST_TEXT_VIEW_CLASS = "com.baidu.tbadk.widget.TbListTextView"
    const val CONSTRAIN_IMAGE_GROUP_CLASS = "com.baidu.tbadk.widget.layout.ConstrainImageGroup"
    const val CONSTRAIN_IMAGE_LAYOUT_CLASS = "com.baidu.tbadk.widget.layout.ConstrainImageLayout"
    const val NESTED_SCROLLING_WEB_VIEW_CLASS =
        "com.baidu.tieba.browser.webview.scroll.NestedScrollingWebView"
    const val TB_SINGLETON_CLASS = "com.baidu.tbadk.TbSingleton"
    const val PB_BOTTOM_ENTER_BAR_VIEW_CLASS =
        "com.baidu.tieba.pb.pb.main.underlayer.PbBottomEnterBarView"
    const val PB_HOT_TOPIC_GUIDE_VIEW_CLASS =
        "com.baidu.tieba.pb.pb.main.underlayer.PbHotTopicGuideView"
    const val PB_VIEW_UTIL_KT_CLASS = "com.baidu.tieba.pb.pb.main.underlayer.PbViewUtilKt"
    const val CARD_FORUM_HEAD_LAYOUT_CLASS = "com.baidu.card.view.CardForumHeadLayout"
    const val TB_ANIMATION_TIP_VIEW_CLASS = "com.baidu.tieba.core.widget.TbAnimationTipView"
    const val SPRITE_ANIMATION_TIP_MANAGER_CLASS =
        "com.baidu.tieba.statemachine.animationtip.SpriteAnimationTipManager"
    const val GALLERY_SWIPE_LAYOUT_CLASS = "com.baidu.tbadk.coreExtra.view.GallerySwipeLayout"
    const val MULTI_IMAGE_VIEW_CLASS = "com.baidu.tbadk.coreExtra.view.MultiImageView"
    const val IMAGE_VIEWER_ACTIVITY_CLASS = "com.baidu.tieba.image.ImageViewerActivity"
    const val MSG_CENTER_CONTAINER_VIEW_MODEL_CLASS =
        "com.baidu.tieba.immessagecenter.msgtab.ui.vm.MsgCenterContainerViewModel"
    const val MSG_TAB_SIDE_NAVIGATION_ADAPTER_CLASS =
        "com.baidu.tieba.immessagecenter.msgtab.ui.adapter.MsgTabSideNavigationAdapter"
    const val COLLECT_TAB_ACTIVITY_CLASS = "com.baidu.tieba.myCollection.CollectTabActivity"
    const val COLLECTION_THREAD_FRAGMENT_CLASS = "com.baidu.tieba.myCollection.ThreadFragment"
    const val PB_HISTORY_ACTIVITY_CLASS = "com.baidu.tieba.myCollection.history.PbHistoryActivity"
    const val TBADK_CORE_APPLICATION_CLASS = "com.baidu.tbadk.core.TbadkCoreApplication"
    const val TB_LOG_MANAGER_CLASS = "com.baidu.tieba.log.TbLogManager"
    const val TB_LOG_MANAGER_LEVEL_CLASS = "$TB_LOG_MANAGER_CLASS\$Level"
    const val NAVIGATION_BAR_CLASS = "com.baidu.tbadk.core.view.NavigationBar"
    const val NAV_CONTROL_ALIGN_CLASS = "$NAVIGATION_BAR_CLASS\$ControlAlign"

    // Miscellaneous host anchors used by small, focused feature hooks. Treat newly drifting entries
    // as candidates for HookSymbolResolver-backed HookPoint[...] reporting.
    const val HOME_TAB_BAR_RIGHT_SLOT_CLASS =
        "com.baidu.tieba.homepage.personalize.view.HomeTabBarRightSlot"
    const val HOME_FEED_PROMPT_BAR_CONTROLLER_CLASS =
        "com.baidu.tieba.homepage.personalize.controller.FeedPromptBarController"
    const val HOME_FEED_PERSONALIZE_BAR_CONTROLLER_CLASS =
        "com.baidu.tieba.homepage.personalize.controller.FeedPersonalizeBarController"
    const val NETWORK_CLASS = "com.baidu.tbadk.core.util.NetWork"
    const val TB_CONFIG_CLASS = "com.baidu.tbadk.TbConfig"
    const val ACCOUNT_DATA_CLASS = "com.baidu.tbadk.core.data.AccountData"
    const val ACCOUNT_STORAGE_CLASS = "com.baidu.tbadk.core.account.AccountStorage"
    const val SWITCH_MANAGER_CLASS = "com.baidu.adp.lib.featureSwitch.SwitchManager"
    const val MESSAGE_MANAGER_CLASS = "com.baidu.adp.framework.MessageManager"
    const val MESSAGE_CLASS = "com.baidu.adp.framework.message.Message"
    const val CUSTOM_MESSAGE_CLASS = "com.baidu.adp.framework.message.CustomMessage"
    const val PERSON_INFO_ACTIVITY_CONFIG_CLASS =
        "com.baidu.tbadk.core.atomData.PersonInfoActivityConfig"
    const val PERSON_POLYMERIC_ACTIVITY_CONFIG_CLASS =
        "com.baidu.tbadk.core.atomData.PersonPolymericActivityConfig"
    const val URL_MANAGER_CLASS = "com.baidu.tbadk.core.util.UrlManager"
    const val TB_WEB_VIEW_CLASS = "com.baidu.tieba.browser.TbWebView"
    const val HOME_SIDE_BAR_WEB_VIEW_CLASS = "com.baidu.tieba.sidebar.SideBarWebView"
    const val SIDEBAR_PERSON_INFO_BINDING_CLASS =
        "com.baidu.tieba.recommendfrs.databinding.SidePersonInfoViewBinding"
    const val TB_STACK_IMAGE_VIEW_CLASS = "com.baidu.tieba.feed.widget.TbStackImageView"
    const val AUTO_DEGRADE_TAG_VIEW_CLASS = "com.baidu.tieba.feed.widget.AutoDegradeTagView"
    const val CARD_SOCIAL_BAR_VIEW_CLASS = "com.baidu.tieba.feed.component.CardSocialBarView"
    const val SOCIAL_BAR_WRAPPER_CLASS = "com.baidu.tieba.compact.SocialBarWrapper"
    const val HEAD_IMAGE_VIEW_CLASS = "com.baidu.tbadk.core.view.HeadImageView"
    const val HEAD_PENDANT_VIEW_CLASS = "com.baidu.tbadk.core.view.HeadPendantView"
    const val HEAD_CUSTOM_IMAGE_VIEW_CLASS = "com.baidu.tbadk.core.view.HeadCustomImageView"
    const val CORE_META_DATA_CLASS = "com.baidu.tbadk.core.data.MetaData"
    const val DATA_META_DATA_CLASS = "com.baidu.tbadk.data.MetaData"
    const val HEAD_PENDANT_CLICKABLE_VIEW_CLASS =
        "com.baidu.tbadk.core.view.HeadPendantClickableView"
    const val CLICKABLE_HEADER_IMAGE_VIEW_CLASS =
        "com.baidu.tbadk.core.view.ClickableHeaderImageView"
    const val THREAD_DATA_CLASS = "com.baidu.tbadk.core.data.ThreadData"
    const val EM_TEXT_VIEW_CLASS = "com.baidu.tbadk.core.elementsMaven.view.EMTextView"
    const val TB_RICH_TEXT_VIEW_CLASS = "com.baidu.tbadk.widget.richText.TbRichTextView"
    const val TB_IMAGE_CLASS = "com.baidu.tbadk.widget.image.TbImage"

    // Method and field names that are readable public-like APIs on the stable classes above. Feature
    // hooks must still fail closed if the resolved owner/signature does not match expectations.
    const val METHOD_GET_VIEW = "getView"
    const val METHOD_SET_NEXT_PAGE = "setNextPage"
    const val METHOD_SET_BACKGROUND_RESOURCE = "setBackgroundResource"
    const val METHOD_SET_LIST = "setList"
    const val METHOD_GET_ITEM_VIEW_TYPE = "getItemViewType"
    const val METHOD_ON_CREATE_VIEW_HOLDER = "onCreateViewHolder"
    const val METHOD_ON_FILL_VIEW_HOLDER = "onFillViewHolder"
    const val METHOD_GET_TAB_WRAPPER = "getTabWrapper"
    const val METHOD_GET_CURRENT_TAB_TYPE = "getCurrentTabType"
    const val METHOD_IS_HOME_PRE_LOAD_MORE_OPT = "isHomePreLoadMoreOpt"
    const val METHOD_SET_GUIDE_VISIBILITY = "setGuideVisibility"
    const val METHOD_SET_GUIDE_TOUCHING = "setGuideTouching"
    const val METHOD_SET_URL_DATA = "setUrlData"
    const val METHOD_SET_ADD_SIZE = "setAddSize"
    const val METHOD_SET_LIVE_ROOM_ENTRANCE_BUTTON_VISIBILITY = "setLiveRoomEntranceButtonVisibility"
    const val METHOD_SET_RED_DOT_VISIBLE = "setRedDotVisible"
    const val METHOD_FIND_TYPE = "findType"
    const val METHOD_SEND_MESSAGE = "sendMessage"
    const val METHOD_GET_DATA = "getData"
    const val METHOD_GET_INPUT_VIEW = "getInputView"
    const val METHOD_GET_SEND_VIEW = "getSendView"
    const val METHOD_GET_CURRENT_ACCOUNT = "getCurrentAccount"
    const val METHOD_GET_ALL_ACCOUNT_DATA = "getAllAccountData"
    const val METHOD_GET_ID = "getID"
    const val METHOD_GET_INSTANCE = "getInstance"
    const val METHOD_GET_INST = "getInst"
    const val METHOD_DEAL_ONE_LINK = "dealOneLink"
    const val METHOD_DEAL_ONE_LINK_WITH_DIALOG = "dealOneLinkWithDialog"
    const val METHOD_SET_DATA = "setData"
    const val METHOD_GET_USER_ID = "getUserId"
    const val METHOD_ADD_POST_DATA = "addPostData"
    const val METHOD_POST_NET_DATA = "postNetData"
    const val METHOD_SET_NEED_TBS = "setNeedTbs"
    const val METHOD_SET_NEED_SIG = "setNeedSig"
    const val METHOD_LOG = "log"
    const val METHOD_LOG_INFO = "logI"
    const val METHOD_LOG_ERROR = "logE"
    const val FIELD_SERVER_ADDRESS = "SERVER_ADDRESS"
    const val FIELD_MARK_GET_STORE = "MARK_GETSTORE"

    // WebView subclasses observed under the followed tab; callers try each class and skip missing
    // entries rather than treating the whole feature as resolved by this list alone.
    val FOLLOWED_TAB_WEB_VIEW_CLASS_NAMES = arrayOf(
        TB_WEB_VIEW_CLASS,
        "com.baidu.tieba.browser.core.webview.base.BaseWebView",
        "com.baidu.tieba.browser.webview.monitor.MonitorWebView",
        "com.baidu.tieba.browser.webview.scroll.NestedScrollingWebView",
    )

    // Ad view anchors with readable class names. Data extraction/filtering symbols remain scanner
    // owned when they depend on method signatures or obfuscated models.
    val POST_AD_VIEW_CLASS_NAMES = arrayOf(
        "com.baidu.tieba.funad.view.AbsFeedAdxView",
        "com.baidu.tieba.recapp.lego.view.AdCardBaseView",
        "com.baidu.tieba.funad.view.TbAdVideoView",
        "com.baidu.tieba.feed.ad.compact.DelegateFunAdView",
        "com.baidu.tieba.pb.pb.main.view.PbImageAlaRecommendView",
        "com.baidu.tieba.core.widget.recommendcard.RecommendCardView",
    )
}
