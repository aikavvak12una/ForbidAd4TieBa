package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.feature.ui.NativeOfflineArchiveRepository.PortableReaderArchive.SearchHit
import com.forbidad4tieba.hook.feature.ui.NativeOfflineArchiveRepository.PortableReaderArchive.SearchPage
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportBlock

/** The ordered reader worker advances one source iterator and retains only its latest result page. */
internal class NativeOfflineReaderSearch(private val scan: (() -> Boolean) -> Sequence<SearchHit>) {
    private class Cursor(val query: String, var rows: Iterator<SearchHit>) {
        var consumed = 0
        var offset = -1
        var limit = 0
        var page: SearchPage? = null
    }

    private val lock = Any()
    @Volatile private var closed = false
    private var cursor: Cursor? = null

    fun page(query: String, offset: Int, limit: Int, isCurrent: () -> Boolean): SearchPage {
        require(query.isNotBlank() && query.length <= 200 && offset >= 0 && limit in 1..24)
        fun current() = !closed && isCurrent()
        check(current()) { "Reader search cancelled" }
        val prior = synchronized(lock) { cursor }
        if (prior?.query == query && prior.offset == offset && prior.limit == limit) return synchronized(lock) {
            check(current()) { "Reader search cancelled" }
            requireNotNull(prior.page)
        }
        val selected = prior?.takeIf { it.query == query && offset >= it.consumed } ?: Cursor(query,
            scan(::current).filter { hit ->
                check(current()) { "Reader search cancelled" }
                val post = hit.post
                val text = post.content.filterIsInstance<NativeOfflineTrialExportBlock.Text>().joinToString("") { it.value }
                (hit.parentId != null || post.floor != 1) &&
                    (text.contains(query, ignoreCase = true) || post.author?.nickname?.contains(query, ignoreCase = true) == true)
            }.map { it.copy(post = it.post.copy(subposts = emptyList(), subpostCount = null)) }.iterator())
        try {
            while (selected.consumed < offset && selected.rows.hasNext()) {
                check(current()) { "Reader search cancelled" }
                selected.rows.next()
                selected.consumed++
            }
            val hits = ArrayList<SearchHit>(limit)
            while (hits.size < limit && selected.rows.hasNext()) {
                check(current()) { "Reader search cancelled" }
                hits += selected.rows.next()
                selected.consumed++
            }
            val result = SearchPage(hits, selected.rows.hasNext())
            // A completed sequence must not retain the last source batch.
            if (!result.hasMore) selected.rows = emptyList<SearchHit>().iterator()
            selected.offset = offset
            selected.limit = limit
            selected.page = result
            synchronized(lock) {
                check(current()) { "Reader search cancelled" }
                cursor = selected
            }
            return result
        } catch (failure: Throwable) {
            synchronized(lock) { cursor = null }
            throw failure
        }
    }

    fun close() = synchronized(lock) {
        closed = true
        cursor = null
    }
}
