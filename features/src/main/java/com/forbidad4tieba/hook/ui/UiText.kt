package com.forbidad4tieba.hook.ui

object UiText {
    object NativeOfflineTrial {
        const val TITLE = "帖子副本"
        const val HELP_TITLE = "帖子副本说明"
        fun helpSections() = listOf(
            "保存范围" to "收藏成功后，或重新进入已收藏的帖子时，保存当时仍可读取的首楼、已加载评论、楼中楼预览、作者资料和图片。继续浏览时增量保存，后续保存不会删除已有内容。副本不等于完整帖子",
            "不主动加载帖子内容" to "仅保存主动打开帖子、滚动评论或展开回复时由贴吧加载的内容。模块不会自动翻页、请求未浏览的评论、展开楼中楼或下载原图，也不会重新加载帖子。收藏后，为补齐已保存回复的缺失头像，可能进行有限的头像请求",
            "楼中楼" to "收藏前的外层预览，以及收藏时仍打开、能定位到数据的楼中楼展开页可以保存。已关闭且数据不再保留的展开页无法追溯。收藏后主动展开和继续加载的楼中楼会增量保存。",
            "图片与原图" to "图片从贴吧现有缓存保存，缓存缺失时可能暂时无法保存。收藏后主动点击“查看原图”并加载成功，会尝试保存原图；收藏前查看过的原图，仅在收藏时仍能定位且缓存文件未被清理时才能保存。不会为补齐图片主动下载原图。",
            "导出与隐私" to "单帖导出和帖子备份均不包含原始账号 ID、设备标识、本地路径和浏览设置；公开作者资料、正文、发帖时间和原始图片会保留；内容或图片元数据仍可能含敏感信息，分享前请检查。导出文件不是匿名文件",
            "存储与备份" to "副本保存在贴吧应用的私有数据目录，因此清除贴吧数据或卸载贴吧会导致副本丢失",
            "对浏览的影响" to "启用该功能后仅在帖子打开时轻量检测收藏状态；若在帖子保存完成前强制结束进程，可能造成尚未提交的增量丢失或者副本损坏",
        )
        const val AUTO_ARCHIVE_ON_FAVORITE_LABEL = "收藏时创建本地副本"
        const val AUTO_ARCHIVE_ON_FAVORITE_DESC = "保存收藏帖子已加载的内容到本地副本"
        const val ARCHIVE_CREATING = "正在创建副本"
        const val ARCHIVE_UPDATING = "将在浏览时更新副本"
        const val ARCHIVE_SAVING = "正在保存副本"
        const val OPEN_ORIGINAL = "打开原帖"
        const val LOADING = "正在读取副本…"
        const val UNKNOWN_FORUM = "未知"
        const val LIBRARY_HINT = "单帖空间按内容及关联图片估算，总空间包含数据库与历史数据。"
        fun libraryRow(replies: Int, images: Int, size: String) = "$replies 条回复 · $images 张图片 · $size"
        const val UNKNOWN_ARCHIVE_TIME = "未知"
        fun libraryUpdatedTime(updated: String) = "更新时间：$updated"
        fun librarySummary(count: Int, size: String) = "$count 个帖子 · 共 $size"
        fun threadActions(title: String, id: String) = "${savedThreadTitle(title, id)}的更多操作"
        const val SORT_LZ_ONLY = "只看楼主"
        const val NATIVE_SORT_ASC = "正序"
        const val NATIVE_SORT_DESC = "倒序"
        const val NATIVE_SORT_HOT = "热门"
        const val SUBFLOOR_SORT_EARLIEST = "最早"
        const val EXPORT_ZIP = "导出副本"
        const val IMPORT_ZIP = "导入副本"
        const val IMPORT_PICKER_FAILED = "未能打开副本文件选择器"
        const val IMPORT_FAILED = "无法导入此副本"
        const val IMPORT_SUCCEEDED = "副本已导入并与已保存内容合并"
        const val PORTABLE_TITLE = "本地副本"
        const val PORTABLE_BACK = "返回"
        const val READER_CLOSE = "关闭"
        const val PORTABLE_PARTIAL_NOTICE = "部分正文缺失或无法读取，仍可阅读其余已保存内容"
        const val PORTABLE_OPEN_IMAGE = "打开已存图片"
        const val PORTABLE_LINK_OFFLINE = "请联网后再打开此链接"
        const val PORTABLE_LINK_FAILED = "暂时无法打开此链接"
        const val PORTABLE_FORUM_STAFF = "吧务"
        const val PORTABLE_FORUM_MANAGER = "吧主"
        const val PORTABLE_SAVE_IMAGE = "保存图片"
        const val PORTABLE_IMAGE_SAVED = "图片已保存"
        const val PORTABLE_IMAGE_SAVE_FAILED = "图片保存失败"
        const val PORTABLE_ALL_REPLIES = "全部回复"
        const val PORTABLE_SORT = "回复排序"
        const val PORTABLE_THREAD_AUTHOR = "楼主"
        const val PORTABLE_REPLY_TO = "回复"
        const val PORTABLE_REPLY_SEPARATOR = " : "
        const val PORTABLE_FAILED = "无法打开本地副本"
        const val READER_JUMP = "跳页"
        const val READER_FONT = "字体大小"
        const val READER_SEARCH = "搜索评论"
        const val READER_SEARCH_HINT = "搜索副本全部评论"
        const val READER_SEARCH_EMPTY = "没有找到匹配的已保存评论"
        const val READER_SEARCH_LOADING = "正在搜索已保存评论…"
        const val READER_LOAD_FAILED = "加载失败，点按重试"
        const val READER_END = "已到末尾"
        fun readerEnd(count: Int) = "已到末尾，共保存 $count 条评论"
        const val READER_GO = "跳转"
        const val READER_PAGE_NUMBER = "页码"
        const val READER_FONT_FAILED = "字号设置保存失败"
        fun readerFontPercent(percent: Int) = "$percent%"
        const val READER_FONT_SCALE = "字号"
        const val READER_PHOTOS_ALL = "全部"
        const val READER_PHOTOS_AUTHOR_EMPTY = "尚未保存楼主的图片"
        fun readerJumpHint(count: Int) = "输入页码（1–$count，每页 24 条已保存回复）"
        fun readerSearchTitle(query: String) = "搜索：$query"
        fun readerSearchSource(floor: Int, subfloor: Boolean) =
            if (subfloor) "${portableSubfloorTitle(floor)} · 查看上下文" else "${portableFloor(floor)} · 查看上下文"
        const val OPEN_ACCOUNT_CHANGED = "账号已变化，请重新选择要打开的副本"
        const val UPDATE_ACCOUNT_CHANGED = "账号已变化，请重新选择要更新的副本"
        const val DELETE = "清空全部副本"
        const val DELETE_SINGLE = "删除此帖副本"
        const val MORE = "更多"
        const val VIEW_ORIGINAL = "查看原图"
        const val CANCEL = "取消"
        const val CONFIRM_DELETE = "将清空本设备上全部本地离线副本"
        const val CONFIRM_DELETE_SINGLE = "将删除本设备上这条帖子的所有版本副本，仅回收不再被其他帖子引用的图片和头像"
        const val NOT_AVAILABLE = "本地副本暂不可用；如刚升级模块，请重新扫描并重启贴吧"
        const val ACCOUNT_REQUIRED = "无法识别当前贴吧账号"
        const val NO_COPY = "本设备还没有已保存的离线帖子"
        const val UNSUPPORTED_POST = "未能创建该帖的本地副本"
        const val NO_CAPTURE = "没有收到可保存的普通帖首楼内容；旧副本不变"
        const val DELETED = "全部本地副本已清空"
        const val DELETED_SINGLE = "已删除该帖的本地副本"
        const val SAVE_FAILED = "保存本地副本失败，旧副本不变"
        const val OPEN_FAILED = "未能打开本地副本"
        const val DELETE_FAILED = "未能删除本地副本"
        const val DELETE_ACCOUNT_CHANGED = "账号已变化，请重新选择要删除的副本"
        const val ACTION_FAILED = "未能执行本地副本操作"
        const val EXPORT_SUCCEEDED = "离线副本已导出"
        const val EXPORT_FAILED = "导出离线副本失败"
        const val EXPORT_PICKER_FAILED = "未能打开导出位置选择器"
        const val EXPORT_IDENTITY_CHANGED = "账号已变化，请重新选择要导出的副本"
        const val EXPORT_FILENAME_FALLBACK = "tieba-thread"
        const val EXPORT_MISSING_IMAGE = "[图片未保存]"
        const val EXPORT_MISSING_CONTENT = "[内容未保存]"
        const val PORTABLE_EMOTICON = "表情"
        const val EXPORT_SUBPOSTS = "楼中楼"
        fun portableFloor(floor: Int) = "第${floor}楼"
        fun portableLocation(location: String) = "IP属地：$location"
        fun portableAgreeCount(count: Long) = "$count 次点赞"
        fun portableForumLevel(level: Int?, name: String?) = when {
            level == null -> name
            name == null -> "吧等级 $level"
            else -> "$level $name"
        }
        fun portableOpenProfile(nickname: String?) = if (nickname.isNullOrBlank()) "打开用户主页" else "打开 $nickname 的主页"
        fun portableSubfloorTitle(floor: Int?) = floor?.takeIf { it > 0 }?.let { "${it}楼的回复" } ?: EXPORT_SUBPOSTS
        fun portableSubfloorCount(count: Int) = "${count}条楼中楼"
        fun portableOpenSubfloor(count: Int) = "查看全部${count}条回复"
        fun portableImagePosition(index: Int, count: Int) = "$index/$count"
        fun portableForum(name: String) = if (name.endsWith("吧")) name else "${name}吧"
        fun exportFloor(floor: Int) = "楼层 $floor"
        fun savedSummary(replies: Int, subreplies: Int, images: Int) =
            "副本已保存，新增${replies.toLong() + subreplies}条评论（含${subreplies}条楼中楼回复），${images}张图片"
        fun savedThreadTitle(title: String, threadId: String) =
            title.ifBlank { "帖子 $threadId" }
    }

