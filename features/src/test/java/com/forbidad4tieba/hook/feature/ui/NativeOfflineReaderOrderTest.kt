package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.feature.ui.NativeOfflineReaderOrder.Reply
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets.SortMode
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets.HotOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeOfflineReaderOrderTest {
    @Test
    fun chronologicalOrderAndDescendingExactlyReverseEachOtherInEachAuthorScope() {
        val order = NativeOfflineReaderOrder(
            replies = listOf(
                Reply(42L, 10, 1L),
                Reply(71L, 100, 1L),
                Reply(7L, 200, 1L),
                Reply(72L, 50, 2L),
                Reply(8L, 30, 2L),
            ),
            firstAuthorId = 1L,
            hotOrders = emptyList(),
            defaultMode = SortMode.ASC,
        )
        fun replyIds(mode: SortMode, onlyAuthor: Boolean = false) =
            requireNotNull(order.window(mode, onlyAuthor, pageNumber = 1)).replyIds

        assertEquals(listOf(42L, 8L, 72L, 71L, 7L), replyIds(SortMode.ASC))
        assertEquals(replyIds(SortMode.ASC).reversed(), replyIds(SortMode.DESC))
        assertEquals(listOf(42L, 71L, 7L), replyIds(SortMode.ASC, onlyAuthor = true))
        assertEquals(replyIds(SortMode.ASC, true).reversed(), replyIds(SortMode.DESC, true))
    }

    @Test
    fun partialHotRankingAppendsEveryUnrankedReplyOnceAcrossPagesAndAuthorScope() {
        val replies = (1L..55L).map { Reply(it, (56 - it).toInt(), if (it % 2 == 0L) 1L else 2L) }
        val order = NativeOfflineReaderOrder(replies + replies[0], 1L, listOf(
            HotOrder(false, 4, 1, 1), HotOrder(false, 2, 1, 2), HotOrder(false, 4, 2, 1),
            HotOrder(false, 999, 1, 3), HotOrder(false, 6, 1, 0),
        ), SortMode.HOT)
        fun ids(mode: SortMode, author: Boolean = false): List<Long> {
            val first = requireNotNull(order.window(mode, author, 1))
            return (1..first.totalPages).flatMap { page ->
                val window = requireNotNull(order.window(mode, author, page))
                assertEquals(first.totalReplies, window.totalReplies)
                window.replyIds
            }
        }
        val ascending = (1L..55L).reversed().toList()
        assertEquals(ascending, ids(SortMode.ASC))
        assertEquals(ascending.reversed(), ids(SortMode.DESC))
        assertEquals(listOf(4L, 2L) + ascending.filter { it !in setOf(4L, 2L) }, ids(SortMode.HOT))
        assertEquals(55, order.window(SortMode.HOT, false, 1)!!.totalReplies)
        assertTrue(order.window(SortMode.HOT, false, 1)!!.hasHot)
        assertEquals(ascending.filter { it % 2 == 0L }, ids(SortMode.HOT, true))
        val unobservedAuthor = requireNotNull(order.window(SortMode.HOT, true, 1))
        assertFalse(unobservedAuthor.hasHot)
        assertEquals(SortMode.ASC, unobservedAuthor.sortMode)
    }

    @Test
    fun hotSortIsUnavailableWhenNoHotRankingDataWasSaved() {
        val order = NativeOfflineReaderOrder(
            replies = listOf(Reply(10L, 100, 1L), Reply(20L, 200, 2L)),
            firstAuthorId = 1L,
            hotOrders = emptyList(),
            defaultMode = SortMode.HOT,
        )
        val defaultAll = requireNotNull(order.window(SortMode.DEFAULT, onlyAuthor = false, pageNumber = 1))
        assertFalse(defaultAll.hasHot)
        assertEquals(SortMode.ASC, defaultAll.sortMode)
        assertEquals(listOf(10L, 20L), defaultAll.replyIds)

        val explicitHot = requireNotNull(order.window(SortMode.HOT, onlyAuthor = false, pageNumber = 1))
        assertFalse(explicitHot.hasHot)
        assertEquals(SortMode.ASC, explicitHot.sortMode)
    }
}
