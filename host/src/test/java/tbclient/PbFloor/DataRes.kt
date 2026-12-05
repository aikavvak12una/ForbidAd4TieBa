package tbclient.PbFloor

import tbclient.Page
import tbclient.Post
import tbclient.SubPostList
import tbclient.ThreadInfo

class DataRes(builder: Builder) : com.squareup.wire.Message() {
    @JvmField val current_tab: Int? = builder.current_tab
    @JvmField val post: Post? = builder.post
    @JvmField val thread: ThreadInfo? = builder.thread
    @JvmField val subpost_list: List<SubPostList>? = builder.subpost_list
    @JvmField val page: Page? = builder.page
    @JvmField val subpost_num: Int? = builder.subpost_num
    @JvmField val is_black_white: Int? = builder.is_black_white
    @JvmField val forum: String? = builder.forum
    @JvmField val display_forum: String? = builder.display_forum

    class Builder() {
        @JvmField var current_tab: Int? = null
        @JvmField var post: Post? = null
        @JvmField var thread: ThreadInfo? = null
        @JvmField var subpost_list: List<SubPostList>? = null
        @JvmField var page: Page? = null
        @JvmField var subpost_num: Int? = null
        @JvmField var is_black_white: Int? = null
        @JvmField var forum: String? = null
        @JvmField var display_forum: String? = null

        constructor(value: DataRes) : this() {
            current_tab = value.current_tab
            post = value.post
            thread = value.thread
            subpost_list = value.subpost_list
            page = value.page
            subpost_num = value.subpost_num
            is_black_white = value.is_black_white
            forum = value.forum
            display_forum = value.display_forum
        }

        @Suppress("UNUSED_PARAMETER")
        fun build(fillDefaults: Boolean): DataRes = DataRes(this)
    }
}