    object Settings {
        const val COMMENT_FILTER_LABEL = "屏蔽评论"
        const val COMMENT_FILTER_DESC = "按吧等级或内容规则屏蔽评论和楼中楼"
        const val COMMENT_LEVEL_FILTER_LABEL = "等级屏蔽"
        const val COMMENT_LEVEL_FILTER_DESC = "屏蔽低于指定吧等级的评论和楼中楼"
        const val COMMENT_MINIMUM_LEVEL_LABEL = "最低吧等级限制"
        const val COMMENT_MINIMUM_LEVEL_DESC = "设为 1 级时仅屏蔽未关注本吧的用户评论"
        fun commentMinimumLevel(value: Int): String = "$COMMENT_MINIMUM_LEVEL_LABEL：$value 级"
        const val COMMENT_KEEP_REPLIES_LABEL = "绕过含楼中楼的评论"
        const val COMMENT_KEEP_REPLIES_DESC = "含有楼中楼的评论不受等级限制"
        const val COMMENT_SKIP_NESTED_LABEL = "对楼中楼评论不生效"
        const val COMMENT_SKIP_NESTED_DESC = "楼中楼的内嵌预览和展开页均不受等级限制"
        const val COMMENT_KEYWORD_FILTER_LABEL = "评论屏蔽"
        const val COMMENT_KEYWORD_FILTER_DESC = "按关键词或正则匹配屏蔽评论"
        const val COMMENT_KEYWORD_FILTER_DIALOG_TITLE = COMMENT_KEYWORD_FILTER_LABEL
        const val COMMENT_KEYWORD_FILTER_GUIDE = "按规则屏蔽评论和楼中楼"
        const val COMMENT_LEVEL_SAVED = "评论等级屏蔽设置已保存"
        const val GROUP_CONTENT_BLOCK = "内容屏蔽"
        const val GROUP_UI_OPTIMIZE = "UI 净化"
        const val GROUP_PERFORMANCE = "性能优化"
        const val GROUP_EXTENSION = "扩展"
        const val GROUP_DEFAULT_ENABLED = "默认生效"
        const val DEFAULT_ENABLED_DESC = "默认启用的功能"
        const val SYSTEM_SPLASH_DARK_LABEL = "启动画面跟随系统深色模式（启用系统界面作用域以获得更好的效果）"
        const val BLOCK_AD_LABEL = "屏蔽广告"
        const val BLOCK_AD_DESC = "屏蔽开屏、信息流、帖子详情页、云弹窗等推广广告"
        const val BLOCK_AD_DIALOG_TITLE = BLOCK_AD_LABEL
        const val BLOCK_AD_SAVED = "屏蔽广告子功能配置已保存"
        const val BLOCK_AD_FEED_LABEL = "信息流广告"
        const val BLOCK_AD_FEED_DESC = "屏蔽首页信息流广告卡片、广告容器、活动推广横幅"
        const val BLOCK_AD_POST_PAGE_LABEL = "帖子页广告"
        const val BLOCK_AD_POST_PAGE_DESC = "屏蔽帖子详情页列表广告、广告请求、掉落广告和广告实验"
        const val BLOCK_AD_FORUM_PAGE_LABEL = "吧页面广告"
        const val BLOCK_AD_FORUM_PAGE_DESC = "屏蔽吧页面广告弹窗、动画浮层、顶部小应用入口、下拉后的整个「更多版块」和底部游戏推广"
        const val BLOCK_AD_STRATEGY_LABEL = "开屏与广告策略"
        const val BLOCK_AD_STRATEGY_DESC = "屏蔽开屏及首页推荐顶部广告，关闭免广告状态和广告策略开关"
        const val BLOCK_AD_SEARCH_BOX_TEXT_LABEL = "搜索框文字广告"
        const val BLOCK_AD_SEARCH_BOX_TEXT_DESC = "清空首页搜索框轮播推广文字"
        const val BLOCK_AD_HOME_TOP_BAR_LABEL = "首页顶部游戏推广"
        const val BLOCK_AD_HOME_TOP_BAR_DESC = "隐藏首页右上游戏、提示和红点槽位"
        const val BLOCK_AD_MINE_TAB_WEB_LABEL = "净化我的页面"
        const val BLOCK_AD_MINE_TAB_WEB_DESC = "隐藏我的页 Web 推广区块"
        const val BLOCK_AD_HOME_SIDE_BAR_WEB_LABEL = "净化首页侧边栏"
        const val BLOCK_AD_HOME_SIDE_BAR_WEB_DESC = "隐藏首页侧边栏 Web 推广与小应用区块"
        const val BLOCK_AD_HOME_BOTTOM_EASTER_EGG_LABEL = "首页悬浮广告"
        const val BLOCK_AD_HOME_BOTTOM_EASTER_EGG_DESC = "屏蔽首页底部倒计时彩蛋广告及视频素材预下载"
        const val FILTER_PB_SIMILAR_RECOMMEND_LABEL = "过滤相关推荐卡"
        const val FILTER_PB_SIMILAR_RECOMMEND_AD_DESC = "屏蔽帖子页首楼与评论区之间插入的相关推荐标题与推荐贴卡片"
        const val FILTER_PB_SIMILAR_RECOMMEND_PERF_DESC = "跳过帖子页首楼下方相关推荐卡的构建与图片、动画渲染，减少主线程布局与滚动开销"
        const val BLOCK_AD_CLOUD_DIALOGS_LABEL = "云弹窗屏蔽"
        const val BLOCK_AD_CLOUD_DIALOGS_DESC =
            "开启后仅放行已确认的正常业务弹窗\n*某些弹窗通知被误屏蔽时尝试关闭该功能，关闭时仍然会屏蔽已确认的基础广告弹窗"
        const val CUSTOM_POST_FILTER_LABEL = "信息流自定义屏蔽"
        const val CUSTOM_POST_FILTER_DESC = "按帖子类型或特征屏蔽首页和吧内信息流卡片"
        const val CUSTOM_POST_FILTER_VOTE_LABEL = "屏蔽投票帖"
        const val CUSTOM_POST_FILTER_VOTE_DESC = "屏蔽包含投票组件的帖子"
        const val CUSTOM_POST_FILTER_VIDEO_LABEL = "屏蔽视频帖"
        const val CUSTOM_POST_FILTER_VIDEO_DESC = "屏蔽视频类型帖子"
        const val CUSTOM_POST_FILTER_LIVE_LABEL = "屏蔽直播帖"
        const val CUSTOM_POST_FILTER_LIVE_DESC = "屏蔽信息流直播帖子"
        const val CUSTOM_POST_FILTER_REPLY_LABEL = "屏蔽回复帖"
        const val CUSTOM_POST_FILTER_REPLY_DESC = "屏蔽回复转发类帖子"
        const val CUSTOM_POST_FILTER_HOT_LABEL = "屏蔽热点"
        const val CUSTOM_POST_FILTER_HOT_DESC = "屏蔽推荐信息组件、实时热点和热门话题卡片"
        const val CUSTOM_POST_FILTER_GOODS_LABEL = "屏蔽带货帖"
        const val CUSTOM_POST_FILTER_GOODS_DESC = "屏蔽带商品链接组件的帖子"
        const val CUSTOM_POST_FILTER_GAME_BOOKING_LABEL = "屏蔽游戏/购买推广贴"
        const val CUSTOM_POST_FILTER_GAME_BOOKING_DESC = "屏蔽带游戏预约组件的帖子"
        const val CUSTOM_POST_FILTER_HELP_LABEL = "屏蔽求助/悬赏帖"
        const val CUSTOM_POST_FILTER_HELP_DESC = "屏蔽求助帖和悬赏互动帖子"
        const val CUSTOM_POST_FILTER_SCORE_LABEL = "屏蔽打分帖"
        const val CUSTOM_POST_FILTER_SCORE_DESC = "按打分帖特征屏蔽整张帖子卡片"
        const val CUSTOM_POST_FILTER_LOTTERY_LABEL = "屏蔽抽奖贴"
        const val CUSTOM_POST_FILTER_LOTTERY_DESC = "按抽奖卡片特征屏蔽整张帖子卡片"
        const val CUSTOM_POST_FILTER_RECOMMEND_FORUM_LABEL = "屏蔽可能感兴趣的吧"
        const val CUSTOM_POST_FILTER_RECOMMEND_FORUM_DESC = "整块屏蔽首页和吧内的推荐吧卡片"
        const val CUSTOM_POST_FILTER_UNFOLLOWED_FORUM_LABEL = "屏蔽未关注的吧"
        const val CUSTOM_POST_FILTER_UNFOLLOWED_FORUM_DESC = "仅屏蔽首页未关注吧的推荐帖，吧内不生效"
        const val CUSTOM_POST_FILTER_FORUM_KEYWORD_LABEL = "吧屏蔽"
        const val CUSTOM_POST_FILTER_FORUM_KEYWORD_DESC = "按关键词或正则屏蔽首页推荐帖"
        const val CUSTOM_POST_FILTER_CONTENT_KEYWORD_LABEL = "帖子屏蔽"
        const val CUSTOM_POST_FILTER_CONTENT_KEYWORD_DESC = "按关键词或正则屏蔽帖子"
        const val CUSTOM_POST_FILTER_USER_ID_LABEL = "用户屏蔽"
        const val CUSTOM_POST_FILTER_USER_ID_DESC = "添加用户资料页 ID，屏蔽首页和吧内该用户的帖子"
        const val CUSTOM_POST_FILTER_USER_ID_COMMENTS_LABEL = "同时屏蔽评论"
        const val CUSTOM_POST_FILTER_USER_ID_COMMENTS_DESC = "开启后同步屏蔽这些用户在帖子内的评论和楼中楼"
        const val CUSTOM_POST_FILTER_USER_ID_GUIDE = "输入用户资料页 ID，屏蔽首页和吧内该用户的帖子"
        const val CUSTOM_POST_FILTER_USER_ID_INPUT_LABEL = "可直接粘贴资料页复制的ID"
        const val CUSTOM_POST_FILTER_USER_ADD = "添加"
        const val CUSTOM_POST_FILTER_USER_REMOVE = "删除"
        const val CUSTOM_POST_FILTER_USER_QUERYING = "正在查询用户…"
        const val CUSTOM_POST_FILTER_USER_ADDED = "已添加"
        const val CUSTOM_POST_FILTER_USER_REMOVED = "已删除"
        const val CUSTOM_POST_FILTER_USER_EMPTY = "尚未添加屏蔽用户"
        const val CUSTOM_POST_FILTER_USER_INVALID_ID = "请输入一个有效的用户 ID "
        const val CUSTOM_POST_FILTER_USER_DUPLICATE = "该用户已在屏蔽名单中"
        const val CUSTOM_POST_FILTER_USER_FAILED = "未能识别用户，请检查 ID 或网络后重新添加"
        const val CUSTOM_POST_FILTER_USER_INVALID_RESPONSE = "返回的用户信息不完整或与 ID 不符，请重试"
        const val CUSTOM_POST_FILTER_USER_TIMEOUT = "识别超时，请重新添加"
        const val CUSTOM_POST_FILTER_USER_CANCELLED = "识别已取消，请重新添加"
        const val CUSTOM_POST_FILTER_USER_UNAVAILABLE = "当前宿主的用户查询暂不可用"
        const val CUSTOM_POST_FILTER_USER_SAVE_FAILED = "保存名单失败，请重试"
        const val CUSTOM_POST_FILTER_USER_PROFILE_FAILED = "暂时无法打开用户主页"
        fun customPostUserCount(count: Int): String = "已识别用户：$count"
        fun customPostUserId(id: String): String = "ID $id"
        fun customPostUserOpen(name: String): String = "打开$name 的主页"
        fun customPostUserRemove(name: String): String = "删除$name"
        const val CUSTOM_POST_FILTER_MODEL_SCORE_LABEL = "帖子模型分数屏蔽"
        const val CUSTOM_POST_FILTER_MODEL_SCORE_DESC = "首页和吧内：低于单项模型阈值时屏蔽帖子，缺少对应分数时保留"
        const val CUSTOM_POST_FILTER_DIALOG_TITLE = CUSTOM_POST_FILTER_LABEL
        const val CUSTOM_POST_FILTER_SAVED = "自定义屏蔽配置已保存"
        const val CUSTOM_POST_FILTER_KEYWORD_DIALOG_TITLE = CUSTOM_POST_FILTER_FORUM_KEYWORD_LABEL
        const val CUSTOM_POST_FILTER_KEYWORD_GUIDE = "按吧名屏蔽首页推荐帖"
        const val CUSTOM_POST_FILTER_CONTENT_KEYWORD_DIALOG_TITLE = CUSTOM_POST_FILTER_CONTENT_KEYWORD_LABEL
        const val CUSTOM_POST_FILTER_CONTENT_KEYWORD_GUIDE = "按标题或摘要屏蔽首页和吧内的帖子。"
        const val KEYWORD_LITERAL = "关键词"
        const val KEYWORD_REGEX = "正则"
        const val KEYWORD_HINT = "输入关键词"
        const val KEYWORD_REGEX_HINT = "输入正则表达式"
        const val KEYWORD_FORMAT = "每次添加一条，按原文匹配，忽略大小写"
        const val KEYWORD_REGEX_FORMAT = "每次添加一条正则，默认忽略大小写"
        const val KEYWORD_NO_RULES = "尚未添加规则"
        const val KEYWORD_EMPTY = "请输入有效内容"
        const val KEYWORD_DUPLICATE = "规则已存在"
        const val KEYWORD_REGEX_INVALID = "请检查正则语法，RE2 不支持前后查找和反向引用。"
        const val KEYWORD_REGEX_EMPTY = "该正则可能匹配空内容，容易误屏蔽，请修改后再添加"
        fun keywordRegexComplexity(length: Int) = "正则过于复杂，请减少重复次数或缩短表达式（最多 $length 个字符）"
        fun keywordRegexLimit(count: Int) = "每组最多添加 $count 条正则"
        fun keywordCount(total: Int, regex: Int) = "已添加 $total 条规则 · 关键词 ${total - regex} · 正则 $regex"
        fun keywordRemove(kind: String, value: String) = "删除$kind $value"
        const val CUSTOM_POST_FILTER_MODEL_SCORE_DIALOG_TITLE = "模型分数阈值筛选"
        const val CUSTOM_POST_FILTER_MODEL_SCORE_GUIDE = "留空表示不启用该模型过滤，填写最低允许数值\n*适用于首页和吧内；帖子缺少对应模型分数时保留且不统计该模型\n*过高的值可能导致信息流频繁加载\n*对求助类型帖子无效且不统计\n*启用指定百分位为最低值时，将在应用启动时自动更新（仅在样本数据大于1000时生效）\n*长按百分位数据可切换P5、P10、P15、P20"
        const val CUSTOM_POST_FILTER_MODEL_SCORE_HINT = "最低值"
        const val CUSTOM_POST_FILTER_MODEL_SCORE_STATS_LIMIT_LABEL = "帖子统计数量"
        const val CUSTOM_POST_FILTER_MODEL_SCORE_STATS_LIMIT_DESC = "滚动统计指定数量的帖子样本数据"
        const val CUSTOM_POST_FILTER_MODEL_SCORE_STATS_LIMIT_HINT = "5000"
        const val CUSTOM_POST_FILTER_MODEL_SCORE_STATS_CLEAR_ICON = "\u2716"
        const val CUSTOM_POST_FILTER_MODEL_SCORE_STATS_CLEAR_DESC = "清除统计数据"
        const val CUSTOM_POST_FILTER_MODEL_SCORE_STATS_CLEARED = "统计数据已清除"
        const val CUSTOM_POST_FILTER_MODEL_SCORE_STATS_STARTED = "开启统计数据"
        const val CUSTOM_POST_FILTER_MODEL_SCORE_STATS_LIMIT_INVALID = "数量不能低于1000"
        const val CUSTOM_POST_FILTER_MODEL_SCORE_EXPAND_ICON = "\u2335"
        const val CUSTOM_POST_FILTER_MODEL_SCORE_COLLAPSE_ICON = "\u2335"
        const val CUSTOM_POST_FILTER_MODEL_SCORE_EXPAND_DESC = "展开统计"
        const val CUSTOM_POST_FILTER_MODEL_SCORE_COLLAPSE_DESC = "收起统计"
        const val CUSTOM_POST_FILTER_MODEL_SCORE_EMPTY = "模型分数阈值已清空"
        const val CUSTOM_POST_FILTER_MODEL_SCORE_SAVED = "模型分数阈值已保存"
        const val CUSTOM_POST_FILTER_MODEL_SCORE_STATS_EMPTY = "暂无统计样本"
        const val CUSTOM_POST_FILTER_MODEL_SCORE_STATS_SAMPLE_COUNT_LABEL = "样本数量"
        const val CUSTOM_POST_FILTER_MODEL_SCORE_STATS_AVERAGE_LABEL = "平均数"
        const val CUSTOM_POST_FILTER_MODEL_SCORE_STATS_DISTRIBUTION_LABEL = "分布信息"
        const val CUSTOM_POST_FILTER_MODEL_SCORE_AUTO_PERCENTILE_DIALOG_TITLE = "自动应用百分位"
        const val CUSTOM_POST_FILTER_MODEL_MSD_SCORE_LABEL = "msd_score"
        const val CUSTOM_POST_FILTER_MODEL_MSD_SCORE_DESC = "MSD 综合兴趣分"
        const val CUSTOM_POST_FILTER_MODEL_MSD_DURATION_SCORE_LABEL = "msd_duration_score"
        const val CUSTOM_POST_FILTER_MODEL_MSD_DURATION_SCORE_DESC = "MSD 时长兴趣分"
        const val CUSTOM_POST_FILTER_MODEL_DNN_PB_DUR_CTR_0_LABEL = "dnn_pb_dur_ctr[0]"
        const val CUSTOM_POST_FILTER_MODEL_DNN_PB_DUR_CTR_0_DESC = "DNN 帖页停留/点击预估"
        const val CUSTOM_POST_FILTER_MODEL_CUPAI_ALL_SCORES_1_LABEL = "cupai_all_scores[1]"
        const val CUSTOM_POST_FILTER_MODEL_CUPAI_ALL_SCORES_1_DESC = "粗排多目标兴趣分"
        const val CUSTOM_POST_FILTER_MODEL_CUPAI_ALL_SCORES_2_LABEL = "cupai_all_scores[2]"
        const val CUSTOM_POST_FILTER_MODEL_CUPAI_ALL_SCORES_2_DESC = "粗排多目标互动/停留分"
        const val CUSTOM_POST_FILTER_MODEL_CUPAI_ALL_SCORES_3_LABEL = "cupai_all_scores[3]"
        const val CUSTOM_POST_FILTER_MODEL_CUPAI_ALL_SCORES_3_DESC = "粗排多目标细分目标分"
        const val CUSTOM_POST_FILTER_MODEL_CDNN_LTR_LABEL = "cdnn_ltr"
        const val CUSTOM_POST_FILTER_MODEL_CDNN_LTR_DESC = "排序融合分"

