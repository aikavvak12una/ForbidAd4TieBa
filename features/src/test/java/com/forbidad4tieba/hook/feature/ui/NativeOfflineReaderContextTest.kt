package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets.PostOrderHint
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeOfflineReaderContextTest {
    @Test
    fun searchContextAndDisplayedPageUseTheSameLatestMetadataForDuplicatePosts() {
        val hints = listOf(PostOrderHint(1, 1, 1, 7), PostOrderHint(2, 2, 1000, 7)) +
            (2L..50L).map { PostOrderHint(it, it.toInt(), it.toInt(), 7) }
        val document = document(hints, listOf(hit(2)))
        try {
            val search = requireNotNull(document.render(requireNotNull(NativeOfflineThreadExportArchive.searchPath("match"))))
            assertTrue(search.contains("/page/asc/all/1.html#post-2"))
            assertTrue(requireNotNull(document.render("/page/asc/all/1.html")).contains("id=\"post-2\""))
        } finally { document.close() }
    }

    @Test
    fun openerSelectionUsesTheSameLatestMetadataAsDisplayedFloors() {
        val hints = listOf(PostOrderHint(1, 1, 1, 7), PostOrderHint(2, 1, 2, 8), PostOrderHint(1, 2, 3, 7))
        val document = document(hints, emptyList())
        try {
            val page = requireNotNull(document.render(document.startPath))
            assertTrue(page.contains("id=\"post-1\""))
            assertTrue(page.contains("id=\"post-2\""))
            assertTrue(page.indexOf("id=\"post-2\"") < page.indexOf("id=\"post-1\""))
        } finally { document.close() }
    }

    @Test
    fun contextPagesExcludeAnOpenerWithUnknownTimeAndPreserveSubfloorDestinations() {
        val hints = listOf(PostOrderHint(1, 1, 0, 7)) +
            (2L..50L).map { PostOrderHint(it, it.toInt(), it.toInt(), 7) }
        val document = document(hints, listOf(hit(25), hit(26), hit(99), hit(100, parentId = 26, page = 3)))
        try {
            val search = requireNotNull(document.render(requireNotNull(NativeOfflineThreadExportArchive.searchPath("match"))))
            assertTrue(search.contains("/page/asc/all/1.html#post-25"))
            assertTrue(search.contains("/page/asc/all/2.html#post-26"))
            assertTrue(!search.contains(".html#post-99"))
            assertTrue(search.contains("/replies/26/3.html#post-100"))
            assertTrue(requireNotNull(document.render("/page/asc/all/1.html")).contains("id=\"post-25\""))
            assertTrue(requireNotNull(document.render("/page/asc/all/2.html")).contains("id=\"post-26\""))
        } finally { document.close() }
    }

    private fun hit(id: Long, parentId: Long? = null, page: Int = 1) =
        NativeOfflineThreadExportArchive.ReaderSearchHit(post(id), parentId, id.toInt(), page)

    private fun post(id: Long) = NativeOfflineThreadExportArchive.Post(id.toString(), id.toInt(), id,
        content = listOf(NativeOfflineThreadExportArchive.ContentBlock.Text("match")))

    private fun document(hints: List<PostOrderHint>, hits: List<NativeOfflineThreadExportArchive.ReaderSearchHit>) =
        NativeOfflineThreadExportArchive.readerDocument(
            NativeOfflineThreadExportArchive.ThreadMetadata("123", "title", "forum", 1, 1), hints,
            search = { _, _, _, _ -> NativeOfflineThreadExportArchive.ReaderSearchPage(hits, false) },
        ) { ids -> NativeOfflineThreadExportArchive.ReaderPage(ids.map(::post), false) }
}
