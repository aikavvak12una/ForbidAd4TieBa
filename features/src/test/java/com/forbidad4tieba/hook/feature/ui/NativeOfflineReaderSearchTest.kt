package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportBlock
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportPost
import com.forbidad4tieba.hook.feature.ui.NativeOfflineArchiveRepository.PortableReaderArchive.SearchHit
import org.junit.Assert.*
import org.junit.Test

class NativeOfflineReaderSearchTest {
    @Test
    fun searchesAcrossTextBlocksAndSubfloorWithoutMatchingTheOpenerOrTruncatingLaterPages() {
        val rows = (1L..70L).map { id -> NativeOfflineTrialExportPost(id, id.toInt(), 0, null, null,
            listOf(NativeOfflineTrialExportBlock.Text("Hello"), NativeOfflineTrialExportBlock.Text("World"))) }
        var visited = 0
        val search = NativeOfflineReaderSearch { sequence {
            for (row in rows) {
                visited++
                yield(SearchHit(row, if (row.postId > 50) 9L else null, 9, 3))
            }
        } }
        val page = search.page("lowo", 24, 24) { true }
        assertEquals((26L..49L).toList(), page.hits.map { it.post.postId })
        assertTrue(page.hasMore)
        assertEquals(50, visited)
        val last = search.page("WORLD", 48, 24) { true }
        assertEquals((50L..70L).toList(), last.hits.map { it.post.postId })
        assertEquals(9L, last.hits.last().parentId)
        assertEquals(3, last.hits.last().page)
        assertFalse(last.hasMore)
    }

    @Test
    fun cancellationRejectsPartialResultsAndClosingRejectsCachedPages() {
        var active = true
        var visited = 0
        val search = NativeOfflineReaderSearch { sequence {
            for (id in 2L..90L) {
                visited++
                if (id == 40L) active = false
                yield(SearchHit(NativeOfflineTrialExportPost(id, id.toInt(), 0, null, null,
                    listOf(NativeOfflineTrialExportBlock.Text("match"))), null, id.toInt(), 1))
            }
        } }
        val first = search.page("match", 0, 24) { active }
        assertThrows(IllegalStateException::class.java) { search.page("match", 24, 24) { active } }
        assertEquals(39, visited)
        active = true
        assertEquals(first, search.page("match", 0, 24) { active })
        search.close()
        assertThrows(IllegalStateException::class.java) { search.page("match", 0, 24) { active } }
    }
}