        const val TAB_CUSTOMIZATION_LABEL = "Tab 栏自定义"
        const val TAB_CUSTOMIZATION_DESC = "设置顶部、底部 Tab 的显示与滚动收起"
        const val TAB_CUSTOMIZATION_SAVED = "Tab 栏开关已保存"
        const val SIMPLIFY_HOME_TAB_LABEL = "自定义顶部 Tab"
        const val SIMPLIFY_HOME_TAB_DESC = "选择首页顶部保留的 Tab \n*选项不全尝试重新启动贴吧"
        const val AUTO_HIDE_HOME_TAB_LABEL = "滚动收起 Tab 栏"
        const val AUTO_HIDE_HOME_TAB_DESC = "随滚动收起或展开首页 Tab 栏；开启悬浮底栏时，也控制帖子页的回复和互动底栏"
        const val HIDE_HOME_TAB_RED_DOT_LABEL = "隐藏小红点"
        const val HIDE_HOME_TAB_RED_DOT_DESC = "隐藏无文字、无数字的小红点，保留未读数字和文字标签"
        const val HIDE_INPUT_MEME_BAR_LABEL = "移除输入框表情包栏"
        const val HIDE_INPUT_MEME_BAR_DESC = "移除回复输入框上方的表情包推荐栏"
        const val SIMPLIFY_BOTTOM_TAB_LABEL = "自定义底部 Tab"
        const val SIMPLIFY_BOTTOM_TAB_DESC = "选择底部导航栏保留的 Tab"
        const val BOTTOM_BAR_STYLE_TITLE = "悬浮底栏"
        const val BOTTOM_TAB_LIQUID_GLASS_BOTTOM_GAP = "底部间距"
        const val BOTTOM_TAB_LIQUID_GLASS_BOTTOM_GAP_DESC =
            "左侧下移、右侧上移"
        const val BOTTOM_TAB_LIQUID_GLASS_BLUR = "模糊"
        const val BOTTOM_TAB_LIQUID_GLASS_BLUR_DESC = "关闭液态玻璃时，模糊底栏后方的内容"
        const val BOTTOM_TAB_LIQUID_GLASS_FLOATING = "悬浮底栏"
        const val BOTTOM_TAB_LIQUID_GLASS_FLOATING_DESC = "首页 Tab 栏与帖子回复互动栏共用悬浮样式（Android 13+）"
        const val BOTTOM_TAB_LIQUID_GLASS_EFFECT = "液态玻璃"
        const val BOTTOM_TAB_LIQUID_GLASS_EFFECT_DESC = "启用玻璃折射，Tab 支持液滴按压与拖拽"
        const val BOTTOM_TAB_LIQUID_GLASS_BLUR_AMOUNT = "模糊强度"
        const val BOTTOM_TAB_LIQUID_GLASS_BLUR_AMOUNT_DESC = "调节底栏的背景模糊"
        const val FLOATING_BAR_SURFACE_ALPHA = "叠色不透明度"
        const val FLOATING_BAR_SURFACE_ALPHA_DESC = "控制深、浅色模式下悬浮底栏的叠色透明度"
        const val FLOATING_HOME_BAR_WIDTH = "首页底栏宽度"
        const val FLOATING_REPLY_BAR_WIDTH = "帖子回复底栏宽度"
        const val FLOATING_BAR_WIDTH_DESC = "左侧缩窄、右侧加宽"
        const val FLOATING_BAR_HEIGHT = "底栏高度"
        const val FLOATING_BAR_HEIGHT_DESC = "左侧降低、右侧增高"
        fun liquidGlassAdjustment(value: Int): String = when {
            value == 0 -> "默认"
            value > 0 -> "+$value"
            else -> value.toString()
        }
        fun liquidGlassPercent(value: Int): String = "$value%"
        const val HIDE_PB_BOTTOM_BANNER_LABEL = "屏蔽帖子底部热点/进吧组件"
        const val HIDE_PB_TOP_ENTER_BAR_LABEL = "屏蔽帖子顶部进吧组件"
        const val HIDE_PB_TOP_ENTER_BAR_DESC = "移除帖子页顶部的吧头像、吧名和进吧入口"
        const val DISABLE_PB_FLOOR_DECORATIONS_LABEL = "禁用/精简楼层装饰件"
        const val DISABLE_PB_FLOOR_DECORATIONS_UI_DESC = "独立精简帖子页楼层的头像挂件与直播光环，保留静态头像、等级与认证标识"
        const val DISABLE_PB_FLOOR_DECORATIONS_PERF_DESC = "开启性能优化时，停用帖子页楼层挂件动图、直播循环动画及自定义头像软件渲染。界面优化也可单独启用此效果"
        const val HIDE_RECOMMEND_SEARCH_BOX_LABEL = "移除推荐搜索框"
        const val HIDE_RECOMMEND_SEARCH_BOX_DESC = "移除首页推荐页的搜索框"
        const val FILTER_ENTER_FORUM_WEB_LABEL = "净化进吧页面"
        const val FILTER_ENTER_FORUM_WEB_DESC = "替换进吧页面为关注的吧"
        const val OPEN_WEB_LINK_IN_SYSTEM_BROWSER_LABEL = "使用外置浏览器打开链接"
        const val OPEN_WEB_LINK_IN_SYSTEM_BROWSER_DESC = "调用系统浏览器，禁用跳转内置浏览器"
        const val RESTORE_DEFAULTS = "恢复默认"

