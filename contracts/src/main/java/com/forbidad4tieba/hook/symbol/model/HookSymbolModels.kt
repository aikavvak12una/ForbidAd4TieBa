package com.forbidad4tieba.hook.symbol.model

fun interface ScanLogger {
    fun log(line: String)
}

object HookFeatureState {
    const val FULL = "full"
    const val PARTIAL = "partial"
    const val DISABLED = "disabled"
    const val HARD_CODED = "hardcoded"
}

object ScanSupportState {
    const val SUPPORTED = "supported"
    const val UNSUPPORTED_VERSION = "unsupported_version"
    const val NON_OFFICIAL = "non_official"
    const val UNKNOWN = "unknown"
}

object HookFeatureKey {
    const val COMMENT_LEVEL_FILTER = "enable_comment_level_filter"
    const val BLOCK_AD = "block_ad"
    const val BLOCK_AD_FEED = "block_ad_feed"
    const val BLOCK_AD_POST_PAGE = "block_ad_post_page"
    const val BLOCK_AD_FORUM_PAGE = "block_ad_forum_page"
    const val BLOCK_AD_CLOUD_DIALOGS = "block_ad_cloud_dialogs"
    const val BLOCK_AD_STRATEGY = "block_ad_strategy"
    const val BLOCK_AD_SEARCH_BOX_TEXT = "block_ad_search_box_text"
    const val BLOCK_AD_HOME_TOP_BAR = "block_ad_home_top_bar"
    const val BLOCK_AD_MINE_TAB_WEB = "block_ad_mine_tab_web"
    const val BLOCK_AD_HOME_SIDE_BAR_WEB = "block_ad_home_side_bar_web"
    const val BLOCK_AD_HOME_BOTTOM_EASTER_EGG = "block_ad_home_bottom_easter_egg"
    const val FILTER_PB_SIMILAR_RECOMMEND = "filter_pb_similar_recommend"
    const val ENABLE_CUSTOM_POST_FILTER = "enable_custom_post_filter"

    const val SIMPLIFY_HOME_TOP_TABS = "simplify_home_tabs"
    const val FIXED_HOME_TOP_TABS = "home_top_tab_fixed_enabled"
    const val SIMPLIFY_BOTTOM_TABS = "simplify_bottom_tabs"
    const val HIDE_INPUT_MEME_BAR = "hide_input_meme_bar"
    const val HIDE_RECOMMEND_SEARCH_BOX = "hide_recommend_search_box"
    const val HIDE_PB_BOTTOM_BANNER = "hide_pb_bottom_enter_bar"
    const val HIDE_PB_TOP_ENTER_BAR = "hide_pb_top_enter_bar"
    const val DISABLE_PB_FLOOR_DECORATIONS = "disable_pb_floor_decorations"
    const val FILTER_ENTER_FORUM_WEB = "filter_enter_forum_web"
    const val OPEN_WEB_LINK_IN_SYSTEM_BROWSER = "open_web_link_in_system_browser"
    const val AUTO_LOAD_MORE = "enable_auto_load_more"
    const val ENABLE_PB_LIKE_AUTO_REPLY = "enable_pb_like_auto_reply"
    const val ENABLE_COMMENT_AVATAR_DIRECT_PROFILE = "enable_comment_avatar_direct_profile"
    const val DISABLE_AUTO_REFRESH = "disable_auto_refresh"
    const val COOKIE_SYNC_DEDUP = "force_host_performance_flags"
    const val OPTIMIZE_AB_FLAGS = "optimize_ab_flags"
    const val BLOCK_CLOUD_HOT_UPDATE = "block_cloud_hot_update"
    const val DISABLE_AD_SDK_COMPONENTS = "disable_ad_sdk_components"
    const val DISABLE_AI_IMAGE_CREATION = "disable_ai_image_creation"
    const val DISABLE_VIDEO_COMPONENTS = "disable_video_components"
    const val DISABLE_YY_BACKGROUND = "disable_yy_background"
    const val DISABLE_SWAN_PRELOAD = "disable_swan_preload"
    const val DISABLE_SMALL_APP_PRELOAD = "disable_small_app_preload"
    const val OPTIMIZE_PB_SCROLL_POOL = "optimize_pb_scroll_pool"
    const val DISABLE_PB_GESTURE_FONT_SCALE = "disable_pb_gesture_font_scale"
    const val DISABLE_PB_DOUBLE_CLICK_LIKE = "disable_pb_double_click_like"
    const val DISABLE_FORUM_NATIVE_TOP_SHIFT = "disable_forum_native_top_shift"
    const val FREE_COPY = "enable_free_copy"
    const val FREE_COPY_POST_BODY = "free_copy_post_body"
    const val FREE_COPY_POST_LONG_PRESS = "free_copy_post_long_press"
    const val FREE_COPY_COMMENT_INJECTION = "free_copy_comment_injection"
    const val FREE_COPY_COMMENT_DIALOG = "free_copy_comment_dialog"
    const val DEFAULT_NOTIFY_TAB = "default_notify_tab"
    const val IMAGE_MEDIA = "enable_image_media"
    const val DEFAULT_ORIGINAL_IMAGE = "enable_default_original_image"
    const val PREFER_HIGH_QUALITY_IMAGE = "prefer_high_quality_image"
    const val PREFER_ORIGINAL_UPLOAD = "prefer_original_upload"
    const val SAFE_UPLOAD_STRIP_METADATA = "safe_upload_strip_metadata"
    const val DEFAULT_LZL_EARLIEST = "default_lzl_earliest"
    const val LZL_STYLE = "enable_lzl_style"
    const val LZL_FONT_SCALE = "lzl_font_scale"
    const val COMMENT_SHORTCUT = "comment_filter_shortcut"
    const val AUTO_SIGN_IN = "enable_auto_sign_in"
    const val PRIVATE_READ_RECEIPT_INVISIBLE = "private_read_receipt_invisible"
    const val CLEAN_SHARE_TRACKING_PARAMS = "clean_share_tracking_params"
    const val VERIFY_REPLY_AFTER_POST = "verify_reply_after_post"
    const val BLOCK_FIRST_LIKE_POPUP = "block_first_like_popup"
    const val BLOCK_NOTIFICATION_GUIDE = "block_notification_guide"
    const val NATIVE_OFFLINE_TRIAL = "native_offline_trial"
    const val ARCHIVE_THREAD_ON_FAVORITE = "archive_thread_on_favorite"

