package tbclient.NestMore

import tbclient.SubPostList

class NestMoreResIdl(@JvmField val data: DataRes?) {
    class Builder(source: NestMoreResIdl) {
        @JvmField var data = source.data
        @Suppress("UNUSED_PARAMETER")
        fun build(fillDefaults: Boolean) = NestMoreResIdl(data)
    }
}

class DataRes(@JvmField val post_list: List<SubPostList>?, val page: Any, val remaining: Int) {
    class Builder(private val source: DataRes) {
        @JvmField var post_list = source.post_list
        @Suppress("UNUSED_PARAMETER")
        fun build(fillDefaults: Boolean) = DataRes(post_list, source.page, source.remaining)
    }
}