        const val AUTO_LOAD_MORE_LABEL = "预加载"
        const val AUTO_LOAD_MORE_DESC = "提前加载推荐信息流和评论下一页\n* 滑动卡顿尝试关闭此功能"
        const val PB_LIKE_AUTO_REPLY_LABEL = "快捷回复"
        const val PB_LIKE_AUTO_REPLY_DESC = "点赞帖子后，自动发送预设回复内容"
        const val COMMENT_AVATAR_DIRECT_PROFILE_LABEL = "头像直达主页"
        const val COMMENT_AVATAR_DIRECT_PROFILE_DESC =
            "点击用户头像或用户名时跳过吧友名片，直接打开用户主页"
        const val PB_LIKE_AUTO_REPLY_DIALOG_TITLE = "快捷回复"
        const val PB_LIKE_AUTO_REPLY_CONTENT_LABEL = "回复内容"
        const val PB_LIKE_AUTO_REPLY_CONTENT_HINT = "输入点赞帖子后自动发送的回复"
        const val PB_LIKE_AUTO_REPLY_CONTENT_EMPTY = "回复内容不能为空"
        const val PB_LIKE_AUTO_REPLY_CONTENT_SAVED = "自动回复内容已保存"
        const val REPLY_VISIBILITY_PROBE_LABEL = "回复可见性检测"
        const val REPLY_VISIBILITY_PROBE_DESC = "发送评论后探测回复可见性，用于检测评论是否仅自己可见"
        const val REPLY_VISIBILITY_PROBE_DIALOG_TITLE = REPLY_VISIBILITY_PROBE_LABEL
        const val REPLY_VISIBILITY_PROBE_GUIDE =
            "通过点赞获取评论发布后检测时间内的评论状态"
        const val REPLY_VISIBILITY_PROBE_MAX_ATTEMPTS_LABEL = "最大检测次数"
        const val REPLY_VISIBILITY_PROBE_INTERVAL_LABEL = "检测间隔"
        const val REPLY_VISIBILITY_PROBE_INTERVAL_UNIT = "ms"
        const val REPLY_VISIBILITY_PROBE_CONFIG_SAVED = "评论检测配置已保存"
        const val REPLY_VISIBILITY_PROBE_CONFIG_INVALID = "评论检测配置无效"
        const val REPLY_VISIBILITY_PROBE_SUCCESS_MESSAGE = "成功"
        const val REPLY_VISIBILITY_PROBE_NOT_PUBLIC_MESSAGE = "该回复可能未公开"
        const val REPLY_VISIBILITY_PROBE_CODE_SEND_FAILED = "send_failed"
        const val REPLY_VISIBILITY_PROBE_CODE_EMPTY_RESPONSE = "empty_response"
        const val REPLY_VISIBILITY_PROBE_CODE_MISSING_RESULT = "missing_result"
        const val REPLY_VISIBILITY_PROBE_CODE_TIMEOUT = "timeout"
        const val REPLY_VISIBILITY_PROBE_SEND_FAILED = "评论发送验证请求发送失败。"
        const val REPLY_VISIBILITY_PROBE_EMPTY_RESPONSE = "评论发送验证响应为空。"
        const val REPLY_VISIBILITY_PROBE_TIMEOUT = "评论发送验证响应超时。"
        const val REPLY_VISIBILITY_PROBE_MISSING_RESULT =
            "无法获取点赞响应 error_code/error_msg。"
        fun replyVisibilityProbeResult(message: String, code: String): String = "$message（$code）"