    val orderedKeys = listOf(
        COMMENT_LEVEL_FILTER,
        BLOCK_AD,
        BLOCK_AD_FEED,
        BLOCK_AD_POST_PAGE,
        BLOCK_AD_FORUM_PAGE,
        BLOCK_AD_CLOUD_DIALOGS,
        BLOCK_AD_STRATEGY,
        BLOCK_AD_SEARCH_BOX_TEXT,
        BLOCK_AD_HOME_TOP_BAR,
        BLOCK_AD_MINE_TAB_WEB,
        BLOCK_AD_HOME_SIDE_BAR_WEB,
        BLOCK_AD_HOME_BOTTOM_EASTER_EGG,
        FILTER_PB_SIMILAR_RECOMMEND,
        ENABLE_CUSTOM_POST_FILTER,
        SIMPLIFY_HOME_TOP_TABS,
        FIXED_HOME_TOP_TABS,
        SIMPLIFY_BOTTOM_TABS,
        HIDE_INPUT_MEME_BAR,
        HIDE_RECOMMEND_SEARCH_BOX,
        HIDE_PB_BOTTOM_BANNER,
        HIDE_PB_TOP_ENTER_BAR,
        DISABLE_PB_FLOOR_DECORATIONS,
        FILTER_ENTER_FORUM_WEB,
        OPEN_WEB_LINK_IN_SYSTEM_BROWSER,
        AUTO_LOAD_MORE,
        ENABLE_PB_LIKE_AUTO_REPLY,
        ENABLE_COMMENT_AVATAR_DIRECT_PROFILE,
        DISABLE_AUTO_REFRESH,
        COOKIE_SYNC_DEDUP,
        OPTIMIZE_AB_FLAGS,
        BLOCK_CLOUD_HOT_UPDATE,
        DISABLE_AD_SDK_COMPONENTS,
        DISABLE_AI_IMAGE_CREATION,
        DISABLE_VIDEO_COMPONENTS,
        DISABLE_YY_BACKGROUND,
        DISABLE_SWAN_PRELOAD,
        DISABLE_SMALL_APP_PRELOAD,
        OPTIMIZE_PB_SCROLL_POOL,
        DISABLE_PB_GESTURE_FONT_SCALE,
        DISABLE_PB_DOUBLE_CLICK_LIKE,
        DISABLE_FORUM_NATIVE_TOP_SHIFT,
        FREE_COPY,
        FREE_COPY_POST_BODY,
        FREE_COPY_POST_LONG_PRESS,
        FREE_COPY_COMMENT_INJECTION,
        FREE_COPY_COMMENT_DIALOG,
        DEFAULT_NOTIFY_TAB,
        IMAGE_MEDIA,
        DEFAULT_ORIGINAL_IMAGE,
        PREFER_HIGH_QUALITY_IMAGE,
        PREFER_ORIGINAL_UPLOAD,
        SAFE_UPLOAD_STRIP_METADATA,
        DEFAULT_LZL_EARLIEST,
        LZL_STYLE,
        LZL_FONT_SCALE,
        COMMENT_SHORTCUT,
        AUTO_SIGN_IN,
        PRIVATE_READ_RECEIPT_INVISIBLE,
        CLEAN_SHARE_TRACKING_PARAMS,
        VERIFY_REPLY_AFTER_POST,
        BLOCK_FIRST_LIKE_POPUP,
        BLOCK_NOTIFICATION_GUIDE,
        NATIVE_OFFLINE_TRIAL,
        ARCHIVE_THREAD_ON_FAVORITE,
    )
}

data class HookFeatureStatus(
    val state: String = HookFeatureState.DISABLED,
    val missingCritical: List<String> = emptyList(),
    val missingOptional: List<String> = emptyList(),
) {
    fun isSupported(): Boolean = state != HookFeatureState.DISABLED
    fun isPartial(): Boolean = state == HookFeatureState.PARTIAL
}
