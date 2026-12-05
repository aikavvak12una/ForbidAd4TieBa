package tbclient

class Post(builder: Builder) : com.squareup.wire.Message() {
    @JvmField val id: Long? = builder.id
    @JvmField val tid: Long? = builder.tid
    @JvmField val content: List<PbContent>? = builder.content
    @JvmField val author_id: Long? = builder.author_id
    @JvmField val author: User? = builder.author

    class Builder() {
        @JvmField var id: Long? = null
        @JvmField var tid: Long? = null
        @JvmField var content: List<PbContent>? = null
        @JvmField var author_id: Long? = null
        @JvmField var author: User? = null

        constructor(value: Post) : this() {
            id = value.id
            tid = value.tid
            content = value.content
            author_id = value.author_id
            author = value.author
        }

        @Suppress("UNUSED_PARAMETER")
        fun build(fillDefaults: Boolean): Post = Post(this)
    }
}

class ThreadInfo(builder: Builder) : com.squareup.wire.Message() {
    @JvmField val id: Long? = builder.id

    class Builder() {
        @JvmField var id: Long? = null

        constructor(value: ThreadInfo) : this() { id = value.id }

        @Suppress("UNUSED_PARAMETER")
        fun build(fillDefaults: Boolean): ThreadInfo = ThreadInfo(this)
    }
}

class Page(builder: Builder) : com.squareup.wire.Message() {
    @JvmField val current_page: Int? = builder.current_page
    @JvmField val total_page: Int? = builder.total_page
    @JvmField val new_total_page: Int? = builder.new_total_page
    @JvmField val has_more: Int? = builder.has_more
    @JvmField val has_prev: Int? = builder.has_prev
    @JvmField val page_size: Int? = builder.page_size
    @JvmField val total_count: Int? = builder.total_count

    class Builder() {
        @JvmField var current_page: Int? = null
        @JvmField var total_page: Int? = null
        @JvmField var new_total_page: Int? = null
        @JvmField var has_more: Int? = null
        @JvmField var has_prev: Int? = null
        @JvmField var page_size: Int? = null
        @JvmField var total_count: Int? = null

        constructor(value: Page) : this() {
            current_page = value.current_page
            total_page = value.total_page
            new_total_page = value.new_total_page
            has_more = value.has_more
            has_prev = value.has_prev
            page_size = value.page_size
            total_count = value.total_count
        }

        @Suppress("UNUSED_PARAMETER")
        fun build(fillDefaults: Boolean): Page = Page(this)
    }
}

class PbContent(builder: Builder) : com.squareup.wire.Message() {
    @JvmField val type: Int? = builder.type
    @JvmField val text: String? = builder.text
    @JvmField val uid: Long? = builder.uid
    @JvmField val portrait: String? = builder.portrait
    @JvmField val link: String? = builder.link
    @JvmField val cdn_src_active: String? = builder.cdn_src_active
    @JvmField val cdn_src: String? = builder.cdn_src
    @JvmField val src: String? = builder.src
    @JvmField val big_cdn_src: String? = builder.big_cdn_src
    @JvmField val big_src: String? = builder.big_src
    @JvmField val origin_src: String? = builder.origin_src
    @JvmField val is_long_pic: Int? = builder.is_long_pic
    @JvmField val show_original_btn: Int? = builder.show_original_btn

    class Builder() {
        @JvmField var type: Int? = null
        @JvmField var text: String? = null
        @JvmField var uid: Long? = null
        @JvmField var portrait: String? = null
        @JvmField var link: String? = null
        @JvmField var cdn_src_active: String? = null
        @JvmField var cdn_src: String? = null
        @JvmField var src: String? = null
        @JvmField var big_cdn_src: String? = null
        @JvmField var big_src: String? = null
        @JvmField var origin_src: String? = null
        @JvmField var is_long_pic: Int? = null
        @JvmField var show_original_btn: Int? = null

        constructor(value: PbContent) : this() {
            type = value.type
            text = value.text
            uid = value.uid
            portrait = value.portrait
            link = value.link
            cdn_src_active = value.cdn_src_active
            cdn_src = value.cdn_src
            src = value.src
            big_cdn_src = value.big_cdn_src
            big_src = value.big_src
            origin_src = value.origin_src
            is_long_pic = value.is_long_pic
            show_original_btn = value.show_original_btn
        }

        @Suppress("UNUSED_PARAMETER")
        fun build(fillDefaults: Boolean): PbContent = PbContent(this)
    }
}