        fun replyVisibilityProbeMaxAttemptsDesc(min: Int, max: Int, defaultValue: Int): String =
            "返回成功前最大检测的次数，范围 $min-$max"
        fun replyVisibilityProbeIntervalDesc(min: Int, max: Int, defaultValue: Int): String =
            "每次检测间隔，范围 $min-$max ms"
        const val DISABLE_AUTO_REFRESH_LABEL = "禁止自动刷新"
        const val DISABLE_AUTO_REFRESH_DESC = "保留首页缓存，阻止进入推荐页和回到前台时的自动刷新"
        const val DISABLE_PB_GESTURE_FONT_SCALE_LABEL = "禁用调整字号手势"
        const val DISABLE_PB_GESTURE_FONT_SCALE_DESC = "禁用帖子页双指缩放调整字号"
        const val DISABLE_PB_DOUBLE_CLICK_LIKE_LABEL = "禁用双击点赞"
        const val DISABLE_PB_DOUBLE_CLICK_LIKE_DESC = "禁用帖子正文、评论和楼中楼的双击点赞手势"
        const val LZL_STYLE_TITLE = "楼中楼样式与排序"
        const val LZL_STYLE_DESC = "选择楼中楼样式与排序"
        const val LZL_STYLE_NEW = "新版"
        const val LZL_STYLE_OLD_DEFAULT = "旧版"
        const val LZL_STYLE_OLD_EARLIEST = "旧版（默认最早排序）"
        const val LZL_FONT_SCALE_LABEL = "楼中楼字体缩放"
        const val LZL_FONT_SCALE_DESC = "以默认大小 100% 为基准，等比例缩放楼中楼内容"
        fun lzlFontScaleTitle(percent: Int): String =
            if (percent == 100) "$LZL_FONT_SCALE_LABEL：$percent%（默认）" else "$LZL_FONT_SCALE_LABEL：$percent%"
        const val FREE_COPY_LABEL = "自由复制"
        const val FREE_COPY_DESC = "自由选择贴文正文与评论内容"
        const val FREE_COPY_DIALOG_TITLE = FREE_COPY_LABEL
        const val FREE_COPY_SAVED = "自由复制子功能配置已保存"
        const val FREE_COPY_POST_BODY_LABEL = "贴文正文自由复制"
        const val FREE_COPY_POST_BODY_DESC = "点击宿主复制按钮，弹窗选择标题与正文"
        const val FREE_COPY_POST_LONG_PRESS_LABEL = "替换长按正文为自由复制"
        const val FREE_COPY_POST_LONG_PRESS_DESC = "长按贴文正文直接打开自由复制弹窗"
        const val FREE_COPY_COMMENT_INJECTION_LABEL = "评论自由复制（注入）"
        const val FREE_COPY_COMMENT_INJECTION_DESC = "在宿主评论内容弹窗中注入文本选择能力"
        const val FREE_COPY_COMMENT_DIALOG_LABEL = "评论自由复制（弹窗）"
        const val FREE_COPY_COMMENT_DIALOG_DESC = "点击宿主复制按钮，弹窗选择评论内容"
        const val DISABLE_PB_AUTO_EXPAND_LABEL = "吧页面禁止自动展开"
        const val IMAGE_NATIVE_SHARE_LABEL = "图片添加原生分享功能"
        const val BLOCK_UPDATE_DIALOG_LABEL = "屏蔽更新升级弹窗"
        const val BLOCK_HOME_FEED_PROMPT_BAR_LABEL = "屏蔽首页浏览方式切换提示"
        const val COLLECTION_SEARCH_LABEL = "收藏搜索"
        const val HISTORY_SEARCH_LABEL = "浏览历史搜索"
        const val DISABLE_IMAGE_LEFT_SWIPE_FORUM_ENTRY_LABEL = "禁用最后一张图左滑跳转"
        const val DEFAULT_NOTIFY_TAB_LABEL = "消息默认通知页"
        const val DEFAULT_NOTIFY_TAB_DESC = "进入消息页时默认显示通知"
        const val CLEAN_SHARE_TRACKING_LABEL = "安全分享"
        const val CLEAN_SHARE_TRACKING_DESC = "移除分享链接中的追踪参数"
        const val CRASH_REPORT_BLOCK_LABEL = "阻断崩溃与异常上报"
        const val BLOCK_FIRST_LIKE_POPUP_LABEL = "屏蔽首赞弹窗"
        const val BLOCK_NOTIFICATION_GUIDE_LABEL = "屏蔽开启通知引导"
        const val COMMENT_SHORTCUT_LABEL = "等级屏蔽快捷开关"
        const val COMMENT_SHORTCUT_DESC = "在帖子排序栏显示等级图标，点击可临时切换当前帖子的等级屏蔽"
        fun commentShortcutDescription(level: Int, enabled: Boolean) =
            "等级屏蔽，$level 级，${if (enabled) "已开启" else "已关闭"}"
        const val COMMENT_SHORTCUT_UNAVAILABLE = "等级屏蔽暂不可用"
        const val COMMENT_SHORTCUT_BUSY = "评论正在加载或暂不可刷新，请稍后重试"
        val DEFAULT_ENABLED_FEATURES = listOf(
            SYSTEM_SPLASH_DARK_LABEL,
            HIDE_PB_BOTTOM_BANNER_LABEL,
            DISABLE_PB_AUTO_EXPAND_LABEL,
            IMAGE_NATIVE_SHARE_LABEL,
            BLOCK_UPDATE_DIALOG_LABEL,
            BLOCK_HOME_FEED_PROMPT_BAR_LABEL,
            BLOCK_FIRST_LIKE_POPUP_LABEL,
            BLOCK_NOTIFICATION_GUIDE_LABEL,
            COLLECTION_SEARCH_LABEL,
            HISTORY_SEARCH_LABEL,
            DISABLE_IMAGE_LEFT_SWIPE_FORUM_ENTRY_LABEL,
            DEFAULT_NOTIFY_TAB_LABEL,
            CLEAN_SHARE_TRACKING_LABEL,
            CRASH_REPORT_BLOCK_LABEL,
        ).joinToString("\n")
        const val AUTO_SIGN_IN_LABEL = "自动签到"
        const val AUTO_SIGN_IN_DESC = "启动时静默签到，完成后发送通知"
        const val PERFORMANCE_OPTIMIZATION_DESC = "按需减少重复同步和冷启动初始化工作"
        const val PERFORMANCE_OPTIMIZATION_DIALOG_TITLE = "性能优化"
        const val PERFORMANCE_OPTIMIZATION_SAVED = "性能优化配置已保存"
        const val COOKIE_SYNC_DEDUP_LABEL = "Cookie 同步去重"
        const val COOKIE_SYNC_DEDUP_DESC = "减少创建 WebView 时重复执行的 Cookie 同步。\n* 登录态刷新出现异常时，请关闭本项并重启贴吧"
        const val OPTIMIZE_AB_FLAGS_LABEL = "优化宿主 AB 实验策略"
        const val OPTIMIZE_AB_FLAGS_DESC = "接管宿主部分性能与广告相关 AB 实验开关，减少广告预加载、日志上报和启动冗余任务。\n* 仅覆盖已验证的性能与减广告项，其余实验保持宿主默认"
        const val BLOCK_CLOUD_HOT_UPDATE_LABEL = "禁止云端热更新"
        const val BLOCK_CLOUD_HOT_UPDATE_DESC = "开启后自动清理已安装的 Titan/PMS 热更新，并截断云控热更通道、阻止补丁加载与 H5 离线包云端更新。\n* 正常情况应保持关闭"
        const val PRIVATE_READ_RECEIPT_INVISIBLE_LABEL = "拦截已读检测"
        const val PRIVATE_READ_RECEIPT_INVISIBLE_DESC = "仅在回复后标记对面信息为已读状态"
        const val DEFAULT_ORIGINAL_IMAGE_LABEL = "默认查看原图"
        const val DEFAULT_ORIGINAL_IMAGE_DESC = "进入图片预览后自动查看原图"
        const val DEFAULT_LZL_EARLIEST_LABEL = "默认最早排序"
        const val DEFAULT_LZL_EARLIEST_DESC = "关闭时默认热门排序"
        const val DISABLE_AD_SDK_COMPONENTS_LABEL = "阻断广告 SDK 初始化"
        const val DISABLE_AD_SDK_COMPONENTS_DESC = "阻断某些广告渠道的初始化，减少对应启动和后台资源开销\n* 对应广告和激励功能不可用\n* 「禁用视频功能」开启时，相关广告渠道也会被停用"
        // 穿山甲、广点通和百度广告
        const val DISABLE_VIDEO_COMPONENTS_LABEL = "禁止视频后台预加载"
        const val DISABLE_VIDEO_COMPONENTS_DESC = "停止信息流视频预取、播放器预热任务与后台 PCDN 启动。保留真实播放器初始化和手动播放\n* 首次播放可能等待更久"
        const val DISABLE_YY_BACKGROUND_LABEL = "禁止 YY 后台初始化"
        const val DISABLE_YY_BACKGROUND_DESC = "停止 YY 管理器构造时的播放器准备与直播预加载，关闭插入式直播预览。主动进入直播仍可按需加载"
        const val DISABLE_SWAN_PRELOAD_LABEL = "禁止小程序预加载"
        const val DISABLE_AI_IMAGE_CREATION_LABEL = "禁用图片 AI 创作／加料"
        const val DISABLE_AI_IMAGE_CREATION_DESC = "隐藏图片 AI 创作入口并阻止其页面打开，减少图片编码、上传和生成轮询。保留普通图片、草稿及其他网页\n* 会导致某些AI功能无法使用"
        const val DISABLE_SWAN_PRELOAD_DESC = "阻止小程序预加载调度与预加载服务启动，保留主动打开小程序和公共组件\n* 首次打开小程序可能等待更久"
        const val OPTIMIZE_PB_SCROLL_POOL_LABEL = "帖子页滚动复用池优化"
        const val OPTIMIZE_PB_SCROLL_POOL_DESC = "修复列表文本控件空池异常并提高评论楼层视图复用上限，降低快速滑动时的卡顿"

