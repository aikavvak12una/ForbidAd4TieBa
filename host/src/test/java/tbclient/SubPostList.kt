package tbclient

class SubPostList(builder: Builder) : com.squareup.wire.Message() {
    @JvmField val id: Long? = builder.id
    @JvmField val time: Int? = builder.time
    @JvmField val content: List<PbContent>? = builder.content
    @JvmField val author_id: Long? = builder.author_id
    @JvmField val author: User? = builder.author
    @JvmField val retained: String? = builder.retained

    class Builder() {
        @JvmField var id: Long? = null
        @JvmField var time: Int? = null
        @JvmField var content: List<PbContent>? = null
        @JvmField var author_id: Long? = null
        @JvmField var author: User? = null
        @JvmField var retained: String? = null

        constructor(value: SubPostList) : this() {
            id = value.id
            time = value.time
            content = value.content
            author_id = value.author_id
            author = value.author
            retained = value.retained
        }

        @Suppress("UNUSED_PARAMETER")
        fun build(fillDefaults: Boolean): SubPostList = SubPostList(this)
    }
}