        const val ACTION_ICON_SETTINGS = "\u2630"
        const val ACTION_ICON_PLAY = "\u25b6"

        const val SCAN_UNKNOWN_SUFFIX = " (需要扫描或不支持)"
        const val PARTIAL_SUFFIX = "\u26a0"
        const val SCAN_UNKNOWN_NOTE = "需要反混淆扫描后确认可用"
        const val SCAN_DISABLED_PREFIX = "缺失关键方法："
        const val SCAN_PARTIAL_PREFIX = "缺失："
        const val FEATURE_UNAVAILABLE_CURRENT_VERSION = "该功能在当前版本不可用"
        const val PARENT_PARTIAL_UNAVAILABLE = "部分功能不可用"
        const val BUTTON_COPY = "复制"
        const val RUNTIME_ENV_COPIED = "已复制运行环境信息"
        fun runtimeFailureToast(owner: String, message: String): String = "功能异常($owner)：$message"

        const val ABOUT = "关于"
        const val UNKNOWN = "未知"
        const val VERSION = "版本"
        const val TIEBA_OFFICIAL_VERSION = "正式版"
        const val TIEBA_TEST_VERSION = "测试版"
        const val MODULE_RELEASE_VERSION = "release"
        const val MODULE_DEBUG_VERSION = "debug"
        const val AUTHOR = "开发者"
        const val AUTHOR_NAME = "@aikavvak12una\n@xiyunmn"
        const val RUNTIME_ENVIRONMENT = "runtimeEnvironment"
        const val MODULE_SETTINGS = "设置"
        const val BRAND_TAG = "ForbidAd4TieBa"
        const val DONE = "完成"
        const val DONE_AND_RESTART = "完成并重启"


        const val SETTINGS_SAVED = "设置已保存，重启贴吧生效。"
        const val APP_RESTARTING = "正在重启应用"
        const val APP_RESTART_FAILED = "无法自动重启贴吧，请强行停止后重新打开"
        const val SETTINGS_RESTART_SAVE_FAILED = "未能确认设置已保存，未重启，请重试"
        const val CONTEXT_UNAVAILABLE = "无法获取界面上下文，改为后台扫描"
        const val CLASSLOADER_UNAVAILABLE = "无法获取类加载器"

        const val SCAN_PREPARING = "准备扫描"
        const val SCAN_RUNNING = "正在解析符号"
        const val BUTTON_OK = "确认"
        const val BUTTON_CANCEL = "取消"
        const val REMOTE_DIALOG_NEVER_SHOW_AGAIN = "不再提示"
        const val CHECK_UPDATE = "检查更新"
        const val CHECK_UPDATE_DESC = "立即检查模块新版本"
        const val CHECK_UPDATE_CHECKING = "正在检查更新..."
        const val CHECK_UPDATE_FAILED = "检查更新失败，请稍后重试"
        const val UPDATE_DIALOG_TITLE = "发现新版本"
        const val UPDATE_BUTTON_IGNORE_VERSION = "忽略该版本"
        const val UPDATE_BUTTON_DOWNLOAD = "跳转下载"
        const val UPDATE_OLDER_RELEASES_HINT = "更早版本的更新日志请前往发布页查看"
        const val UPDATE_NO_NOTES_HINT = "请前往发布页查看本次更新详情"
        fun checkUpdateUpToDate(versionName: String, versionCode: Int): String =
            "当前已是最新版本：$versionName ($versionCode)"
        fun updateVersionSummary(
            currentVersionName: String,
            currentVersionCode: Int,
            latestVersionName: String,
            latestVersionCode: Int,
            skippedVersionCount: Int,
        ): String {
            val base = "当前 $currentVersionName ($currentVersionCode) → 最新 $latestVersionName ($latestVersionCode)"
            return if (skippedVersionCount > 1) "$base（跨越 $skippedVersionCount 个版本）" else base
        }
        fun updateReleaseHeading(versionName: String, versionCode: Int, date: String?): String {
            return if (date.isNullOrBlank()) {
                "v$versionName ($versionCode)"
            } else {
                "v$versionName ($versionCode) · $date"
            }
        }
        const val BUTTON_RESTART = "重启"
        const val BUTTON_COPY_SCAN_LOG = "复制日志"
        const val DIALOG_SCAN_TITLE = "反混淆扫描"
        const val DIALOG_SCAN_ACTION_TITLE = "备份与恢复"
        const val SCAN_ACTION_RESCAN_ONLY = "重新反混淆扫描"
        const val SCAN_ACTION_CLEAR_DATA_RESTART = "重置模块设置、清除缓存并重启（保留帖子副本）"
        const val BACKUP_ACTION = "导出备份"
        const val BACKUP_SETTINGS = "模块设置"
        const val BACKUP_POSTS = "帖子副本"
        const val BACKUP_EXPORT = "导出"
        const val BACKUP_SAVING = "正在导出备份"
        const val BACKUP_SAVED = "所选内容已导出"
        const val BACKUP_SAVE_FAILED = "备份导出失败；若包含旧版或不完整副本，请先联网打开原帖补齐。未改变本地内容"
        const val BACKUP_SETTINGS_TOO_LARGE = "模块设置超过 2 MiB，请精简自定义规则或文本后重新导出"

        fun backupPrivacyNotice(settings: Boolean, posts: Boolean): String {
            if (!settings && !posts) return "请选择要导出的内容"
            return buildString {
                if (settings) append("模块设置包含自定义规则、文本和屏蔽统计")
                if (posts) append("帖子副本保留正文、公开作者资料、图片、保存时间和完整链接参数")
                append("分享前请检查敏感信息")
            }
        }

        const val RESTORE_ACTION = "恢复备份"
        const val RESTORE_SELECTED = "恢复所选内容"
        const val RESTORE_ARCHIVE_NOTICE = "帖子副本与已有内容合并，保留已有数据；所选模块设置覆盖对应项并重启贴吧"
        const val RESTORE_POSTS_FAILED = "副本恢复未完成；已合并的内容会保留，可以重试。模块设置未应用"
        fun restorePosts(count: Int) = "本地帖子副本（$count 个帖子）"
        const val RESTORE_PICKER_FAILED = "无法打开系统文件选择器"
        const val RESTORE_READ_FAILED = "无法读取模块备份，或备份格式无效。未更改设置"
        const val RESTORE_CONFIRM_MESSAGE = "备份会覆盖本机对应的数据，无法识别的配置项将跳过"
        const val RESTORE_CONFIRM_ACTION = "覆盖并重启"
        const val RESTORE_APPLIED = "正在重启并应用"
        const val RESTORE_FAILED = "模块设置恢复失败，未应用备份"
        const val RESTORE_ROLLBACK_FAILED = "模块设置恢复失败，部分更改可能已写入，请检查设置后重试"
        const val RESTORE_REQUEST_PENDING = "恢复请求未能取消，下次启动贴吧时将处理"

        fun backupSaved(fileName: String): String = "备份已保存到下载目录：$fileName"
        const val CLEAR_MODULE_DATA_STARTED = "正在准备重置模块设置…"
        const val CLEAR_MODULE_DATA_RESTARTING = "正在重启并清除模块设置和缓存"
        const val CLEAR_MODULE_DATA_COMPLETE = "模块设置已恢复默认，缓存已清除"
        const val CLEAR_MODULE_DATA_REQUEST_FAILED = "无法保存清理请求，请重试"
        const val SCAN_COMPLETED = "扫描完成"
        const val SCAN_PARTIALLY_COMPLETED = "部分功能不可用"
        const val SCAN_FAILED = "扫描失败"
        const val SCAN_RESULT_LABEL = "完成"
        const val SCAN_VERSION_LABEL = "贴吧"
        const val SCAN_MODULE_LABEL = "模块"
        const val SCAN_LOG_COPIED = "扫描日志已复制"
        const val FIRST_INSTALL_WARNING_TITLE = "警告"
        const val FIRST_INSTALL_WARNING_MESSAGE = "本模块仅供个人学习与技术研究使用，请勿宣传、二次分发、售卖。\n\n在安装使用本模块前应仔细审查源代码，确保已知模块功能、行为并符合预期，开发者不对使用本模块造成的任何后果承担责任。\n\n点击确认代表您已知悉并承担可能带来的后果。"
        const val RESTRICTED_FEATURE_WARNING_TITLE = "注意"
        const val RESTRICTED_FEATURE_WARNING_MESSAGE = "使用隐藏功能可能导致应用出现卡顿、崩溃、账号被封禁等异常，点击确认代表您已知悉并承担可能带来的后果"
        const val RESTRICTED_FEATURE_CONFIRM = "确认"
        const val RESTRICTED_FEATURE_UNLOCKED = "已显示被隐藏的功能"
        const val RESTRICTED_FEATURE_UNSUPPORTED_ENVIRONMENT = "当前环境不支持"

        fun blockCountStatsSummary(adCount: Long, customPostCount: Long): String =
            "累计拦截 广告:${adCount}   帖子:${customPostCount}"


        const val HOME_TOP_TAB_DIALOG_TITLE = SIMPLIFY_HOME_TAB_LABEL
        const val HOME_TOP_TAB_MATERIAL_LABEL = "有料"
        const val HOME_TOP_TAB_RECOMMEND_LABEL = "推荐"
        const val HOME_TOP_TAB_LIVE_LABEL = "直播"
        const val HOME_TOP_TAB_FOLLOWED_LABEL = "关注"
        const val HOME_TOP_TAB_AT_LEAST_ONE = "至少保留一个首页顶部 Tab"
        const val HOME_TOP_TAB_FIXED_LABEL = "固定 Tab"
        const val HOME_TOP_TAB_FIXED_DESC = "固定显示已选且可用的 Tab，防止贴吧热更新 Tab"
        const val HOME_TOP_TAB_FIXED_NEEDS_CATALOG = "请先进入首页，再打开设置以固定当前选择"
        const val HOME_TOP_TAB_FIXED_UNAVAILABLE = "固定 Tab 暂不可用，请先完成符号扫描并重启"
        const val HOME_TOP_TAB_TEMPORARILY_UNAVAILABLE = "暂不可用，恢复后自动显示"
        const val HOME_TOP_TAB_AT_LEAST_ONE_AVAILABLE = "至少保留一个当前可用的首页顶部 Tab"
        const val HOME_TOP_TAB_SAVED = "首页顶部 Tab 配置已保存"
        fun homeTopTabFallbackLabel(index: Int): String = "顶部 Tab $index"
        const val BOTTOM_TAB_DIALOG_TITLE = SIMPLIFY_BOTTOM_TAB_LABEL
        const val BOTTOM_TAB_HOME_LABEL = "首页"
        const val BOTTOM_TAB_ENTER_FORUM_LABEL = "进吧"
        const val BOTTOM_TAB_RETAIL_STORE_LABEL = "小卖部"
        const val BOTTOM_TAB_MESSAGE_LABEL = "消息"
        const val BOTTOM_TAB_MINE_LABEL = "我的"
        const val BOTTOM_TAB_AT_LEAST_ONE = "至少保留一个底部 Tab"
        const val BOTTOM_TAB_SAVED = "底部 Tab 配置已保存"


        const val RESTART_HINT = "（重启生效）"
        const val RESTART_TIEBA_HINT = "（重启贴吧生效）"

        fun withRestartHint(message: String): String = "$message$RESTART_HINT"
        fun withRestartTiebaHint(message: String): String = "$message$RESTART_TIEBA_HINT"
        fun withScanUnknownSuffix(label: String): String = "$label$SCAN_UNKNOWN_SUFFIX"
        fun withPartialSuffix(label: String): String = "$label$PARTIAL_SUFFIX"
        fun restrictedFeatureConfirmWaiting(seconds: Int): String = "$RESTRICTED_FEATURE_CONFIRM (${seconds}s)"
        fun firstInstallWarningConfirmWaiting(seconds: Int): String = "$BUTTON_OK (${seconds}s)"
        fun clearModuleDataPartialFailed(count: Int): String = "模块数据清理存在失败项：$count 项，请重试"
        fun scanActivity(name: String): String = "界面=$name"
        fun scanProcess(packageName: String): String = "进程包名=$packageName"
        fun scanClassLoader(classLoader: String): String = "类加载器=$classLoader"
        fun scanResultSource(source: String): String = "结果来源=$source"
        fun scanException(message: String): String = "异常：$message"
        fun aboutVersionSummary(
            tiebaBuildType: String,
            tiebaVersion: String,
            moduleBuildType: String,
            moduleVersion: String,
        ): String = "$tiebaVersion$tiebaBuildType   $moduleVersion$moduleBuildType"
        fun scanVersionSummary(
            tiebaBuildType: String,
            tiebaVersion: String,
            moduleBuildType: String,
            moduleVersion: String,
        ): String = "$SCAN_VERSION_LABEL $tiebaVersion$tiebaBuildType\n$SCAN_MODULE_LABEL $moduleVersion$moduleBuildType"
        fun scanTiebaVersionNotAdapted(targetVersionName: String): String =
            "当前贴吧版本未适配，部分功能可能异常，建议切换到${targetVersionName}"
        fun scanFeatureAbnormal(targetVersionName: String): String =
            "部分功能异常或者目前版本不存在该类型广告/功能，建议切换到贴吧${targetVersionName}"
        fun modelScoreThresholdInvalid(model: String): String = "$model 阈值无效"
        fun modelScoreAutoPercentileLabel(percentile: Int): String = "P$percentile"
        fun modelScoreAutoPercentileEnabled(percentile: Int, value: String): String = "已启用 P$percentile 自动应用：$value"
        fun modelScoreAutoPercentilePending(percentile: Int, sampleCount: Int, minSampleCount: Int): String =
            "已启用 P$percentile 自动应用，样本数量 $sampleCount，大于 $minSampleCount 后生效"
        fun modelScoreAutoPercentileDisabled(percentile: Int): String = "已关闭 P$percentile 自动应用"
        fun modelScoreBucketInfo(
            start: String,
            end: String,
            count: Int,
            cumulativeCount: Int,
            cumulativePercent: String,
        ): String = "区间 $start-$end，数量 $count，低于该值 $cumulativeCount 条/$cumulativePercent"
    }

    object SymbolResolverToast {
        const val CLASSLOADER_UNAVAILABLE = "类加载器不可用"
        const val MANUAL_SCAN_START = "手动扫描开始"
        const val MANUAL_SCAN_DONE = "手动扫描完成，重启贴吧生效"
    }

    object PrivateReadReceipt {
        const val TOAST_REPORT_INTERCEPTED = "已拦截"
        const val TOAST_STATE_SYNCED = "已同步状态"
    }

    object HomeTabAutoHide {
        const val TOAST_LOCKED_HIDDEN = "Tab 已锁定隐藏，返回键取消"
    }

    object HelpCenter {
        const val TOAST_MODULE_DISABLED_FEATURE = "启用模块时禁止联系官方客服"
    }

    object ImageViewerNativeShare {
        const val BUTTON_LABEL = "分享"
        const val CHOOSER_TITLE = "分享"
        const val START_FAILED = "系统分享拉起失败"
    }

    object FreeCopy {
        const val DIALOG_TITLE = "自由复制"
        const val BUTTON_COPY_TITLE = "复制标题"
        const val BUTTON_COPY_BODY = "复制正文"
        const val BUTTON_CANCEL = "取消"
        const val BUTTON_COPY_ALL = "复制全文"
        const val CLIP_LABEL = "贴吧内容"
        const val TOAST_TITLE_COPIED = "已复制标题"
        const val TOAST_BODY_COPIED = "已复制正文"
        const val TOAST_COPIED = "已复制全文"
        const val TOAST_COPY_FAILED = "复制失败"
    }


    object CollectionSearch {
        const val SYNC_ACTION_FOOTER = "重新同步收藏缓存"
        const val DIALOG_TITLE = "收藏搜索"
        const val DIALOG_HINT = "输入关键词（标题/作者/吧名）"
        const val DIALOG_ACTION_SEARCH = "搜索"
        const val DIALOG_ACTION_SYNC = "同步缓存"
        const val INPUT_CLEAR_SYMBOL = "\u2715"
        const val BUTTON_CONTENT_DESC = "tb_collection_search"

        const val TOAST_SYNC_IN_PROGRESS = "正在同步缓存，请稍后"
        const val TOAST_SYNC_PARTIAL = "全量同步未完成，已保留部分数据"
        const val TOAST_SYNC_FAILED = "全量同步失败，将使用已有缓存"
        const val TOAST_EXIT_EDIT_FIRST = "请先退出编辑模式"
        const val TOAST_PAGE_NOT_READY = "收藏页尚未就绪"
        const val TOAST_NO_CACHE = "未找到全量缓存，正在构建"
        const val TOAST_CACHE_SYNCING = "正在同步全量缓存同步"
        const val TOAST_NO_ITEMS = "暂无可搜索内容"
        const val TOAST_FILTER_CLEARED = "已清除搜索条件"

        fun toastLoadedAllFavorites(size: Int): String = "已同步全部收藏：$size 条"
        fun toastMatched(matched: Int, total: Int): String = "匹配 $matched/$total"
    }

    object HistorySearch {
        const val DIALOG_TITLE = "浏览历史搜索"
        const val DIALOG_HINT = "输入关键词（标题/作者/吧名）"
        const val DIALOG_ACTION_SEARCH = "搜索"
        const val INPUT_CLEAR_SYMBOL = "\u2715"
        const val BUTTON_CONTENT_DESC = "tb_history_search"
        const val TOAST_FILTER_CLEARED = "已清除搜索条件"

        fun toastMatched(matched: Int, total: Int): String = "匹配 $matched/$total"
    }

    object AutoSignIn {
        const val TOAST_TASK_RUNNING = "自动签到任务正在进行中，请稍后再试"
        const val TOAST_BDUSS_MISSING = "签到需要登录贴吧，请先登录"
        const val TOAST_START_MANUAL = "正在签到，结束后显示结果"
        const val TOAST_UNAVAILABLE = "当前自动签到不可用，请查看模块扫描状态"
        const val TOAST_STORAGE_ERROR = "签到已停止：无法读取或保存进度"
        const val RESULT_TITLE = "自动签到结果"
        const val NO_RESULTS = "当前账号暂无签到记录，可手动执行一次签到。"
        const val BUTTON_START = "立即签到"
        const val BUTTON_RETRY = "重新签到"
        const val BUTTON_CLOSE = "关闭"
        const val CHANNEL_NAME = "自动签到结果"
        const val CHANNEL_DESCRIPTION = "静默汇总签到成功或失败的结果"
        const val SUCCESS_TITLE = "自动签到成功"
        const val TASK_FAILED_TITLE = "自动签到暂未完成"
        const val VIEW_RESULT_HINT = "FA4TB"
        const val NOTIFICATIONS_OFF_HINT = "系统通知或此通知渠道已关闭；签到结果仍保存在这里。"
        const val NO_ERROR_CODE = "无业务错误码"
        const val FAILURE_API = "接口返回失败"
        const val FAILURE_NO_RESPONSE = "未收到接口响应"
        const val FAILURE_INVALID_RESPONSE = "接口响应无法识别"
        const val FAILURE_REQUEST = "请求失败"
        const val FAILURE_TIMEOUT = "请求超时"
        const val FAILURE_UNCONFIRMED = "未能确认签到成功"
        const val FAILURE_INVALID_FORUM = "贴吧信息不完整，无法发起签到"
        const val FAILURE_INTERRUPTED = "上次请求中断，未收到结果"
        const val FAILURE_SERVER_NOTICE = "需先处理贴吧官方提示"

        fun failureTitle(count: Int) = "自动签到：$count 个吧未签到"
        fun summary(signed: Int, already: Int, failed: Int, pending: Int) =
            "已签到 ${signed + already} 个，失败 $failed 个" + if (pending > 0) "，待处理 $pending 个" else ""
        fun finishedAt(time: String) = "任务结束于 $time"
        fun taskFailure(code: String, message: String) = "任务未完成 · 错误码：$code\n$message"
        fun forumFailure(name: String, id: String, code: String, message: String) =
            "${name.ifEmpty { id }} · 错误码：$code\n$message"
        fun moreFailures(count: Int) = "另有 $count 个失败项，在模块内查看完整结果。"
    }
}
