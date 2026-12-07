package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.feature.ui.NativeOfflineArchiveDb.HotPageWrite
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialSubfloorTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets.HotPage
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportAuthor
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportBlock
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportPost
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialAuthorBadge
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialAuthorDetails
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialLink
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialCachedPost
import com.forbidad4tieba.hook.ui.UiText.NativeOfflineTrial as Text
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import sun.misc.Unsafe

class NativeOfflineArchiveRepositoryTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun rankingOnlyBatchChangesContentButTimestampOnlyBatchDoesNot() {
        assertTrue(NativeOfflineArchiveDb.BatchWrite(subfloorHotPages = listOf(
            NativeOfflineArchiveDb.SubfloorHotPageWrite(20, 1, mapOf(21L to 1), true))).hasChanges)
        assertFalse(NativeOfflineArchiveDb.BatchWrite(updatedAt = 123L).hasChanges)
    }

    @Test fun inlineRepliesSeedPreviewsMergeAppendsAndKeepTheParentPreview(): Unit = checkInlineReplies(false)

    @Test fun favoriteAfterInlineExpansionRetainsChildrenOfAnOverlappingParent(): Unit = checkInlineReplies(true)

    @Test fun inlineExpansionKeepsDisplayedHotOrderAndCountsOnlyCommittedNewChildren() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val worker = Executors.newSingleThreadScheduledExecutor()
        fun child(id: Long) = NativeOfflineTrialExportPost(id, 0, id.toInt(), 42, null,
            listOf(NativeOfflineTrialExportBlock.Text("reply-$id")))
        fun cached(id: Long) = NativeOfflineTrialCachedPost::class.java.declaredConstructors.single { it.parameterCount == 9 }
            .apply { isAccessible = true }.newInstance(id, 1001L, 0, id.toInt(), null, emptyList<Any>(), emptyList<Any>(), null, null)
            as NativeOfflineTrialCachedPost
        fun visit(added: List<Long>, displayed: List<Long>, seed: Boolean = false): NativeOfflineArchiveSession.Summary {
            val session = storageSession(repo, worker, encodeCachedPost = { value ->
                NativeOfflineTrialTargets.EncodedReply(NativeOfflineTrialTargets.EncodedPost(value.id, 0,
                    value.id.toInt(), 42, 0, child(value.id), emptyList(), emptyList()), null)
            })
            try {
                if (seed) {
                    val parent = NativeOfflineTrialExportPost(20, 2, 1, 42, null, emptyList(),
                        listOf(103L, 101L, 102L).map(::child), subpostCount = 8)
                    session.enqueueCapture(NativeOfflineTrialTargets.Capture(1, NativeOfflineTrialTargets.ExtractedCapture(
                        1, "T", "F", 0, true, listOf(NativeOfflineTrialTargets.EncodedPost(20, 2, 1, 42, 0,
                            parent, emptyList(), emptyList())), emptyList(), null)))
                }
                if (added.isNotEmpty()) repeat(2) {
                    session.enqueueCachedSubfloor("20", added.map(::cached), displayed.withIndex().associate { (index, id) -> id to index + 1 })
                }
                val done = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
                session.finishAndFlush(done::complete)
                return done.get(10, TimeUnit.SECONDS).getOrThrow()
            } finally { session.cancel() }
        }
        try {
            val initial = visit(emptyList(), emptyList(), seed = true)
            assertEquals(3, initial.addedSubreplyCount)
            val previewReader = repo.readPortableReaderArchive("34", "1001", portableStamp)!!
            val previewDocument = NativeOfflineThreadExporter.portableReader("34", previewReader)
            try {
                val previewHtml = previewDocument.render("/replies/20/hot/1.html")!!
                assertEquals(listOf("reply-103", "reply-101", "reply-102"),
                    Regex("reply-10[1-3]").findAll(previewHtml).map { it.value }.toList())
            } finally { previewDocument.close() }
            val displayed = listOf(103L, 101L, 102L, 105L, 104L)
            val expanded = visit(listOf(105L, 104L), displayed)
            assertEquals(0, expanded.addedReplyCount)
            assertEquals(2, expanded.addedSubreplyCount)
            assertEquals("副本已保存，新增2条评论（含2条楼中楼回复），0张图片",
                Text.savedSummary(expanded.addedReplyCount, expanded.addedSubreplyCount, expanded.addedImageCount))
            val reader = repo.readPortableReaderArchive("34", "1001", portableStamp)!!
            assertEquals(displayed, reader.readSubfloor(20, NativeOfflineArchiveDb.SubfloorOrder.HOT, 0, 24)!!.subposts[20L]!!.map { it.postId })
            assertEquals((101L..105L).toList(), reader.readSubfloor(20, NativeOfflineArchiveDb.SubfloorOrder.EARLIEST, 0, 24)!!.subposts[20L]!!.map { it.postId })
            val repeated = visit(listOf(105L, 104L), displayed)
            assertEquals(0, repeated.addedSubreplyCount)
            assertEquals(0, repeated.addedReplyCount)
        } finally { worker.shutdownNow() }
    }

    @Test fun savedHotRanksDefaultToHotWithoutReaderWritesOrRankingEarliestOnlyReplies() {
        val memory = InMemoryArchiveDb()
        var writes = 0
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { object : NativeOfflineArchiveDb by memory {
            override fun applyBatch(key: NativeOfflineArchiveDb.ThreadKey, batch: NativeOfflineArchiveDb.BatchWrite) {
                writes++; memory.applyBatch(key, batch)
            }
        } }
        val preview = listOf(103L, 101L, 102L).map { id ->
            NativeOfflineTrialExportPost(id, 0, id.toInt(), null, null, listOf(NativeOfflineTrialExportBlock.Text("reply-$id")))
        }
        val parent = portablePost(20, 2, 1).copy(portable = NativeOfflinePortableArchive.encodePost(
            NativeOfflineTrialExportPost(20, 2, 1, null, null, emptyList(), preview, subpostCount = 8)))
        val key = NativeOfflineArchiveDb.ThreadKey("1001", portableStamp)
        // Current captures commit preview ranks alongside the replies.
        memory.applyBatch(key, NativeOfflineArchiveDb.BatchWrite(threadHeader = portableHeader(),
            posts = listOf(parent, portablePost(30, 3, 1)),
            subposts = (preview + NativeOfflineTrialExportPost(104, 0, 104, null, null, emptyList())).map { child ->
                NativeOfflineArchiveDb.SubpostRecord(20, child.postId, child.createdAt, null, byteArrayOf(), NativeOfflinePortableArchive.encodePost(child))
            } + NativeOfflineArchiveDb.SubpostRecord(30, 301, 1, null, byteArrayOf(), NativeOfflinePortableArchive.encodePost(
                NativeOfflineTrialExportPost(301, 0, 1, null, null, emptyList()))),
            subfloorHotPages = listOf(NativeOfflineArchiveDb.SubfloorHotPageWrite(20, 1,
                preview.withIndex().associate { it.value.postId to it.index + 1 }, preview = true))))
        val savedTimes = memory.readThread(key)!!
        val reader = repo.readPortableReaderArchive("34", "1001", portableStamp)!!
        assertEquals(savedTimes, memory.readThread(key))
        assertEquals(listOf(103L, 101L, 102L, 104L), reader.readSubfloor(20, NativeOfflineArchiveDb.SubfloorOrder.HOT, 0, 24)!!.subposts[20L]!!.map { it.postId })
        val document = NativeOfflineThreadExporter.portableReader("34", reader)
        try {
            val main = document.render(document.startPath)!!
            assertTrue(main.contains("href=\"/replies/20/hot/1.html\""))
            val hot = document.render("/replies/20/hot/1.html")!!
            assertFalse(hot.contains("未保存热门排序"))
            assertFalse(hot.contains("其余按时间正序排列"))
            assertTrue(hot.contains(">热门</strong>"))
            assertTrue(hot.contains("href=\"/replies/20/1.html#replies\">最早</a>"))
            val noRanks = document.render("/replies/30/hot/1.html")!!
            assertFalse(noRanks.contains("未保存热门排序"))
            assertTrue(noRanks.contains("post-301"))
            assertTrue(noRanks.contains("data-end=\"已到末尾，共保存 1 条评论\""))
        } finally { document.close() }
        assertEquals(0, writes)
        repo.readPortableReaderArchive("34", "1001", portableStamp)
        assertEquals(0, writes)
        repo.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(subfloorHotPages = listOf(
            NativeOfflineArchiveDb.SubfloorHotPageWrite(20, 1, mapOf(104L to 1, 102L to 2, 101L to 3, 103L to 4), true))))
        repo.readPortableReaderArchive("34", "1001", portableStamp)
        assertEquals(listOf(104L, 102L, 101L, 103L), memory.readSubfloorHotOrders(key).filter { it.current }.sortedBy { it.position }.map { it.postId })
        assertEquals(1, writes)
        repo.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(subfloorHotPages = listOf(
            NativeOfflineArchiveDb.SubfloorHotPageWrite(20, 1, mapOf(103L to 1, 101L to 2, 102L to 3), preview = true))))
        assertEquals(1, writes)
        assertEquals(listOf(104L, 102L, 101L, 103L), memory.readSubfloorHotOrders(key).filter { it.current }.sortedBy { it.position }.map { it.postId })
    }

    @Test fun rejectedCaptureReportsFailureAndPreservesAlreadySavedContent() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        repo.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(threadHeader = portableHeader(), posts = listOf(portablePost(20, 2, 1))))
        val worker = Executors.newSingleThreadScheduledExecutor()
        val session = storageSession(repo, worker)
        try {
            // Extraction fails before any rows can be produced; finish must not report a successful revisit.
            session.enqueueCapture(NativeOfflineTrialTargets.Capture(1, Any()))
            val finished = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(finished::complete)
            assertTrue(finished.get(10, TimeUnit.SECONDS).isFailure)
            assertEquals(listOf(20L), repo.readPortableThread("34", "1001", portableStamp)!!.content.posts.map { it.postId })
        } finally { session.cancel(); worker.shutdownNow() }
    }

    @Test fun captureRankingCannotReferToAnUnstoredReplyOrDisplaceHealthyRanksWithOnlyInvalidRows() {
        val memory = InMemoryArchiveDb()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { memory }
        val child = NativeOfflineTrialExportPost(101, 0, 1, null, null, emptyList())
        repo.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(threadHeader = portableHeader(),
            posts = listOf(portablePost(20, 2, 1)),
            subposts = listOf(NativeOfflineArchiveDb.SubpostRecord(20, 101, 1, null, byteArrayOf(), NativeOfflinePortableArchive.encodePost(child))),
            subfloorHotPages = listOf(NativeOfflineArchiveDb.SubfloorHotPageWrite(20, 1, mapOf(102L to 1, 101L to 2), true))))
        val key = NativeOfflineArchiveDb.ThreadKey("1001", portableStamp)
        val healthy = memory.readSubfloorHotOrders(key)
        assertEquals(listOf(NativeOfflineArchiveDb.SubfloorHotOrder(20, 101, 1, 2)), healthy)
        repo.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(
            subfloorHotPages = listOf(NativeOfflineArchiveDb.SubfloorHotPageWrite(20, 1, mapOf(999L to 1), true))))
        assertEquals(healthy, memory.readSubfloorHotOrders(key))
    }

    @Test fun generationCheckAndReplyReadCannotInterleaveWithDeleteAndRecreate() {
        val memory = InMemoryArchiveDb()
        val worker = Executors.newSingleThreadExecutor()
        val armed = java.util.concurrent.atomic.AtomicBoolean(false)
        var replacement: java.util.concurrent.Future<*>? = null
        val key = NativeOfflineArchiveDb.ThreadKey("1001", portableStamp)
        fun store(id: Long) = memory.applyBatch(key, NativeOfflineArchiveDb.BatchWrite(threadHeader = portableHeader(),
            posts = listOf(portablePost(20, 2, 1)), subposts = listOf(NativeOfflineArchiveDb.SubpostRecord(20, id, 1, null, byteArrayOf(),
                NativeOfflinePortableArchive.encodePost(NativeOfflineTrialExportPost(id, 0, 1, null, null, emptyList()))))))
        val database = object : NativeOfflineArchiveDb by memory {
            override fun findGenerationId(key: NativeOfflineArchiveDb.ThreadKey): Long? {
                val id = memory.findGenerationId(key)
                if (armed.getAndSet(false)) {
                    replacement = worker.submit { synchronized(this) { memory.deleteThread("1001"); store(102) } }
                    // Without a compound read lock, replacement completes between check and lookup.
                    if (!Thread.holdsLock(this)) replacement!!.get(5, TimeUnit.SECONDS)
                }
                return id
            }
        }
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { database }
        try {
            store(101)
            val reader = requireNotNull(repo.readPortableReaderArchive("34", "1001", portableStamp))
            armed.set(true)
            val page = requireNotNull(reader.readSubfloor(20, NativeOfflineArchiveDb.SubfloorOrder.HOT, 0, 24))
            assertEquals(listOf(101L), page.subposts[20L]!!.map { it.postId })
            replacement!!.get(5, TimeUnit.SECONDS)
            assertNull(reader.readSubfloor(20, NativeOfflineArchiveDb.SubfloorOrder.HOT, 0, 24))
        } finally { worker.shutdownNow() }
    }

    private fun checkInlineReplies(expandedBeforeFavorite: Boolean) {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val worker = Executors.newSingleThreadScheduledExecutor()
        fun child(id: Long) = NativeOfflineTrialExportPost(id, 0, id.toInt(), 42, null,
            listOf(NativeOfflineTrialExportBlock.Text("reply-$id")))
        fun cached(id: Long, children: List<NativeOfflineTrialCachedPost> = emptyList()) =
            NativeOfflineTrialCachedPost::class.java.declaredConstructors.single { it.parameterCount == 9 }
                .apply { isAccessible = true }.newInstance(id, 1001L, 0, id.toInt(), null, emptyList<Any>(), children, null, null)
                as NativeOfflineTrialCachedPost
        val session = storageSession(repo, worker, encodeCachedPost = { value ->
            NativeOfflineTrialTargets.EncodedReply(NativeOfflineTrialTargets.EncodedPost(value.id, 0,
                value.id.toInt(), 42, 0, child(value.id), emptyList(), emptyList()), null)
        })
        val preview = listOf(103L, 101L, 102L).map(::child)
        val parent = NativeOfflineTrialExportPost(20, 2, 1, 42, null, emptyList(), preview, subpostCount = 23)
        val main = NativeOfflineTrialTargets.EncodedPost(20, 2, 1, 42, 0, parent, emptyList(), emptyList())
        val appended = (104L..113L).reversed().map { cached(it) }
        try {
            session.enqueueCapture(NativeOfflineTrialTargets.Capture(1, NativeOfflineTrialTargets.ExtractedCapture(
                1, "T", "F", 0, true, listOf(main), emptyList(), null)),
                cachedPosts = if (expandedBeforeFavorite) listOf(cached(20, preview.map { cached(it.postId) } + appended)) else emptyList())
            if (!expandedBeforeFavorite) session.enqueueCachedSubfloor("20", appended)
            session.enqueueCachedSubfloor("20", appended) // repeated delivery is idempotent
            val done = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(done::complete)
            assertTrue(done.get(10, TimeUnit.SECONDS).getOrThrow().saved)
            val saved = requireNotNull(repo.readPortableReaderArchive("34", "1001", portableStamp))
            assertEquals(13, saved.subfloorCounts[20L])
            assertEquals(preview, saved.readPage(listOf(20))!!.posts.single().subposts)
            assertEquals((101L..113L).toList(), saved.readSubfloor(20, NativeOfflineArchiveDb.SubfloorOrder.EARLIEST, 0, 24)
                ?.subposts?.get(20L)?.map { it.postId })
            assertEquals(preview.map { it.postId } + if (expandedBeforeFavorite) appended.map { it.id } else (104L..113L).toList(), saved.readSubfloor(20, NativeOfflineArchiveDb.SubfloorOrder.HOT, 0, 24)
                ?.subposts?.get(20L)?.map { it.postId })
        } finally { session.cancel(); worker.shutdownNow() }
    }

    @Test fun subfloorHotResponsesKeepServerOrderAcrossChunkFailurePaginationAndExport() {
        val memory = InMemoryArchiveDb()
        var failures = 0
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { object : NativeOfflineArchiveDb by memory {
            override fun applyBatch(key: NativeOfflineArchiveDb.ThreadKey, batch: NativeOfflineArchiveDb.BatchWrite) {
                if (failures == 0 && batch.subfloorHotPages.isNotEmpty()) { failures++; error("Transient ranking write failure") }
                memory.applyBatch(key, batch)
            }
        } }
        repo.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(threadHeader = portableHeader(), posts = listOf(portablePost(10, 1, 1))))
        fun response(ids: List<Long>, hotPage: Int?) = NativeOfflineTrialSubfloorTargets.ExtractedPage("10", byteArrayOf(), ids.map { id ->
            NativeOfflineTrialSubfloorTargets.EncodedSubpost(id, id.toInt(), null, byteArrayOf(), emptyList(), emptyList(),
                NativeOfflineTrialExportPost(id, 0, id.toInt(), null, null, listOf(NativeOfflineTrialExportBlock.Text("reply-$id"))))
        }, emptyList(), emptyList(), hotPage)
        fun page(response: NativeOfflineTrialSubfloorTargets.ExtractedPage) = NativeOfflineTrialSubfloorTargets.Page::class.java
            .getDeclaredConstructor(String::class.java, String::class.java, Any::class.java).newInstance("10", "1001", response)
        val first = (101L..140L).reversed().toList()
        val second = listOf(142L, 141L)
        val worker = Executors.newSingleThreadScheduledExecutor()
        val responses = java.util.concurrent.ConcurrentHashMap<NativeOfflineTrialSubfloorTargets.Page, NativeOfflineTrialSubfloorTargets.ExtractedPage>()
        val session = storageSession(repo, worker, extractSubfloor = { responses.getValue(it) })
        fun enqueue(response: NativeOfflineTrialSubfloorTargets.ExtractedPage) { val input = page(response); responses[input] = response; session.enqueueSubfloor(input) }
        try {
            enqueue(response(first, 1)); enqueue(response(second, 2))
            enqueue(response(listOf(100L), null))
            enqueue(response(first, 1))
            val done = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(done::complete)
            assertEquals(1, done.get(10, TimeUnit.SECONDS).getOrThrow().subfloorCount)
            assertEquals(1, failures)
            val reader = requireNotNull(repo.readPortableReaderArchive("34", "1001", portableStamp))
            assertEquals(43, reader.subfloorCounts[10L])
            assertEquals(first + second + 100L, reader.readSubfloor(10, NativeOfflineArchiveDb.SubfloorOrder.HOT, 0, 60)!!.subposts[10L]!!.map { it.postId })
            assertEquals((100L..142L).toList(), reader.readSubfloor(10, NativeOfflineArchiveDb.SubfloorOrder.EARLIEST, 0, 60)!!.subposts[10L]!!.map { it.postId })
            val document = NativeOfflineThreadExporter.portableReader("34", reader)
            try {
                fun ids(path: String) = (1..2).flatMap { page ->
                    Regex("<article id=\"post-([0-9]+)\"").findAll(document.render("$path$page.html")!!)
                        .map { it.groupValues[1].toLong() }.filter { it != 10L }.toList()
                }
                assertEquals((100L..142L).toList(), ids("/replies/10/"))
                assertEquals(first + second + 100L, ids("/replies/10/hot/"))
                val hotHtml = document.render("/replies/10/hot/1.html")!!
                assertFalse(hotHtml.contains("其中 42 条保留热门顺序，其余按时间正序排列"))
                assertTrue(hotHtml.contains("data-end=\"已到末尾，共保存 43 条评论\""))
            } finally { document.close() }
            val saved = requireNotNull(repo.readPortableThread("34", "1001", portableStamp))
            val model = org.json.JSONObject(NativeOfflineArchiveTransfer.export(saved, "34").model)
            val plan = NativeOfflineArchiveTransfer.prepare(model, emptyMap())
            val imported = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
            NativeOfflineArchiveTransfer.apply(imported, "34", plan) { true }
            assertEquals(saved.subfloorHotOrders.filter { it.current }.toSet(), imported.readPortableThread("34", "1001", portableStamp)!!.subfloorHotOrders.toSet())
            model.remove("subfloorHot")
            assertTrue(NativeOfflineArchiveTransfer.prepare(model, emptyMap()).batch.subfloorHotPages.isEmpty())
        } finally { session.cancel(); worker.shutdownNow() }
    }

    @Test fun subfloorRankingReplacementIsIsolatedByParentAndIdenticalVisitsDoNotWrite() {
        val memory = InMemoryArchiveDb()
        var writes = 0
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { object : NativeOfflineArchiveDb by memory {
            override fun applyBatch(key: NativeOfflineArchiveDb.ThreadKey, batch: NativeOfflineArchiveDb.BatchWrite) { writes++; memory.applyBatch(key, batch) }
        } }
        val batch = NativeOfflineArchiveDb.BatchWrite(threadHeader = portableHeader(), posts = listOf(portablePost(10, 1, 1), portablePost(20, 2, 2)),
            subposts = listOf(10L to 101L, 20L to 201L).map { (parent, id) -> NativeOfflineArchiveDb.SubpostRecord(parent, id, 1, null, byteArrayOf(), NativeOfflinePortableArchive.encodePost(
                NativeOfflineTrialExportPost(id, 0, 1, null, null, emptyList()))) },
            subfloorHotPages = listOf(NativeOfflineArchiveDb.SubfloorHotPageWrite(10, 1, mapOf(101L to 1), true), NativeOfflineArchiveDb.SubfloorHotPageWrite(20, 1, mapOf(201L to 1), true)))
        repo.applyPortableBatch("34", "1001", batch)
        val repeat = NativeOfflineArchiveDb.BatchWrite(subfloorHotPages = listOf(batch.subfloorHotPages.first()))
        repo.applyPortableBatch("34", "1001", repeat)
        assertEquals(1, writes)
        repo.applyPortableBatch("34", "1001", repeat.copy(subfloorHotPages = listOf(NativeOfflineArchiveDb.SubfloorHotPageWrite(10, 2, mapOf(101L to 1), true))))
        val ranks = repo.readPortableThread("34", "1001", portableStamp)!!.subfloorHotOrders
        assertEquals(2, ranks.single { it.parentId == 10L }.page)
        assertEquals(1, ranks.single { it.parentId == 20L }.page)
    }

    @Test fun sequentialSearchPagesDoNotRereadEarlierPortableBatches() {
        val memory = InMemoryArchiveDb()
        val reads = ArrayList<List<Long>>()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { object : NativeOfflineArchiveDb by memory {
            override fun readPortablePage(generationId: Long, hostStamp: String, postIds: List<Long>,
                coverage: NativeOfflinePortableArchive.Coverage): NativeOfflinePortableArchive.Content? {
                reads += postIds.toList()
                return memory.readPortablePage(generationId, hostStamp, postIds, coverage)
            }
        } }
        repo.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = portableHeader(), posts = (1L..74L).map { id ->
                portablePost(id, id.toInt(), 1).copy(portable = NativeOfflinePortableArchive.encodePost(
                    NativeOfflineTrialExportPost(id, id.toInt(), 1, null, null,
                        listOf(NativeOfflineTrialExportBlock.Text("Hello"), NativeOfflineTrialExportBlock.Text("World"))))
                )
            },
        ))
        val saved = requireNotNull(repo.readPortableReaderArchive("34", "1001", portableStamp))
        val first = saved.search("lowo", 0, 24)
        assertEquals((2L..25L).toList(), first.hits.map { it.post.postId })
        val afterFirst = reads.size
        assertEquals(first, saved.search("lowo", 0, 24))
        assertEquals(afterFirst, reads.size)
        val pages = listOf(first) + listOf(24, 48, 72).map { saved.search("lowo", it, 24) }
        assertEquals((2L..74L).toList(), pages.flatMap { it.hits }.map { it.post.postId })
        assertFalse(pages.last().hasMore)
        assertEquals(74, reads.flatten().size)
        assertEquals(first, saved.search("lowo", 0, 24))
        assertEquals(first.hits, saved.search("WORLD", 0, 24).hits)
        NativeOfflineThreadExporter.portableReader("34", saved).close()
        assertThrows(IllegalStateException::class.java) { saved.search("WORLD", 0, 24) }
    }

    @Test fun incrementalAssetLinksDoNotReadAllPreviouslySavedMediaAndAvatars() {
        val memory = InMemoryArchiveDb()
        var fullReads = 0
        val committedBatches = ArrayList<NativeOfflineArchiveDb.BatchWrite>()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { object : NativeOfflineArchiveDb by memory {
            override fun applyBatch(key: NativeOfflineArchiveDb.ThreadKey, batch: NativeOfflineArchiveDb.BatchWrite) {
                committedBatches += batch
                memory.applyBatch(key, batch)
            }
            override fun readThreadMedia(key: NativeOfflineArchiveDb.ThreadKey): List<NativeOfflineArchiveDb.MediaRecord> {
                fullReads++
                return memory.readThreadMedia(key)
            }
            override fun readThreadAvatars(key: NativeOfflineArchiveDb.ThreadKey): List<NativeOfflineArchiveDb.AvatarRecord> {
                fullReads++
                return memory.readThreadAvatars(key)
            }
        } }
        val images = (1..64).map { id -> NativeOfflineArchiveDb.MediaRecord("%064x".format(id), "images/$id.jpg", false, null, 1, 0) }
        val avatars = images.map { NativeOfflineArchiveDb.AvatarRecord(it.key, "avatars/${it.key}.jpg", 1) }
        repo.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(threadHeader = portableHeader(),
            media = images, avatars = avatars, threadMediaKeys = images.map { it.key }, threadAvatarKeys = avatars.map { it.key }))
        val committed = committedBatches.size
        val existing = images.first().key
        repo.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(
            threadMediaKeys = listOf(existing), threadAvatarKeys = listOf(existing)))
        assertEquals(committed, committedBatches.size)
        assertEquals(0, fullReads)
        val added = "f".repeat(64)
        repo.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(
            media = listOf(images.first().copy(key = added)), avatars = listOf(avatars.first().copy(key = added)),
            threadMediaKeys = listOf(existing, added), threadAvatarKeys = listOf(existing, added)))
        assertEquals(listOf(added), committedBatches.last().threadMediaKeys)
        assertEquals(listOf(added), committedBatches.last().threadAvatarKeys)
    }

    @Test fun expandedReplyRetainsRealBodyPunctuationBeforeAnImage() {
        val content = listOf(NativeOfflineTrialExportBlock.Text(":"),
            NativeOfflineTrialExportBlock.Image("a".repeat(64), "image", 10, 20),
            NativeOfflineTrialExportBlock.Text("正文"))
        val child = NativeOfflineTrialExportPost(21L, 0, 2, 30L, null, content)
        val preview = child.copy(content = listOf(NativeOfflineTrialExportBlock.Text(" : ")) + content)
        assertEquals(content, NativeOfflinePortableArchive.mergeReplyForReading(child, preview).content)
    }

    @Test fun capturedInlinePrefixesDoNotBecomeExpandedReplySuffixes() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val worker = Executors.newSingleThreadScheduledExecutor()
        val bodies = listOf(
            listOf(NativeOfflineTrialExportBlock.Text("正文")),
            listOf(NativeOfflineTrialExportBlock.Text("回复 "), NativeOfflineTrialExportBlock.Text("收件人", NativeOfflineTrialLink.User(43)),
                NativeOfflineTrialExportBlock.Text(" :正文")),
        )
        val children = bodies.mapIndexed { index, body -> NativeOfflineTrialExportPost(21L + index, 0, 2, 42, null, body) }
        val previews = children.mapIndexed { index, child -> child.copy(content = if (index == 0)
            listOf(NativeOfflineTrialExportBlock.Text(" : ")) + child.content else
            listOf(NativeOfflineTrialExportBlock.Text(" 回复 ")) + child.content.drop(1)) }
        val parent = NativeOfflineTrialExportPost(20, 2, 1, 42, null, emptyList(), previews)
        val capture = NativeOfflineTrialTargets.Capture(1, NativeOfflineTrialTargets.ExtractedCapture(1, "T", "F", 0, true,
            listOf(NativeOfflineTrialTargets.EncodedPost(20, 2, 1, 42, 0, parent, emptyList(), emptyList())), emptyList(), null))
        val session = storageSession(repo, worker)
        try {
            session.enqueueCapture(capture)
            val done = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(done::complete)
            done.get(10, TimeUnit.SECONDS).getOrThrow()
            repo.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(subposts = children.map { child ->
                NativeOfflineArchiveDb.SubpostRecord(20, child.postId, child.createdAt, child.authorId, byteArrayOf(), NativeOfflinePortableArchive.encodePost(child))
            }))
            val saved = repo.readPortableThread("34", "1001", portableStamp)!!
            assertEquals(bodies, saved.content.subposts[20L]!!.sortedBy { it.postId }.map { it.content })
            assertEquals(previews, saved.content.posts.single().subposts)
        } finally { session.cancel(); worker.shutdownNow() }
    }

    @Test fun expandedReplyAndSearchDoNotAppendThePreviewNameSeparator() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val text = NativeOfflineTrialExportBlock.Text("正文：保留")
        val separator = NativeOfflineTrialExportBlock.Text(" : ")
        val child = NativeOfflineTrialExportPost(21L, 0, 2, 30L, null, listOf(text))
        val preview = child.copy(content = listOf(separator, text))
        val parent = NativeOfflineTrialExportPost(20L, 2, 2, 30L, null,
            listOf(NativeOfflineTrialExportBlock.Text("主回复")), listOf(preview), subpostCount = 1)
        repo.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = portableHeader(),
            posts = listOf(portablePost(10L, 1, 1), portablePost(20L, 2, 2).copy(
                portable = NativeOfflinePortableArchive.encodePost(parent))),
            subposts = listOf(NativeOfflineArchiveDb.SubpostRecord(20L, 21L, 2, 30L, byteArrayOf(),
                NativeOfflinePortableArchive.encodePost(child))),
        ))
        val saved = requireNotNull(repo.readPortableReaderArchive("34", "1001", portableStamp))
        val reader = NativeOfflineThreadExporter.portableReader("34", saved)
        reader.render(reader.startPath)
        val html = requireNotNull(reader.render("/replies/20/1.html")).substringAfter("<body>")
        assertTrue(html.contains(">正文：保留</p>"))
        assertFalse(html.contains("正文：保留 : "))
        assertEquals(listOf(text), saved.search("正文", 0, 24).hits.single().post.content)
        // Reading must not rewrite the stored host preview or remove legitimate punctuation.
        assertEquals(listOf(separator, text), requireNotNull(saved.readPage(listOf(20L)))
            .posts.single().subposts.single().content)
    }

    @Test fun changingAccountsUsesOneSharedLibraryWithoutPersistingSaverIdentity() {
        val root = temporary.newFolder()
        val memory = InMemoryArchiveDb()
        val opened = mutableListOf<File>()
        val repo = NativeOfflineArchiveRepository(root) { file -> opened += file; memory }
        repo.applyPortableBatch("34567", "1001", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = portableHeader(), posts = listOf(portablePost(10, 1, 1)),
        ))
        assertEquals("1001", repo.listThreads("76543").single().threadId)
        assertEquals(1, opened.size)
        assertEquals(File(root, "library/archive.db").canonicalFile, opened.single())
        assertTrue(root.walkTopDown().none { it.name.contains("34567") || it.name.contains("76543") })
        val archive = NativeOfflineThreadExporter.projectPortable("34567", requireNotNull(repo.readPortableThread("76543", "1001", portableStamp)))
        val output = ByteArrayOutputStream()
        NativeOfflineThreadExportArchive.write(archive, output, "76543")
        val manifest = ZipInputStream(ByteArrayInputStream(output.toByteArray())).use { zip ->
            assertEquals("manifest.json", zip.nextEntry.name)
            zip.readBytes().toString(Charsets.UTF_8)
        }
        assertFalse(manifest.contains("\"accountId\""))
        assertEquals(com.forbidad4tieba.hook.ui.TiebaAccountIdentity.accountIdSha256("76543"),
            org.json.JSONObject(manifest).getString("accountIdSha256"))
        assertFalse(manifest.contains("34567"))
    }

    @Test fun retiringVisitCommitsAcceptedGalleryAndRenderedAvatarBeforeFinalization() = checkQueuedMediaRetirement(false)

    @Test fun deletingRetiringVisitCompletesMediaCallbacksWithoutOpeningTheirSources() = checkQueuedMediaRetirement(true)

    private fun checkQueuedMediaRetirement(delete: Boolean) {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val worker = Executors.newSingleThreadScheduledExecutor()
        var current = true
        val session = storageSession(repo, worker, isCurrent = { current })
        val release = java.util.concurrent.CountDownLatch(1)
        val key = "d".repeat(64)
        val avatarKey = "e".repeat(64)
        val image = NativeOfflineTrialTargets.Image(key, "https://example.test/a.jpg", null, emptyList(), false, 7, 10)
        val post = NativeOfflineTrialTargets.EncodedPost(10, 1, 1, null, 0,
            NativeOfflineTrialExportPost(10, 1, 1, null, null, listOf(NativeOfflineTrialExportBlock.Image(key, "image"))), listOf(image), emptyList())
        val gallery = CompletableFuture<Boolean>()
        val avatar = CompletableFuture<Boolean>()
        var opened = 0
        var started = 0
        try {
            worker.execute { release.await(5, TimeUnit.SECONDS) }
            session.startAsync { started++ }
            session.enqueueCapture(NativeOfflineTrialTargets.Capture(1,
                NativeOfflineTrialTargets.ExtractedCapture(1, "T", "F", 0, true, listOf(post), emptyList(), null)))
            assertTrue(session.enqueueGallery(NativeOfflineGalleryTransfer.Photo(1001, 10, setOf(key), 7),
                { opened++; sampleJpeg.inputStream() }, gallery::complete))
            assertTrue(session.enqueueRenderedAvatar(avatarKey, { opened++; samplePng }, avatar::complete))
            val finished = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(finished::complete)
            current = false
            if (delete) session.cancel()
            assertFalse(session.enqueueRenderedAvatar("f".repeat(64), { error("late encoding") }, { error("late callback") }))
            release.countDown()
            assertEquals(!delete, finished.get(10, TimeUnit.SECONDS).getOrThrow().saved)
            assertEquals(!delete, gallery.get(5, TimeUnit.SECONDS))
            assertEquals(!delete, avatar.get(5, TimeUnit.SECONDS))
            assertEquals(0, started)
            assertEquals(if (delete) 0 else 2, opened)
            val state = repo.readThreadState("34", "1001", portableStamp)
            assertEquals(if (delete) emptySet() else setOf(avatarKey), state.avatars.map { it.key }.toSet())
            assertEquals(if (delete) emptySet() else setOf(key), state.mediaStates.keys)
        } finally { release.countDown(); session.cancel(); worker.shutdownNow() }
    }

    @Test
    fun retiringVisitCommitsAcceptedHistoryAfterGenerationChangesAndRejectsLateInput() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val worker = Executors.newSingleThreadScheduledExecutor()
        var current = true
        val session = storageSession(repo, worker, isCurrent = { current })
        val release = java.util.concurrent.CountDownLatch(1)
        fun capture(ids: LongRange) = NativeOfflineTrialTargets.Capture(1, NativeOfflineTrialTargets.ExtractedCapture(
            1, "Thread", "Forum", 0, true, ids.map { id -> NativeOfflineTrialTargets.EncodedPost(id, id.toInt(), 1, null, 0,
                NativeOfflineTrialExportPost(id, id.toInt(), 1, null, null, listOf(NativeOfflineTrialExportBlock.Text("body-$id"))), emptyList(), emptyList()) }, emptyList(), null))
        try {
            worker.execute { release.await(5, TimeUnit.SECONDS) }
            session.enqueueCapture(capture(1L..300L))
            val result = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(result::complete)
            current = false
            session.enqueueCapture(capture(301L..302L))
            release.countDown()
            assertTrue(result.get(10, TimeUnit.SECONDS).getOrThrow().saved)
            assertEquals((1L..300L).toSet(), repo.readPortableThread("34", "1001", portableStamp)!!.content.posts.map { it.postId }.toSet())
        } finally { release.countDown(); session.cancel(); worker.shutdownNow() }
    }

    @Test
    fun saveFeedbackCountsOnlyNewlyPersistedRepliesAndImagesAcrossVisits() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val worker = Executors.newSingleThreadScheduledExecutor()
        fun capture(last: Int) = NativeOfflineTrialTargets.Capture(1, NativeOfflineTrialTargets.ExtractedCapture(
            1, "Thread", "Forum", 0, true, (1..last).map { id ->
                val imageKey = when (id) {
                    1 -> "a".repeat(64)
                    2 -> "b".repeat(64)
                    34 -> "c".repeat(64)
                    35 -> "d".repeat(64)
                    else -> null
                }
                val images = imageKey?.let { key ->
                    listOf(NativeOfflineTrialTargets.Image(key, "https://imgsa.baidu.com/$id.jpg", null, emptyList(), false))
                }.orEmpty()
                val content = listOf(NativeOfflineTrialExportBlock.Text("body-$id")) +
                    images.map { NativeOfflineTrialExportBlock.Image(it.key, "image") }
                NativeOfflineTrialTargets.EncodedPost(id.toLong(), id, id, 1L, 0,
                    NativeOfflineTrialExportPost(id.toLong(), id, id, 1L, null, content), images, emptyList())
            }, emptyList(), null))
        fun visit(last: Int): Pair<Boolean, NativeOfflineArchiveSession.Summary> {
            val session = storageSession(repo, worker, openCachedPreview = { url, _ ->
                if (url.endsWith("/35.jpg")) null else sampleJpeg.inputStream()
            })
            try {
                val started = CompletableFuture<Boolean>()
                session.startAsync(started::complete)
                val alreadySaved = started.get(5, TimeUnit.SECONDS)
                session.enqueueCapture(capture(last))
                val finished = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
                session.finishAndFlush(finished::complete)
                return alreadySaved to finished.get(10, TimeUnit.SECONDS).getOrThrow()
            } finally { session.cancel() }
        }
        try {
            val (created, first) = visit(33)
            assertFalse(created)
            assertTrue(first.saved)
            assertEquals(32, first.addedReplyCount)
            assertEquals(2, first.addedImageCount)
            val (updated, second) = visit(36)
            assertTrue(updated)
            assertTrue(second.saved)
            assertEquals(35, second.replyCount)
            assertEquals(3, second.imageCount)
            assertEquals(3, second.addedReplyCount)
            assertEquals(1, second.addedImageCount)
            val (revisited, unchanged) = visit(36)
            assertTrue(revisited)
            assertTrue(unchanged.saved)
            assertEquals(0, unchanged.addedReplyCount)
            assertEquals(0, unchanged.addedImageCount)
            assertEquals((1L..36L).toSet(), requireNotNull(repo.readPortableThread("34", "1001", portableStamp))
                .content.posts.map { it.postId }.toSet())
        } finally { worker.shutdownNow() }
    }

    @Test
    fun identicalRevisitDoesNotWriteBodiesAuthorsHeadersOrMediaLinksAgain() {
        val memory = InMemoryArchiveDb()
        var writes = 0
        val db = object : NativeOfflineArchiveDb by memory {
            override fun applyBatch(key: NativeOfflineArchiveDb.ThreadKey, batch: NativeOfflineArchiveDb.BatchWrite) {
                writes++
                memory.applyBatch(key, batch)
            }
        }
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { db }
        val author = NativeOfflineTrialExportAuthor(7, "owner", emptyList())
        val media = NativeOfflineArchiveDb.MediaRecord("a".repeat(64), "saved.jpg", false, null, 10, 0)
        val avatar = NativeOfflineArchiveDb.AvatarRecord("b".repeat(64), "avatar.jpg", 5)
        val batch = NativeOfflineArchiveDb.BatchWrite(threadHeader = portableHeader(), posts = listOf(portablePost(10, 1, 1)),
            users = listOf(NativeOfflineArchiveDb.UserRecord(7, byteArrayOf(), 1, NativeOfflinePortableArchive.encodeAuthor(author))),
            media = listOf(media), avatars = listOf(avatar), threadMediaKeys = listOf(media.key), threadAvatarKeys = listOf(avatar.key),
            hotPages = listOf(HotPageWrite(false, 1, mapOf(10L to 1), replacesRanking = true)),
            lastSaveInfo = NativeOfflineArchiveSaveInfo("module-a", 51, "host-a", 123L, 10L))
        repo.applyPortableBatch("34", "1001", batch)
        repo.applyPortableBatch("34", "1001", batch.copy(updatedAt = 99, lastSaveInfo = batch.lastSaveInfo!!.copy(savedAt = 99)))
        assertEquals(1, writes)
    }

    @Test
    fun saveVersionsPreserveFirstSourceAndOnlyTouchIdenticalContentWhenEnvironmentChanges() {
        val memory = InMemoryArchiveDb()
        var writes = 0
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { object : NativeOfflineArchiveDb by memory {
            override fun applyBatch(key: NativeOfflineArchiveDb.ThreadKey, batch: NativeOfflineArchiveDb.BatchWrite) {
                writes++
                memory.applyBatch(key, batch)
            }
        } }
        val first = NativeOfflineArchiveSaveInfo("module-a", 51, "host-a", 123L, 10L)
        val batch = NativeOfflineArchiveDb.BatchWrite(threadHeader = portableHeader().copy(savedAt = 10L),
            posts = listOf(portablePost(10, 1, 1)), updatedAt = 10L, lastSaveInfo = first)
        repo.applyPortableBatch("34", "1001", batch)
        val newer = first.copy(moduleVersionName = "module-b", tiebaVersionName = "host-b", savedAt = 20L)
        repo.applyPortableBatch("34", "1001", batch.copy(updatedAt = 20L, lastSaveInfo = newer))
        repo.applyPortableBatch("34", "1001", batch.copy(updatedAt = 30L, lastSaveInfo = newer.copy(savedAt = 30L)))
        assertEquals(2, writes)
        val afterVersionChange = requireNotNull(repo.readPortableThread("34", "1001", portableStamp)).thread
        assertEquals(first, afterVersionChange.firstSaveInfo)
        assertEquals(newer, afterVersionChange.lastSaveInfo)
        assertEquals(10L, afterVersionChange.savedAt)
        assertEquals(20L, afterVersionChange.updatedAt)
        val increment = newer.copy(savedAt = 40L)
        repo.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(
            posts = listOf(portablePost(20, 2, 2)), updatedAt = 40L, lastSaveInfo = increment))
        val saved = requireNotNull(repo.readPortableThread("34", "1001", portableStamp))
        assertEquals(first, saved.thread.firstSaveInfo)
        assertEquals(increment, saved.thread.lastSaveInfo)
        assertEquals(10L, saved.thread.savedAt)
        assertEquals(40L, saved.thread.updatedAt)
        assertEquals(setOf(10L, 20L), saved.content.posts.map { it.postId }.toSet())
    }

    @Test
    fun revisitingOldArchiveRecordsCurrentVersionWithoutInventingItsFirstVersion() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val batch = NativeOfflineArchiveDb.BatchWrite(threadHeader = portableHeader(), posts = listOf(portablePost(10, 1, 1)))
        repo.applyPortableBatch("34", "1001", batch)
        val current = NativeOfflineArchiveSaveInfo("module-b", 51, "host-b", 123L, 20L)
        repo.applyPortableBatch("34", "1001", batch.copy(updatedAt = 20L, lastSaveInfo = current))
        val thread = requireNotNull(repo.readPortableThread("34", "1001", portableStamp)).thread
        assertNull(thread.firstSaveInfo)
        assertEquals(current, thread.lastSaveInfo)
        assertEquals(1L, thread.savedAt)
    }

    @Test
    fun exportedVersionsOmitSaveHistoryAndImportCannotReplaceKnownLatestSource() {
        val source = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val first = NativeOfflineArchiveSaveInfo("origin-module", 51, "origin-host", 123L, 10L)
        val last = first.copy(moduleVersionName = "updated-module", savedAt = 20L)
        source.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = portableHeader().copy(savedAt = 10L), posts = listOf(portablePost(10, 1, 1)),
            firstSaveInfo = first, lastSaveInfo = last, updatedAt = 20L), importing = true)
        val output = ByteArrayOutputStream()
        NativeOfflineThreadExporter.write(source, "34", "1001", portableStamp) { output }
        val manifestRoot = ZipInputStream(output.toByteArray().inputStream()).use { zip ->
            requireNotNull(generateSequence { zip.nextEntry }.firstOrNull { it.name == "manifest.json" })
            JSONObject(zip.readBytes().toString(Charsets.UTF_8))
        }
        val accountDigest = com.forbidad4tieba.hook.ui.TiebaAccountIdentity.accountIdSha256("34")
        assertEquals(accountDigest, manifestRoot.getString("accountIdSha256"))
        val model = ZipInputStream(output.toByteArray().inputStream()).use { zip ->
            requireNotNull(generateSequence { zip.nextEntry }.firstOrNull { it.name == "archive.json" })
            JSONObject(zip.readBytes().toString(Charsets.UTF_8))
        }
        assertEquals(accountDigest, model.getString("accountIdSha256"))
        val manifest = manifestRoot.getJSONObject("thread")
        assertEquals("origin-module", manifest.getJSONObject("firstSaveInfo").getString("moduleVersionName"))
        assertEquals("updated-module", manifest.getJSONObject("lastSaveInfo").getString("moduleVersionName"))
        assertFalse(manifest.has("savedAt"))
        assertFalse(manifest.has("updatedAt"))
        assertFalse(model.has("savedAt"))
        assertFalse(model.has("updatedAt"))
        assertFalse(manifest.getJSONObject("firstSaveInfo").has("savedAt"))
        val target = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        fun import() = NativeOfflineArchiveTransfer.import(target, "78", output.toByteArray().inputStream(), temporary.root) { true }
        val importStartedAt = System.currentTimeMillis()
        import()
        val original = requireNotNull(target.readPortableThread("78", "1001", portableStamp)).thread
        assertTrue(original.savedAt in importStartedAt..System.currentTimeMillis())
        assertEquals(original.savedAt, original.updatedAt)
        assertEquals(first.copy(savedAt = 0L), original.firstSaveInfo)
        assertEquals(last.copy(savedAt = 0L), original.lastSaveInfo)
        import()
        assertEquals(original, requireNotNull(target.readPortableThread("78", "1001", portableStamp)).thread)
        val recent = last.copy(moduleVersionName = "local-module", savedAt = 30L)
        target.applyPortableBatch("78", "1001", NativeOfflineArchiveDb.BatchWrite(lastSaveInfo = recent, updatedAt = 30L))
        import()
        val restored = requireNotNull(target.readPortableThread("78", "1001", portableStamp)).thread
        assertEquals(first.copy(savedAt = 0L), restored.firstSaveInfo)
        assertEquals(recent, restored.lastSaveInfo)
        val reexported = ByteArrayOutputStream()
        NativeOfflineThreadExporter.write(target, "78", "1001", portableStamp) { reexported }
        val reexportedManifest = ZipInputStream(reexported.toByteArray().inputStream()).use { zip ->
            requireNotNull(generateSequence { zip.nextEntry }.firstOrNull { it.name == "manifest.json" })
            JSONObject(zip.readBytes().toString(Charsets.UTF_8))
        }
        assertEquals(com.forbidad4tieba.hook.ui.TiebaAccountIdentity.accountIdSha256("78"),
            reexportedManifest.getString("accountIdSha256"))
    }

    @Test fun combinedBackupValidatesAllPostsBeforeMergeAndRepeatedRestoreKeepsExistingReplies() {
        val source = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val target = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        source.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = portableHeader(), posts = listOf(portablePost(10, 1, 1), portablePost(20, 2, 2))))
        target.applyPortableBatch("78", "1001", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = portableHeader(), posts = listOf(portablePost(10, 1, 1), portablePost(30, 3, 3))))
        val output = ByteArrayOutputStream()
        NativeOfflineArchiveBackup.write(output, null, listOf("1001"), "34") {
            requireNotNull(source.readPortableThread("34", it, portableStamp))
        }
        repeat(2) {
            NativeOfflineArchiveBackup.read(output.toByteArray().inputStream(), temporary.root).use { archive ->
                archive.validatePosts()
                archive.restorePosts(target, "78") { true }
            }
        }
        assertEquals(setOf(10L, 20L, 30L), requireNotNull(target.readPortableThread("78", "1001", portableStamp)).content.posts.map { it.postId }.toSet())
        assertEquals(2, NativeOfflineArchiveRepository.selectLibrary(target.listThreads("78")).single().replyCount)
    }

    @Test
    fun cachedLegacyImageUsesObservedPageTypesAfterItsOwnViewLeavesThePage() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val url = "https://tiebapic.baidu.com/forum/earlier-reply.jpg"
        val image = NativeOfflineTrialTargets.Image("b".repeat(64), url, null, emptyList(), false)
        val post = NativeOfflineTrialTargets.EncodedPost(1001, 1, 1, null, 0,
            NativeOfflineTrialExportPost(1001, 1, 1, null, null, listOf(NativeOfflineTrialExportBlock.Image(image.key, "reply"))),
            listOf(image), emptyList())
        val worker = Executors.newSingleThreadScheduledExecutor()
        val session = storageSession(repo, worker, openCachedLegacyImage = { source, type, _ ->
            if (source == url && type == 28) sampleJpeg.inputStream() else null
        })
        try {
            session.enqueueCapture(NativeOfflineTrialTargets.Capture(1, NativeOfflineTrialTargets.ExtractedCapture(
                1, "Thread", "Forum", 0, true, listOf(post), emptyList(), null)))
            // Favorite-time view traversal knows a page type, but the earlier image view is gone.
            session.enqueueLegacyImage("https://tiebapic.baidu.com/forum/current-reply.jpg", 28)
            val completed = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(completed::complete)
            assertEquals(1, completed.get(10, TimeUnit.SECONDS).getOrThrow().imageCount)
            assertEquals(image.key, requireNotNull(repo.readPortableThread("34", "1001", portableStamp)).media.single().key)
        } finally { worker.shutdownNow() }
    }

    @Test
    fun displayedLegacyReplyImageUsesItsExactCacheTypeWithoutOpeningTheGallery() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val url = "https://tiebapic.baidu.com/forum/reply.jpg"
        val image = NativeOfflineTrialTargets.Image("a".repeat(64), url, null, emptyList(), false)
        val post = NativeOfflineTrialTargets.EncodedPost(1001, 1, 1, null, 0,
            NativeOfflineTrialExportPost(1001, 1, 1, null, null, listOf(NativeOfflineTrialExportBlock.Image(image.key, "reply"))),
            listOf(image), emptyList())
        val worker = Executors.newSingleThreadScheduledExecutor()
        val probes = ArrayList<Pair<String, Int>>()
        var closed = false
        val session = storageSession(repo, worker, openCachedLegacyImage = { source, type, _ ->
            probes += source to type
            object : ByteArrayInputStream(sampleJpeg) { override fun close() { closed = true; super.close() } }
        })
        try {
            session.enqueueCapture(NativeOfflineTrialTargets.Capture(1, NativeOfflineTrialTargets.ExtractedCapture(
                1, "Thread", "Forum", 0, true, listOf(post), emptyList(), null)))
            session.enqueueLegacyImage(url, 28)
            session.enqueueLegacyImage(url, 28)
            val completed = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(completed::complete)
            assertEquals(1, completed.get(10, TimeUnit.SECONDS).getOrThrow().imageCount)
            assertEquals(listOf(url to 28), probes)
            assertTrue(closed)
            val saved = repo.readThreadState("34", "1001", portableStamp).mediaStates.values.single()
            assertEquals(image.key, saved.key)
            assertFalse(saved.original)
        } finally { session.cancel(); worker.shutdownNow() }
    }

    @Test
    fun finishingCaptureDrainsEveryImageAcrossAdmissionDeadlines() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val images = (1..30).map { index -> NativeOfflineTrialTargets.Image(index.toString().padStart(64, 'a'),
            "https://tiebapic.baidu.com/forum/late-$index.jpg", null, emptyList(), false) }
        val post = NativeOfflineTrialTargets.EncodedPost(1001, 1, 1, null, 0,
            NativeOfflineTrialExportPost(1001, 1, 1, null, null, images.map { NativeOfflineTrialExportBlock.Image(it.key, "image") }), images, emptyList())
        val worker = Executors.newSingleThreadScheduledExecutor()
        var clock = System.nanoTime()
        val session = storageSession(repo, worker, nanoTime = { clock }, openCachedPreview = { _, _ ->
            clock += TimeUnit.SECONDS.toNanos(3)
            sampleJpeg.inputStream()
        })
        try {
            session.enqueueCapture(NativeOfflineTrialTargets.Capture(1, NativeOfflineTrialTargets.ExtractedCapture(
                1, "Thread", "Forum", 0, true, listOf(post), emptyList(), null)))
            val result = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(result::complete)
            assertEquals(30, result.get(10, TimeUnit.SECONDS).getOrThrow().imageCount)
        } finally { session.cancel(); worker.shutdownNow() }
    }

    @Test
    fun sparseRevisitRetainsFullTextImageDetailsAndAllAuthorBadges() {
        val oldImage = NativeOfflineTrialExportBlock.Image("a".repeat(64), "saved description", 900, 1200, meme = true)
        val old = NativeOfflineTrialExportPost(10, 2, 3, 7, NativeOfflineTrialExportAuthor(7, "owner", emptyList(),
            NativeOfflineTrialAuthorDetails(badges = listOf(NativeOfflineTrialAuthorBadge("one", "first", null)))),
            listOf(NativeOfflineTrialExportBlock.Text("complete reply with its tail"), oldImage), subpostCount = 15)
        val thin = old.copy(content = listOf(NativeOfflineTrialExportBlock.Text("complete reply..."), oldImage.copy(alt = "", width = null, height = null, meme = false)),
            author = old.author!!.copy(details = old.author!!.details.copy(badges = listOf(NativeOfflineTrialAuthorBadge("two", "second", null)))), subpostCount = 2)
        val merged = NativeOfflinePortableArchive.mergePost(thin, old)
        assertTrue(merged.content.contains(NativeOfflineTrialExportBlock.Text("complete reply with its tail")))
        assertTrue(merged.content.contains(oldImage))
        assertEquals(15, merged.subpostCount)
        assertEquals(setOf("one", "two"), merged.author!!.details.badges.map { it.type }.toSet())
        assertEquals(merged, NativeOfflinePortableArchive.mergePost(thin, merged))
        assertEquals(merged, NativeOfflinePortableArchive.readPost(NativeOfflinePortableArchive.encodePost(merged)))
        val unmarked = old.copy(content = listOf(oldImage.copy(meme = false)))
        val remarked = NativeOfflinePortableArchive.mergePost(old.copy(content = listOf(oldImage)), unmarked)
        assertEquals(oldImage, remarked.content.single())
        val noSize = old.copy(content = listOf(oldImage.copy(width = null, height = null)))
        assertEquals(noSize, NativeOfflinePortableArchive.readPost(NativeOfflinePortableArchive.encodePost(noSize)))
    }

    @Test
    fun largeHistoryYieldsBetweenCommitsAndFinishKeepsLaterObservations() {
        val memory = InMemoryArchiveDb()
        val sizes = mutableListOf<Int>()
        val db = object : NativeOfflineArchiveDb by memory {
            override fun applyBatch(key: NativeOfflineArchiveDb.ThreadKey, batch: NativeOfflineArchiveDb.BatchWrite) {
                sizes += batch.posts.size
                memory.applyBatch(key, batch)
            }
        }
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { db }
        fun post(id: Long, body: String = "history-$id") = NativeOfflineTrialTargets.EncodedPost(
            id, id.toInt(), 1, null, 0,
            NativeOfflineTrialExportPost(id, id.toInt(), 1, null, null, listOf(NativeOfflineTrialExportBlock.Text(body))),
            emptyList(), emptyList(),
        )
        fun capture(posts: List<NativeOfflineTrialTargets.EncodedPost>) = NativeOfflineTrialTargets.Capture(1,
            NativeOfflineTrialTargets.ExtractedCapture(1, "Thread", "Forum", 0, posts.any { it.floor == 1 },
                posts, emptyList(), null))
        val worker = Executors.newSingleThreadScheduledExecutor()
        val session = storageSession(repo, worker)
        val release = java.util.concurrent.CountDownLatch(1)
        try {
            worker.execute { release.await(5, TimeUnit.SECONDS) }
            memory.beforeApply = { memory.beforeApply = null; error("Transient chunk write failure") }
            session.enqueueCapture(capture((1L..500L).map { post(it) }))
            val between = worker.submit<Int> { sizes.sum() }
            session.enqueueCapture(capture(listOf(post(499, "newer"), post(501))))
            val finished = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(finished::complete)
            release.countDown()
            assertTrue("History must yield the worker before all replies commit", between.get(5, TimeUnit.SECONDS) < 500)
            assertTrue(finished.get(10, TimeUnit.SECONDS).getOrThrow().saved)
            val saved = requireNotNull(repo.readPortableThread("34", "1001", portableStamp))
            assertEquals((1L..501L).toSet(), saved.content.posts.map { it.postId }.toSet())
            assertEquals(listOf("newer", "history-499"), saved.content.posts.single { it.postId == 499L }.content.filterIsInstance<NativeOfflineTrialExportBlock.Text>().map { it.value })
            assertTrue("One transaction must not contain the entire history", sizes.max() <= 32)
        } finally {
            release.countDown()
            session.cancel()
            worker.shutdownNow()
        }
    }

    @Test
    fun cancellationDiscardsQueuedHistoryButCompletesTheOutstandingFinish() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val worker = Executors.newSingleThreadScheduledExecutor()
        val session = storageSession(repo, worker)
        val release = java.util.concurrent.CountDownLatch(1)
        try {
            worker.execute { release.await(5, TimeUnit.SECONDS) }
            session.startAsync()
            val finished = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(finished::complete)
            session.cancel()
            release.countDown()
            assertFalse(finished.get(5, TimeUnit.SECONDS).getOrThrow().saved)
            assertTrue(repo.listThreads("34").isEmpty())
        } finally {
            release.countDown()
            session.cancel()
            worker.shutdownNow()
        }
    }

    private val sampleJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10)
    private val samplePng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00)
    private val portableStamp = NativeOfflinePortableArchive.STORAGE_KEY

    @Test
    fun canonicalRevisitKeepsUnvisitedPostsAndRepliesAndReaderDoesNotDecodeHostPayloads() {
        val db = InMemoryArchiveDb().apply { allowNativeThreadRead = false }
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { db }
        fun reply(id: Long, body: List<NativeOfflineTrialExportBlock>) = NativeOfflineArchiveDb.SubpostRecord(
            20L, id, id.toInt(), 5L, byteArrayOf(), NativeOfflinePortableArchive.encodePost(
                NativeOfflineTrialExportPost(id, 0, id.toInt(), 5L, NativeOfflineTrialExportAuthor(5L, "楼中昵称", emptyList()), body),
            ),
        )
        repo.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = portableHeader(),
            posts = listOf(portablePost(10L, 1, 1), portablePost(20L, 2, 2), portablePost(30L, 3, 3)),
            subposts = listOf(reply(21L, listOf(NativeOfflineTrialExportBlock.Text("retain-me")))),
            hotPages = listOf(HotPageWrite(false, 1, mapOf(20L to 1, 30L to 2))),
        ))
        repo.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(
            posts = listOf(portablePost(20L, 0, 0, "updated")),
            subposts = listOf(reply(21L, listOf(NativeOfflineTrialExportBlock.Missing)),
                reply(22L, listOf(NativeOfflineTrialExportBlock.Text("new-child")))),
            hotPages = listOf(HotPageWrite(false, 1, mapOf(30L to 1), replacesRanking = true)),
        ))
        val saved = requireNotNull(repo.readPortableReaderArchive("34", "1001", portableStamp))
        assertEquals(2, saved.postHints.single { it.postId == 20L }.floor)
        assertTrue(requireNotNull(saved.readPage(listOf(20L))).subposts.isEmpty())
        val reader = NativeOfflineThreadExporter.portableReader("34", saved)
        val all = requireNotNull(reader.render("/page/asc/all/1.html"))
        val hot = requireNotNull(reader.render("/page/hot/all/1.html"))
        val nested = requireNotNull(reader.render("/replies/20/1.html"))
        assertTrue("updated" in all && "body-30" in all && "retain-me" !in all)
        assertTrue("body-30" in hot && "updated" in hot)
        assertTrue(hot.indexOf("body-30") < hot.indexOf("updated"))
        assertTrue("retain-me" in nested && "new-child" in nested && "楼中昵称" in nested)
        val search = saved.search("retain-me", 0, 24)
        assertEquals(listOf(21L), search.hits.map { it.post.postId })
        assertEquals(20L, search.hits.single().parentId)
        assertTrue(requireNotNull(reader.render(requireNotNull(NativeOfflineThreadExportArchive.searchPath("retain-me")))).contains("#post-21"))
        assertTrue(db.readPosts(NativeOfflineArchiveDb.ThreadKey("1001", portableStamp)).single { it.postId == 20L }.proto.isEmpty())
    }

    @Test
    fun incrementalVisitsKeepInlineSubfloorPreviewsWithoutOpeningASubfloor() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        fun child(id: Long, text: String) = NativeOfflineTrialExportPost(
            id, 0, id.toInt(), null, null, listOf(NativeOfflineTrialExportBlock.Text(text)),
        )
        fun parent(vararg children: NativeOfflineTrialExportPost) = portablePost(20L, 2, 2).copy(
            portable = NativeOfflinePortableArchive.encodePost(
                NativeOfflineTrialExportPost(20L, 2, 2, null, null,
                    listOf(NativeOfflineTrialExportBlock.Text("parent body")), children.toList()),
            ),
        )
        val first = child(21L, "inline preview").let { reply ->
            reply.copy(content = listOf(NativeOfflineTrialExportBlock.Text("first ")) + reply.content)
        }
        val second = child(22L, "second inline preview")
        repo.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = portableHeader(), posts = listOf(portablePost(10L, 1, 1), parent(first)),
        ))
        val thinFirst = first.copy(content = listOf(NativeOfflineTrialExportBlock.Missing))
        repo.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(posts = listOf(parent(second, thinFirst))))
        repo.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(posts = listOf(parent())))

        val saved = requireNotNull(repo.readPortableThread("34", "1001", portableStamp))
        assertEquals(listOf(second, first), saved.content.posts.single { it.postId == 20L }.subposts)
        assertTrue(saved.content.subposts.isEmpty())
        val reader = NativeOfflineThreadExporter.portableReader("34",
            requireNotNull(repo.readPortableReaderArchive("34", "1001", portableStamp)))
        val page = requireNotNull(reader.render(reader.startPath))
        val secondAt = page.indexOf("second inline preview")
        assertTrue(secondAt >= 0 && page.indexOf("first inline preview") > secondAt)
    }

    @Test
    fun legacyEmoticonBlocksRenderInTheReaderAndZipWithoutChangingOtherContent() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val name = "image_emoticon22"
        val unsupported = "image_emoticon999"
        val face = NativeOfflineTrialExportBlock.Text(name)
        val missing = NativeOfflineTrialExportBlock.Missing
        val content = listOf(
            NativeOfflineTrialExportBlock.Text("before"), face, missing, face, missing,
            NativeOfflineTrialExportBlock.Text("after"), NativeOfflineTrialExportBlock.Text(unsupported), missing,
            face,
        )
        val post = portablePost(10L, 1, 1).copy(portable = NativeOfflinePortableArchive.encodePost(
            NativeOfflineTrialExportPost(10L, 1, 1, 1L, null, content),
        ))
        repo.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = portableHeader(), posts = listOf(post),
        ))
        val emoticons = NativeOfflineArchiveEmoticons { nameToLoad -> samplePng.takeIf { nameToLoad == name } }
        val saved = requireNotNull(repo.readPortableReaderArchive("34", "1001", portableStamp))
        val reader = NativeOfflineThreadExporter.portableReader("34", saved, emoticons)
        val output = ByteArrayOutputStream()
        NativeOfflineThreadExporter.write(repo, "34", "1001", portableStamp, emoticons) { output }
        val exportedHtml = ZipInputStream(output.toByteArray().inputStream()).use { zip ->
            requireNotNull(generateSequence { zip.nextEntry }.firstOrNull { it.name == "index.html" })
            zip.readBytes().toString(Charsets.UTF_8)
        }

        val inlineFace = "<span class=\"emoticon $name\" role=\"img\" aria-label=\"${Text.PORTABLE_EMOTICON}\"></span>"
        val png = java.util.Base64.getEncoder().encodeToString(samplePng)
        for ((index, html) in listOf(requireNotNull(reader.render(reader.startPath)), exportedHtml).withIndex()) {
            assertTrue("before$inlineFace${inlineFace}after</p>" in html)
            val label = if (index == 0) "" else Text.EXPORT_MISSING_CONTENT
            assertEquals(index, html.windowed(Text.EXPORT_MISSING_CONTENT.length).count { it == Text.EXPORT_MISSING_CONTENT })
            assertTrue("$unsupported</p><span class=\"missing-image\">$label</span>" in html)
            assertTrue("<p class=\"text\">$name</p>" in html)
            assertEquals(1, html.windowed(png.length).count { it == png })
        }
    }

    @Test
    fun canonicalZipDeduplicatesStagesAndRepeatedImportDoesNotReplaceLocalContent() {
        val source = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val key = "a".repeat(64)
        val image = temporary.newFile("one.jpg").apply { writeBytes(sampleJpeg) }
        val media = source.stageImportedImage("34", key, image, image, image)
        assertEquals(media.relPath, media.previewRelPath)
        assertEquals(media.relPath, media.galleryRelPath)
        val author = NativeOfflineTrialExportAuthor(1L, "发帖人", emptyList(), NativeOfflineTrialAuthorDetails(
            "浙江", 15, "如雷贯耳", "manager", "某吧吧主", listOf(NativeOfflineTrialAuthorBadge("personal_icon", "印记", null)),
        ))
        val preview = NativeOfflineTrialExportPost(21L, 0, 1, 12L, null,
            listOf(NativeOfflineTrialExportBlock.Text("@发帖人", NativeOfflineTrialLink.User(1L))), agreeCount = 3L)
        val post = portablePost(10L, 1, 1).copy(portable = NativeOfflinePortableArchive.encodePost(
            NativeOfflineTrialExportPost(10L, 1, 1, 1L, author, listOf(NativeOfflineTrialExportBlock.Image(key, "same image", 325, 325, meme = true)),
                subposts = listOf(preview), agreeCount = 22L),
        ))
        source.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = portableHeader("origin"), posts = listOf(post, portablePost(20L, 2, 2)),
            media = listOf(media), threadMediaKeys = listOf(key),
        ))
        val exported = ByteArrayOutputStream()
        NativeOfflineThreadExporter.write(source, "34", "1001", portableStamp) { exported }
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(exported.toByteArray().inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes()
            }
        }
        val blob = entries.keys.single { it.startsWith(NativeOfflineArchiveTransfer.BLOB_PREFIX) }
        val html = entries.getValue("index.html").toString(Charsets.UTF_8)
        assertTrue("data-meme=\"true\"" in html)
        assertTrue("href=\"$blob\">${Text.VIEW_ORIGINAL}</a>" in html)
        assertTrue(entries.containsKey("archive.json"))
        val target = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        target.applyPortableBatch("78", "1001", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = portableHeader("keep the local title"), posts = listOf(portablePost(10L, 1, 1, "keep the local body")),
        ))
        val staging = temporary.newFolder()
        fun import(bytes: ByteArray) = NativeOfflineArchiveTransfer.import(target, "78", bytes.inputStream(), staging) { true }
        val corruptZip = ByteArrayOutputStream()
        ZipOutputStream(corruptZip).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(if (name.startsWith(NativeOfflineArchiveTransfer.BLOB_PREFIX)) samplePng else bytes)
                zip.closeEntry()
            }
        }
        assertThrows(IllegalArgumentException::class.java) { import(corruptZip.toByteArray()) }
        assertTrue(staging.list().orEmpty().isEmpty())
        assertEquals(1, requireNotNull(target.readPortableThread("78", "1001", portableStamp)).content.posts.size)
        import(exported.toByteArray())
        val first = requireNotNull(target.readPortableThread("78", "1001", portableStamp))
        import(exported.toByteArray())
        val second = requireNotNull(target.readPortableThread("78", "1001", portableStamp))
        assertEquals(first.thread, second.thread)
        assertEquals(first.content, second.content)
        assertEquals("keep the local title", second.thread.title)
        assertTrue(NativeOfflineTrialExportBlock.Text("keep the local body") in second.content.posts.first().content)
        assertEquals(author.details, second.content.posts.first().author?.details)
        assertEquals(22L, second.content.posts.first().agreeCount)
        assertEquals(preview, second.content.posts.first().subposts.single())
        assertTrue(second.content.posts.first().content.filterIsInstance<NativeOfflineTrialExportBlock.Image>().single().meme)
        assertTrue(second.media.single().original)
        assertEquals(second.media.single().file, second.media.single().gallery)
        assertTrue(staging.list().orEmpty().isEmpty())
    }

    @Test
    fun cancelledImportRemovesNewFilesAndPreservesAnUncommittedSave() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val retainedKey = "a".repeat(64)
        val newKey = "b".repeat(64)
        val avatarKey = "c".repeat(64)
        val retained = requireNotNull(repo.storeImageFromStream("34", retainedKey, sampleJpeg.inputStream(), false, Long.MAX_VALUE))
        val retainedFile = File(repo.archiveDir(), retained.relPath)
        // Backup extraction uses numbered staging files without image extensions.
        val incoming = temporary.newFile("import-image").apply { writeBytes(sampleJpeg + byteArrayOf(9)) }
        val avatar = temporary.newFile("import-avatar").apply { writeBytes(samplePng) }
        val avatarDestination = File(repo.archiveDir(), "blobs/avatars/cc/$avatarKey.png")
        val plan = NativeOfflineArchiveTransfer.ImportPlan("1001", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = portableHeader(), posts = listOf(portablePost(10L, 1, 1)),
        ), listOf(
            NativeOfflineArchiveTransfer.ArchiveImage(retainedKey, incoming, null, null),
            NativeOfflineArchiveTransfer.ArchiveImage(newKey, incoming, null, null),
        ), listOf(avatarKey to avatar))

        assertThrows(IllegalStateException::class.java) {
            NativeOfflineArchiveTransfer.apply(repo, "34", plan) { !avatarDestination.exists() }
        }
        assertArrayEquals(sampleJpeg, retainedFile.readBytes())
        assertEquals(listOf(retainedFile), File(repo.archiveDir(), "blobs").walkTopDown().filter { it.isFile }.toList())
        assertNull(repo.readPortableThread("34", "1001", portableStamp))
        repo.applyPortableBatch("34", "1002", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = portableHeader(), posts = listOf(portablePost(10L, 1, 1)),
            media = listOf(retained), threadMediaKeys = listOf(retainedKey),
        ))
        assertArrayEquals(sampleJpeg, requireNotNull(repo.readPortableThread("34", "1002", portableStamp)).media.single().file.readBytes())
    }

    @Test
    fun partialImportImageFailureRemovesTheEarlierSuccessfulStage() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val image = temporary.newFile("valid.jpg").apply { writeBytes(sampleJpeg) }
        val invalid = temporary.newFile("invalid.png").apply { writeText("invalid image") }
        val plan = NativeOfflineArchiveTransfer.ImportPlan("1001", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = portableHeader(), posts = listOf(portablePost(10L, 1, 1)),
        ), listOf(NativeOfflineArchiveTransfer.ArchiveImage("a".repeat(64), image, invalid, null)), emptyList())

        assertThrows(IllegalStateException::class.java) { NativeOfflineArchiveTransfer.apply(repo, "34", plan) { true } }
        assertFalse(File(repo.archiveDir(), "blobs").walkTopDown().any { it.isFile })
        assertNull(repo.readPortableThread("34", "1001", portableStamp))
    }

    @Test
    fun failedImportCommitRemovesNewImagesAndAvatars() {
        val db = InMemoryArchiveDb().apply { beforeApply = { error("injected commit failure") } }
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { db }
        val image = temporary.newFile("commit.jpg").apply { writeBytes(sampleJpeg) }
        val avatar = temporary.newFile("commit.png").apply { writeBytes(samplePng) }
        val plan = NativeOfflineArchiveTransfer.ImportPlan("1001", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = portableHeader(), posts = listOf(portablePost(10L, 1, 1)),
        ), listOf(NativeOfflineArchiveTransfer.ArchiveImage("a".repeat(64), image, null, null)), listOf("b".repeat(64) to avatar))

        assertThrows(IllegalStateException::class.java) { NativeOfflineArchiveTransfer.apply(repo, "34", plan) { true } }
        assertFalse(File(repo.archiveDir(), "blobs").walkTopDown().any { it.isFile })
        assertNull(repo.readPortableThread("34", "1001", portableStamp))
    }

    @Test
    fun importFailureAfterACommitPreservesReferencedFiles() {
        val storage = InMemoryArchiveDb()
        val db = object : NativeOfflineArchiveDb by storage {
            override fun applyBatch(key: NativeOfflineArchiveDb.ThreadKey, batch: NativeOfflineArchiveDb.BatchWrite) {
                storage.applyBatch(key, batch)
                error("injected failure after commit")
            }
        }
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { db }
        val image = temporary.newFile("committed.jpg").apply { writeBytes(sampleJpeg) }
        val avatar = temporary.newFile("committed.png").apply { writeBytes(samplePng) }
        val plan = NativeOfflineArchiveTransfer.ImportPlan("1001", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = portableHeader(), posts = listOf(portablePost(10L, 1, 1)),
        ), listOf(NativeOfflineArchiveTransfer.ArchiveImage("a".repeat(64), image, null, null)), listOf("b".repeat(64) to avatar))

        assertThrows(IllegalStateException::class.java) { NativeOfflineArchiveTransfer.apply(repo, "34", plan) { true } }
        val saved = requireNotNull(repo.readPortableThread("34", "1001", portableStamp))
        assertArrayEquals(sampleJpeg, saved.media.single().file.readBytes())
        assertArrayEquals(samplePng, saved.avatars.single().file.readBytes())
    }

    @Test
    fun mentionUpdatesRetainLocalContentAndThePublishedLikeCount() {
        val saved = """{"v":1,"id":3,"floor":2,"time":3,"uid":1,"content":[["text","前缀"],["text","@昵称"],["missing"],["text","尾部"],["image","kept",""]]}"""
        val old = requireNotNull(NativeOfflinePortableArchive.readPost(saved))
        val fresh = old.copy(content = listOf(
            NativeOfflineTrialExportBlock.Text("前缀"),
            NativeOfflineTrialExportBlock.Text("@昵称", NativeOfflineTrialLink.User(17)),
            NativeOfflineTrialExportBlock.Text("尾部"),
        ), agreeCount = 0L)
        val merged = NativeOfflinePortableArchive.mergePost(fresh, old)
        assertEquals(fresh.content + NativeOfflineTrialExportBlock.Image("kept", ""), merged.content)
        assertEquals(0L, merged.agreeCount)
        assertEquals(merged, NativeOfflinePortableArchive.readPost(NativeOfflinePortableArchive.encodePost(merged)))
        val replacedBySparseCapture = NativeOfflinePortableArchive.mergePost(fresh.copy(content = old.content.filterNot {
            it == NativeOfflineTrialExportBlock.Missing
        }, agreeCount = null), merged)
        assertEquals(merged, replacedBySparseCapture)
    }

    private fun List<NativeOfflineTrialTargets.HotOrder>.asHotPages(): List<HotPageWrite> =
        groupBy { it.onlyAuthor to it.page }.map { (key, ranks) ->
            HotPageWrite(key.first, key.second, ranks.associate { it.postId to it.position })
        }

    @Test
    fun portableReaderReadsSelectedGenerationAndCannotFollowADeletedThreadIntoItsReplacement() {
        val database = InMemoryArchiveDb()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("reader-generation")) { database }

        fun store(stamp: String, payload: Byte) {
            fun post(id: Long, floor: Int, author: Long, text: String) = NativeOfflineArchiveDb.PostRecord(
                id, floor, floor, author, proto = byteArrayOf(payload),
                portable = NativeOfflinePortableArchive.encodePost(NativeOfflineTrialExportPost(
                    id, floor, floor, author, null, listOf(NativeOfflineTrialExportBlock.Text(text)),
                )),
            )
            val child = NativeOfflineTrialExportPost(101L, 0, 1, 113L,
                NativeOfflineTrialExportAuthor(113L, "author $payload", emptyList()),
                listOf(NativeOfflineTrialExportBlock.Text("child $payload")))
            repo.applyBatch("34", "1001", stamp, NativeOfflineArchiveDb.BatchWrite(
                threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("title", "forum", 1, stamp, byteArrayOf(1), savedAt = 1),
                posts = listOf(
                    post(10, 1, 110, "opener"),
                    post(11, 2, 111, "reply $payload"),
                    post(12, 3, 112, "unrequested"),
                ),
                subposts = listOf(NativeOfflineArchiveDb.SubpostRecord(11, 101, 1, 113, byteArrayOf(payload),
                    NativeOfflinePortableArchive.encodePost(child))),
            ))
        }

        val stamp = NativeOfflinePortableArchive.STORAGE_KEY
        store(stamp, 21)
        store("other-host", 22)
        val reader = requireNotNull(repo.readPortableReaderArchive("34", "1001", stamp))
        assertEquals(setOf(10L, 11L, 12L), reader.postHints.map { it.postId }.toSet())
        assertEquals(mapOf(11L to 1), reader.subfloorCounts)
        val page = requireNotNull(reader.readPage(listOf(10L, 11L)))
        assertEquals(setOf(10L, 11L), page.posts.map { it.postId }.toSet())
        assertEquals(listOf(NativeOfflineTrialExportBlock.Text("reply 21")), page.posts.single { it.postId == 11L }.content)
        val child = requireNotNull(reader.readSubfloor(11L, NativeOfflineArchiveDb.SubfloorOrder.EARLIEST, 0, 24)).subposts[11L]!!.single()
        assertEquals(listOf(NativeOfflineTrialExportBlock.Text("child 21")), child.content)
        assertEquals("author 21", child.author?.nickname)
        assertEquals(listOf(11L), reader.search("reply", 0, 24).hits.map { it.post.postId })

        assertTrue(repo.deleteThread("34", "1001"))
        store(stamp, 23)
        assertNull(reader.readPage(listOf(10L, 11L)))
        assertNull(reader.readSubfloor(11L, NativeOfflineArchiveDb.SubfloorOrder.EARLIEST, 0, 24))
        assertThrows(IllegalStateException::class.java) { reader.search("reply", 0, 24) }
        val replacement = requireNotNull(repo.readPortableReaderArchive("34", "1001", stamp))
        assertEquals(listOf(NativeOfflineTrialExportBlock.Text("reply 23")), requireNotNull(replacement.readPage(listOf(11L))).posts.single().content)
        assertEquals(listOf(NativeOfflineTrialExportBlock.Text("reply 23")), replacement.search("reply", 0, 24).hits.single().post.content)
    }

    @Test
    fun portableReaderAndZipDoNotReadTheNativeThreadHeader() {
        val database = InMemoryArchiveDb()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("portable-header-isolation")) { database }
        val post = NativeOfflineTrialExportPost(
            10L, 1, 2, null, null, listOf(NativeOfflineTrialExportBlock.Text("portable body")),
        )
        repo.applyBatch("34", "1001", "old", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("Old thread", "", 1, "old", byteArrayOf(1), savedAt = 1L),
            posts = listOf(NativeOfflineArchiveDb.PostRecord(10L, 1, 2, null, proto = byteArrayOf(1),
                portable = NativeOfflinePortableArchive.encodePost(post))),
        ))
        database.allowNativeThreadRead = false

        val saved = requireNotNull(repo.readPortableReaderArchive("34", "1001", "old"))
        val reader = NativeOfflineThreadExporter.portableReader("34", saved)
        assertTrue(requireNotNull(reader.render(reader.startPath)).contains("portable body"))
        val output = ByteArrayOutputStream()
        NativeOfflineThreadExporter.write(repo, "34", "1001", "old") { output }
        ZipInputStream(ByteArrayInputStream(output.toByteArray())).use { zip ->
            val entries = generateSequence { zip.nextEntry }.associate { it.name to zip.readBytes() }
            assertTrue(entries.getValue("index.html").toString(Charsets.UTF_8).contains("portable body"))
        }
    }

    @Test
    fun unreadableHistoricalRowDoesNotDiscardPortableBodiesOfTheSameBatch() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("mixed-native-projection")) { InMemoryArchiveDb() }
        val projected = (1..3).map { floor ->
            val record = NativeOfflineArchiveDb.PostRecord(floor.toLong(), floor, floor, 30L, proto = byteArrayOf(floor.toByte()))
            if (floor == 2) record else {
                val post = NativeOfflineTrialExportPost(
                    record.postId, record.floor, record.createdAt, record.authorId, null,
                    listOf(NativeOfflineTrialExportBlock.Text("body ${record.postId}")),
                )
                record.copy(portable = NativeOfflinePortableArchive.encodePost(post))
            }
        }
        repo.applyBatch("34", "1001", "old", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("旧归档", "", 1, "old", byteArrayOf(0), savedAt = 1L),
            posts = projected,
        ))

        val saved = requireNotNull(repo.readPortableThread("34", "1001", "old"))
        assertEquals(NativeOfflinePortableArchive.Coverage.PARTIAL, saved.content.coverage)
        assertEquals(listOf(1L, 2L, 3L), saved.content.posts.map { it.postId })
        assertEquals(
            listOf(NativeOfflineTrialExportBlock.Text("body 1"), NativeOfflineTrialExportBlock.Missing, NativeOfflineTrialExportBlock.Text("body 3")),
            saved.content.posts.map { it.content.single() },
        )
    }

    @Test
    fun partialHistoricalReaderPreservesChildrenUnderMissingParentsButRejectsIncompleteZip() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("partially-projected")) { InMemoryArchiveDb() }
        val root = NativeOfflineTrialExportPost(10L, 1, 2, 30L, null, listOf(NativeOfflineTrialExportBlock.Text("首楼正文")))
        val child = NativeOfflineTrialExportPost(21L, 0, 4, 31L, null, listOf(NativeOfflineTrialExportBlock.Text("已存楼中楼")))
        repo.applyBatch("34", "1001", "old", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("旧归档", "", 1, "old", byteArrayOf(0), savedAt = 1L),
            posts = listOf(
                NativeOfflineArchiveDb.PostRecord(10L, 1, 2, 30L, proto = byteArrayOf(0), portable = NativeOfflinePortableArchive.encodePost(root)),
                NativeOfflineArchiveDb.PostRecord(20L, 2, 3, 30L, proto = byteArrayOf(0)),
                NativeOfflineArchiveDb.PostRecord(30L, 3, 4, 30L, proto = byteArrayOf(0)),
            ),
            subfloorMetas = listOf(NativeOfflineArchiveDb.SubfloorMetaRecord(20L, byteArrayOf(0), 4L)),
            subposts = listOf(
                NativeOfflineArchiveDb.SubpostRecord(20L, 21L, 4, 31L, byteArrayOf(0), NativeOfflinePortableArchive.encodePost(child)),
                NativeOfflineArchiveDb.SubpostRecord(20L, 22L, 5, 30L, byteArrayOf(0)),
            ),
        ))

        val saved = requireNotNull(repo.readPortableThread("34", "1001", "old"))
        assertEquals(NativeOfflinePortableArchive.Coverage.PARTIAL, saved.content.coverage)
        val archive = NativeOfflineThreadExporter.projectPortable("34", saved)
        val parent = archive.posts.single { it.floor == 2 }
        assertEquals(2, parent.floor)
        assertEquals(30L, parent.authorId)
        assertEquals(listOf("21", "22"), parent.subposts.map { it.postId })
        assertTrue(parent.content.single() is NativeOfflineThreadExportArchive.ContentBlock.Missing)
        assertTrue(parent.subposts.last().content.single() is NativeOfflineThreadExportArchive.ContentBlock.Missing)
        val pageArchive = requireNotNull(repo.readPortableReaderArchive("34", "1001", "old"))
        val missingOnlyPage = requireNotNull(pageArchive.readPage(listOf(30L)))
        assertEquals(listOf(30L), missingOnlyPage.posts.map { it.postId })
        assertEquals(listOf(NativeOfflineTrialExportBlock.Missing), missingOnlyPage.posts.single().content)
        assertTrue(missingOnlyPage.subposts.isEmpty())
        val reader = NativeOfflineThreadExporter.portableReader("34", pageArchive)
        val html = requireNotNull(reader.render(reader.startPath))
        assertTrue(html.contains(Text.PORTABLE_PARTIAL_NOTICE) && html.contains("首楼正文") && html.contains("已存楼中楼"))

        val output = ByteArrayOutputStream()
        assertThrows(IllegalStateException::class.java) {
            NativeOfflineThreadExporter.write(repo, "34", "1001", "old") { output }
        }
        assertEquals(0, output.size())
        assertTrue(repo.deleteThread("34", "1001"))
        repo.applyBatch("34", "1001", "old", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("Replacement", "", 1, "old", byteArrayOf(0), savedAt = 2L),
            posts = listOf(NativeOfflineArchiveDb.PostRecord(10L, 1, 2, 30L, proto = byteArrayOf(0),
                portable = NativeOfflinePortableArchive.encodePost(root))),
        ))
        assertNull(reader.render(reader.startPath))
    }

    @Test
    fun unreadablePortableRowsDoNotBlockOtherRepliesOrAllowACompleteZip() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("invalid-projection")) { InMemoryArchiveDb() }
        fun encode(postId: Long, floor: Int, body: String) = NativeOfflinePortableArchive.encodePost(
            NativeOfflineTrialExportPost(postId, floor, 2, 30L, null, listOf(NativeOfflineTrialExportBlock.Text(body))),
        )
        repo.applyBatch("34", "1001", "old", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("历史归档", "", 1, "old", byteArrayOf(0), savedAt = 1L),
            posts = listOf(
                NativeOfflineArchiveDb.PostRecord(10L, 1, 2, 30L, proto = byteArrayOf(0), portable = encode(10L, 1, "首楼正文")),
                NativeOfflineArchiveDb.PostRecord(20L, 2, 3, 30L, proto = byteArrayOf(0), portable = "{"),
                NativeOfflineArchiveDb.PostRecord(30L, 3, 4, 30L, proto = byteArrayOf(0), portable = encode(31L, 3, "错误关联")),
            ),
            subfloorMetas = listOf(NativeOfflineArchiveDb.SubfloorMetaRecord(20L, byteArrayOf(0), 4L)),
            subposts = listOf(
                NativeOfflineArchiveDb.SubpostRecord(20L, 21L, 4, 30L, byteArrayOf(0), encode(21L, 0, "已存楼中楼")),
                NativeOfflineArchiveDb.SubpostRecord(20L, 22L, 5, 30L, byteArrayOf(0), encode(22L, 0, "新版正文").replace("\"v\":1", "\"v\":2")),
            ),
        ))

        val pageArchive = requireNotNull(repo.readPortableReaderArchive("34", "1001", "old"))
        assertEquals(NativeOfflinePortableArchive.Coverage.COMPLETE, pageArchive.coverage)
        val page = requireNotNull(pageArchive.readPage(listOf(20L)))
        assertEquals(NativeOfflinePortableArchive.Coverage.PARTIAL, page.coverage)
        val missing = listOf(NativeOfflineTrialExportBlock.Missing)
        assertEquals(missing, page.posts.single().content)
        assertEquals(missing, page.subposts.getValue(20L).single { it.postId == 22L }.content)
        val reader = NativeOfflineThreadExporter.portableReader("34", pageArchive)
        val html = requireNotNull(reader.render(reader.startPath))
        assertTrue(html.contains(Text.PORTABLE_PARTIAL_NOTICE) && html.contains("首楼正文") && html.contains("已存楼中楼"))
        assertFalse(html.contains("错误关联"))
        assertFalse(html.contains("新版正文"))

        val output = ByteArrayOutputStream()
        assertThrows(IllegalStateException::class.java) {
            NativeOfflineThreadExporter.write(repo, "34", "1001", "old") { output }
        }
        assertEquals(0, output.size())
    }

    @Test
    fun historicalReaderRejectsCoercedPostAndUserIdentitiesWithoutHidingHealthyContent() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("invalid-identity")) { InMemoryArchiveDb() }
        val healthy = """
            {"v":1,"id":10,"content":[["text","健康首楼"]],"replies":[
            {"id":"21","floor":0,"time":4,"content":[["text","错误子楼"]]},
            {"id":22,"floor":0,"time":5,"uid":32.5,"content":[["text","健康子楼"]]},
            {"id":23,"floor":0,"time":6,"uid":32,"author":{"id":32.5,"name":"错误内嵌昵称"},"content":[]},
            {"id":24,"floor":0,"time":7,"uid":33,"author":{"id":33,"name":"健康昵称"},"content":[]}]}
        """.trimIndent()
        val wrongPost = """{"v":1,"id":20.5,"content":[["text","错误楼层"]]}"""
        repo.applyBatch("34", "1001", "old", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("历史归档", "", 1, "old", byteArrayOf(0), savedAt = 1L),
            posts = listOf(
                NativeOfflineArchiveDb.PostRecord(10L, 1, 2, null, proto = byteArrayOf(0), portable = healthy),
                NativeOfflineArchiveDb.PostRecord(20L, 2, 3, null, proto = byteArrayOf(0), portable = wrongPost),
            ),
        ))

        val saved = requireNotNull(repo.readPortableReaderArchive("34", "1001", "old"))
        val page = requireNotNull(saved.readPage(listOf(10L, 20L)))
        val children = page.posts.single { it.postId == 10L }.subposts
        assertEquals(listOf(22L, 23L, 24L), children.map { it.postId })
        assertNull(children[0].authorId)
        assertNull(children[0].author)
        assertEquals(32L, children[1].authorId)
        assertNull(children[1].author)
        assertEquals("健康昵称", children[2].author?.nickname)
        assertNull(NativeOfflinePortableArchive.decodeAuthor("""{"v":1,"id":"33","name":"错误共享昵称"}""", 33L))
        assertEquals(listOf(NativeOfflineTrialExportBlock.Missing), page.posts.single { it.postId == 20L }.content)
        assertEquals(NativeOfflinePortableArchive.Coverage.PARTIAL, page.coverage)
        val reader = NativeOfflineThreadExporter.portableReader("34", saved)
        val html = requireNotNull(reader.render(reader.startPath))
        assertTrue(html.contains("健康首楼") && html.contains("健康子楼"))
        assertFalse(html.contains("错误"))
    }

    @Test
    fun incompleteInlineAuthorsKeepTheirNicknameOrAvatarInReaderAndZip() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("incomplete-inline-author")) { InMemoryArchiveDb() }
        val portrait = "https://himg.bdimg.com/sys/portrait/item/inline-author-avatar"
        val avatarKey = requireNotNull(NativeOfflineTrialImageFiles.avatarKey(portrait))
        val avatar = requireNotNull(repo.storeAvatarFromBytes("34", avatarKey, samplePng))
        val child = NativeOfflineTrialExportPost(
            21L, 0, 4, 31L, NativeOfflineTrialExportAuthor(31L, "", listOf(avatarKey)),
            listOf(NativeOfflineTrialExportBlock.Text("可读楼中楼")),
        )
        val root = NativeOfflineTrialExportPost(
            10L, 1, 2, 30L, NativeOfflineTrialExportAuthor(30L, "内嵌昵称", emptyList()),
            listOf(NativeOfflineTrialExportBlock.Text("可读首楼")), listOf(child),
        )
        val json = JSONObject(NativeOfflinePortableArchive.encodePost(root)).apply {
            getJSONObject("author").remove("avatars")
            getJSONArray("replies").getJSONObject(0).getJSONObject("author").remove("name")
        }
        repo.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = portableHeader(),
            posts = listOf(NativeOfflineArchiveDb.PostRecord(10L, 1, 2, 30L, proto = byteArrayOf(), portable = json.toString())),
            avatars = listOf(avatar), threadAvatarKeys = listOf(avatarKey),
        ))

        val reader = NativeOfflineThreadExporter.portableReader("34", requireNotNull(repo.readPortableReaderArchive("34", "1001", portableStamp)))
        val html = requireNotNull(reader.render(reader.startPath))
        val asset = "assets/avatars/$avatarKey.png"
        assertTrue(html.contains("可读首楼") && html.contains("可读楼中楼"))
        assertTrue(html.contains("内嵌昵称"))
        assertTrue(reader.images.containsKey("/$asset"))
        val subfloorHtml = requireNotNull(reader.render(NativeOfflineThreadExportArchive.subfloorPath(10L)))
        assertTrue(subfloorHtml.contains("src=\"/$asset\""))
        assertFalse(html.contains(Text.PORTABLE_PARTIAL_NOTICE))
        val output = ByteArrayOutputStream()
        NativeOfflineThreadExporter.write(repo, "34", "1001", portableStamp) { output }
        val entries = ZipInputStream(ByteArrayInputStream(output.toByteArray())).use { zip ->
            buildMap {
                while (true) {
                    val entry = zip.nextEntry ?: break
                    put(entry.name, zip.readBytes())
                }
            }
        }
        val exportedAvatar = JSONObject(entries.getValue(NativeOfflineArchiveTransfer.MODEL_PATH).toString(Charsets.UTF_8))
            .getJSONArray("avatars").getJSONArray(0).getString(1)
        val exportedHtml = entries.getValue("index.html").toString(Charsets.UTF_8)
        assertTrue(exportedHtml.contains("内嵌昵称") && exportedHtml.contains("src=\"$exportedAvatar\""))
        assertArrayEquals(samplePng, entries.getValue(exportedAvatar))
    }

    @Test
    fun malformedSharedAuthorFieldsPreserveTheInlineNicknameAndValidAvatar() {
        val portrait = "a".repeat(64)
        val storedAuthor = """{"v":1,"id":30,"avatars":["$portrait",false]}"""
        val post = NativeOfflineTrialExportPost(
            10L, 1, 2, 30L, NativeOfflineTrialExportAuthor(30L, "内嵌昵称", emptyList()),
            listOf(NativeOfflineTrialExportBlock.Text("可读首楼")),
        )
        val reader = NativeOfflinePortableArchive.ContentReader()
        reader.add(10L, 1, 2, 30L, NativeOfflinePortableArchive.encodePost(post))

        val content = requireNotNull(reader.result { ids ->
            ids.mapNotNull { id -> NativeOfflinePortableArchive.decodeAuthor(storedAuthor, id)?.let { id to it } }.toMap()
        })

        assertEquals(NativeOfflineTrialExportAuthor(30L, "内嵌昵称", listOf(portrait)), content.posts.single().author)
        assertEquals(NativeOfflinePortableArchive.Coverage.COMPLETE, content.coverage)
    }

    @Test
    fun historicalRowsUseSqlMetadataWhenPortableFloorOrTimeIsUnavailable() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("portable-row-metadata")) { InMemoryArchiveDb() }
        val inline = NativeOfflineTrialExportPost(21L, 0, 5, null, null, listOf(NativeOfflineTrialExportBlock.Text("行内回复")))
        val root = NativeOfflineTrialExportPost(
            10L, 1, 2, null, null, listOf(NativeOfflineTrialExportBlock.Text("保留首楼正文")), listOf(inline),
        )
        val child = root.copy(postId = 22L, floor = 0, createdAt = 7, content = listOf(NativeOfflineTrialExportBlock.Text("保留独立楼中楼")), subposts = emptyList())
        fun withoutRowMetadata(post: NativeOfflineTrialExportPost) = JSONObject(NativeOfflinePortableArchive.encodePost(post))
            .apply {
                remove("floor")
                put("time", JSONObject.NULL)
            }.toString()
        repo.applyBatch("34", "1001", "old", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("历史归档", "", 1, "old", byteArrayOf(0), savedAt = 1L),
            posts = listOf(NativeOfflineArchiveDb.PostRecord(10L, 1, 2, null, proto = byteArrayOf(0), portable = withoutRowMetadata(root))),
            subfloorMetas = listOf(NativeOfflineArchiveDb.SubfloorMetaRecord(10L, byteArrayOf(0), 7L)),
            subposts = listOf(NativeOfflineArchiveDb.SubpostRecord(10L, 22L, 7, null, byteArrayOf(0), withoutRowMetadata(child))),
        ))

        val archive = requireNotNull(repo.readPortableReaderArchive("34", "1001", "old"))
        val page = requireNotNull(archive.readPage(listOf(10L)))
        assertEquals(listOf(root), page.posts)
        assertEquals(mapOf(10L to listOf(child)), page.subposts)
        assertEquals(NativeOfflinePortableArchive.Coverage.COMPLETE, page.coverage)

        val output = ByteArrayOutputStream()
        NativeOfflineThreadExporter.write(repo, "34", "1001", "old") { output }
        ZipInputStream(output.toByteArray().inputStream()).use { zip ->
            val entries = generateSequence { zip.nextEntry }.associate { it.name to zip.readBytes() }
            val html = entries.getValue("index.html").toString(Charsets.UTF_8)
            assertTrue(listOf("保留首楼正文", "行内回复", "保留独立楼中楼").all(html::contains))
        }
    }

    @Test
    fun unreadableParentBodyKeepsReadableInlineReplyWithoutAllowingCompleteZip() {
        val child = NativeOfflineTrialExportPost(21L, 0, 4, null, null, listOf(NativeOfflineTrialExportBlock.Text("内嵌保存的楼中楼")))
        val root = NativeOfflineTrialExportPost(
            10L, 1, 2, null, null, listOf(NativeOfflineTrialExportBlock.Text("缺损首楼")), listOf(child),
        )
        val json = JSONObject(NativeOfflinePortableArchive.encodePost(root)).apply { remove("content") }
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("unreadable-parent-body")) { InMemoryArchiveDb() }
        repo.applyBatch("34", "1001", "old", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("历史归档", "", 1, "old", byteArrayOf(0), savedAt = 1L),
            posts = listOf(NativeOfflineArchiveDb.PostRecord(10L, 1, 2, null, proto = byteArrayOf(0), portable = json.toString())),
        ))

        val archive = requireNotNull(repo.readPortableReaderArchive("34", "1001", "old"))
        val page = requireNotNull(archive.readPage(listOf(10L)))
        val post = page.posts.single()
        assertEquals(NativeOfflinePortableArchive.Coverage.PARTIAL, page.coverage)
        assertEquals(listOf(NativeOfflineTrialExportBlock.Missing), post.content)
        assertEquals(listOf(child), post.subposts)
        val reader = NativeOfflineThreadExporter.portableReader("34", archive)
        val html = requireNotNull(reader.render(reader.startPath))
        assertTrue(html.contains(Text.PORTABLE_PARTIAL_NOTICE) && html.contains("内嵌保存的楼中楼"))
        assertThrows(IllegalStateException::class.java) {
            NativeOfflineThreadExporter.write(repo, "34", "1001", "old") {
                throw AssertionError("Incomplete archive opened the export destination")
            }
        }
    }

    @Test
    fun unreadableBodiesKeepIdentifiablePostsRepliesAndTheirAuthorsWithoutAllowingCompleteZip() {
        val root = """{
            "v":1,"id":10,"uid":31,"author":{"id":31,"name":"首楼作者"},
            "replies":[{"id":21,"floor":0,"time":4,"uid":32,"author":{"id":32,"name":"楼中楼作者"}}]
        }""".trimIndent()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("unreadable-body-metadata")) { InMemoryArchiveDb() }
        repo.applyBatch("34", "1001", "old", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("历史归档", "", 1, "old", byteArrayOf(0), savedAt = 1L),
            posts = listOf(NativeOfflineArchiveDb.PostRecord(10L, 1, 2, null, proto = byteArrayOf(0), portable = root)),
        ))

        val archive = requireNotNull(repo.readPortableReaderArchive("34", "1001", "old"))
        val page = requireNotNull(archive.readPage(listOf(10L)))
        val post = page.posts.single()
        assertEquals(31L, post.authorId)
        assertEquals("首楼作者", post.author?.nickname)
        assertEquals(listOf(NativeOfflineTrialExportBlock.Missing), post.content)
        val reply = post.subposts.single()
        assertEquals(21L, reply.postId)
        assertEquals("楼中楼作者", reply.author?.nickname)
        assertEquals(listOf(NativeOfflineTrialExportBlock.Missing), reply.content)
        assertEquals(NativeOfflinePortableArchive.Coverage.PARTIAL, page.coverage)
        val reader = NativeOfflineThreadExporter.portableReader("34", archive)
        val html = requireNotNull(reader.render(reader.startPath))
        assertTrue(listOf("首楼作者", "楼中楼作者", Text.PORTABLE_PARTIAL_NOTICE).all(html::contains))
        assertThrows(IllegalStateException::class.java) {
            NativeOfflineThreadExporter.write(repo, "34", "1001", "old") {
                throw AssertionError("Incomplete archive opened the export destination")
            }
        }
    }

    @Test
    fun unreadableInlineReplyDoesNotDiscardParentOrReadableSibling() {
        val root = NativeOfflineTrialExportPost(
            10L, 1, 2, null, null, listOf(NativeOfflineTrialExportBlock.Text("可读首楼")),
            listOf(
                NativeOfflineTrialExportPost(21L, 0, 4, null, null, listOf(NativeOfflineTrialExportBlock.Text("缺损楼中楼"))),
                NativeOfflineTrialExportPost(22L, 0, 5, null, null, listOf(NativeOfflineTrialExportBlock.Text("可读楼中楼"))),
            ),
        )
        val json = JSONObject(NativeOfflinePortableArchive.encodePost(root)).apply {
            getJSONArray("replies").getJSONObject(0).remove("content")
        }
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("unreadable-inline-reply")) { InMemoryArchiveDb() }
        repo.applyBatch("34", "1001", "old", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("历史归档", "", 1, "old", byteArrayOf(0), savedAt = 1L),
            posts = listOf(NativeOfflineArchiveDb.PostRecord(10L, 1, 2, null, proto = byteArrayOf(0), portable = json.toString())),
        ))

        val archive = requireNotNull(repo.readPortableReaderArchive("34", "1001", "old"))
        val page = requireNotNull(archive.readPage(listOf(10L)))
        val post = page.posts.single()
        assertEquals(NativeOfflinePortableArchive.Coverage.PARTIAL, page.coverage)
        assertEquals(root.content, post.content)
        assertEquals(listOf(21L, 22L), post.subposts.map { it.postId })
        assertEquals(listOf(NativeOfflineTrialExportBlock.Missing), post.subposts.first().content)
        assertEquals(root.subposts.last(), post.subposts.last())
        val output = ByteArrayOutputStream()
        assertThrows(IllegalStateException::class.java) {
            NativeOfflineThreadExporter.write(repo, "34", "1001", "old") { output }
        }
        assertEquals(0, output.size())
    }

    @Test
    fun unreadableContentBlocksKeepReadableTextInTheSamePostAndInlineReply() {
        val root = """{
            "v":1,"id":10,"floor":1,"time":2,
            "content":[["text","首楼前段"],["unknown"],["text","首楼后段"]],
            "replies":[{"id":21,"floor":0,"time":4,"content":[["image"],["text","楼中楼文字"]]}]
        }""".trimIndent()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("unreadable-content-blocks")) { InMemoryArchiveDb() }
        repo.applyBatch("34", "1001", "old", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("历史归档", "", 1, "old", byteArrayOf(0), savedAt = 1L),
            posts = listOf(NativeOfflineArchiveDb.PostRecord(10L, 1, 2, null, proto = byteArrayOf(0), portable = root)),
        ))

        val archive = requireNotNull(repo.readPortableReaderArchive("34", "1001", "old"))
        val page = requireNotNull(archive.readPage(listOf(10L)))
        val post = page.posts.single()
        val missing = NativeOfflineTrialExportBlock.Missing
        assertEquals(listOf(NativeOfflineTrialExportBlock.Text("首楼前段"), missing, NativeOfflineTrialExportBlock.Text("首楼后段")), post.content)
        assertEquals(listOf(missing, NativeOfflineTrialExportBlock.Text("楼中楼文字")), post.subposts.single().content)
        assertEquals(NativeOfflinePortableArchive.Coverage.PARTIAL, page.coverage)
        val reader = NativeOfflineThreadExporter.portableReader("34", archive)
        val html = requireNotNull(reader.render(reader.startPath))
        assertTrue(html.contains(Text.PORTABLE_PARTIAL_NOTICE) && !html.contains(Text.EXPORT_MISSING_CONTENT))
        assertTrue(listOf("首楼前段", "首楼后段", "楼中楼文字").all(html::contains))
        assertThrows(IllegalStateException::class.java) {
            NativeOfflineThreadExporter.write(repo, "34", "1001", "old") {
                throw AssertionError("Incomplete archive opened the export destination")
            }
        }
    }

    @Test
    fun overflowingDocumentVersionsAreNotCoercedToV1InTheReaderOrZip() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("portable-document-version")) { InMemoryArchiveDb() }
        val batch = NativeOfflineArchiveDb.BatchWrite(
            threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("历史归档", "", 1, "old", byteArrayOf(0), savedAt = 1L),
            posts = listOf(
                NativeOfflineArchiveDb.PostRecord(10L, 1, 2, null, proto = byteArrayOf(0), portable =
                    """{"v":1,"id":10,"floor":1,"time":2,"content":[["text","known-v1"]]}"""),
                NativeOfflineArchiveDb.PostRecord(20L, 2, 3, null, proto = byteArrayOf(0), portable =
                    """{"v":4294967297,"id":20,"floor":2,"time":3,"content":[["text","unknown-version"]]}"""),
            ),
        )
        repo.applyBatch("34", "1001", "old", batch)

        val archive = requireNotNull(repo.readPortableReaderArchive("34", "1001", "old"))
        val reader = NativeOfflineThreadExporter.portableReader("34", archive)
        val html = requireNotNull(reader.render(reader.startPath))
        assertTrue(html.contains("known-v1") && html.contains(Text.PORTABLE_PARTIAL_NOTICE))
        assertFalse(html.contains("unknown-version"))
        assertThrows(IllegalStateException::class.java) {
            NativeOfflineThreadExporter.write(repo, "34", "1001", "old") {
                throw AssertionError("Unknown version opened the export destination")
            }
        }
    }

    @Test
    fun invalidInlineReplyContainerMarksGapButKeepsParentAndSavedChildren() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("invalid-reply-container")) { InMemoryArchiveDb() }
        val root = NativeOfflineTrialExportPost(10L, 1, 2, null, null, listOf(NativeOfflineTrialExportBlock.Text("可读首楼")))
        val child = root.copy(postId = 21L, floor = 0, content = listOf(NativeOfflineTrialExportBlock.Text("独立保存的楼中楼")))
        val json = JSONObject(NativeOfflinePortableArchive.encodePost(root)).put("replies", JSONObject())
        repo.applyBatch("34", "1001", "old", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("历史归档", "", 1, "old", byteArrayOf(0), savedAt = 1L),
            posts = listOf(NativeOfflineArchiveDb.PostRecord(10L, 1, 2, null, proto = byteArrayOf(0), portable = json.toString())),
            subfloorMetas = listOf(NativeOfflineArchiveDb.SubfloorMetaRecord(10L, byteArrayOf(0), 3L)),
            subposts = listOf(NativeOfflineArchiveDb.SubpostRecord(10L, 21L, 2, null, byteArrayOf(0),
                NativeOfflinePortableArchive.encodePost(child))),
        ))

        val archive = requireNotNull(repo.readPortableReaderArchive("34", "1001", "old"))
        val reader = NativeOfflineThreadExporter.portableReader("34", archive)
        val html = requireNotNull(reader.render(reader.startPath))
        assertTrue(html.contains("可读首楼") && html.contains("独立保存的楼中楼"))
        assertTrue(html.contains(Text.PORTABLE_PARTIAL_NOTICE))
        assertThrows(IllegalStateException::class.java) {
            NativeOfflineThreadExporter.write(repo, "34", "1001", "old") {
                throw AssertionError("Incomplete archive opened the export destination")
            }
        }
    }

    @Test
    fun historicalReaderKeepsSavedChildrenWhenTheirParentRowIsAbsent() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("absent-parent-row")) { InMemoryArchiveDb() }
        val root = NativeOfflineTrialExportPost(10L, 1, 2, null, null, listOf(NativeOfflineTrialExportBlock.Text("可读首楼")))
        val child = root.copy(postId = 21L, floor = 0, content = listOf(NativeOfflineTrialExportBlock.Text("父楼缺失时的独立回复")))
        val parentId = 20L
        repo.applyBatch("34", "1001", "old", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("历史归档", "", 1, "old", byteArrayOf(0), savedAt = 1L),
            posts = listOf(NativeOfflineArchiveDb.PostRecord(10L, 1, 2, null, proto = byteArrayOf(0),
                portable = NativeOfflinePortableArchive.encodePost(root))),
            subposts = listOf(NativeOfflineArchiveDb.SubpostRecord(parentId, 21L, 2, null, byteArrayOf(0),
                NativeOfflinePortableArchive.encodePost(child))),
        ))

        assertThrows(IllegalStateException::class.java) {
            NativeOfflineThreadExporter.write(repo, "34", "1001", "old") {
                throw AssertionError("Incomplete archive opened the export destination")
            }
        }
        val archive = requireNotNull(repo.readPortableReaderArchive("34", "1001", "old"))
        val placeholderPage = requireNotNull(archive.readPage(listOf(parentId)))
        assertEquals(parentId, placeholderPage.posts.single().postId)
        assertEquals(listOf(child), placeholderPage.subposts[parentId])
        assertEquals(NativeOfflinePortableArchive.Coverage.PARTIAL, placeholderPage.coverage)
        val reader = NativeOfflineThreadExporter.portableReader("34", archive)
        val html = requireNotNull(reader.render(reader.startPath))
        assertTrue(html.contains("可读首楼") && html.contains("父楼缺失时的独立回复"))
        assertTrue(html.contains(Text.PORTABLE_PARTIAL_NOTICE) && !html.contains(Text.EXPORT_MISSING_CONTENT))
        assertEquals(listOf(10L), requireNotNull(archive.readPage(listOf(10L))).posts.map { it.postId })
    }

    @Test
    fun historicalArchiveWithOnlyIndependentRepliesCanBeReadButNotExported() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("only-independent-replies")) { InMemoryArchiveDb() }
        val child = NativeOfflineTrialExportPost(21L, 0, 4, null, null, listOf(NativeOfflineTrialExportBlock.Text("仅存的楼中楼")))
        repo.applyBatch("34", "1001", "old", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("历史归档", "", 1, "old", byteArrayOf(0), savedAt = 1L),
            subposts = listOf(NativeOfflineArchiveDb.SubpostRecord(20L, 21L, 4, null, byteArrayOf(0),
                NativeOfflinePortableArchive.encodePost(child))),
        ))

        assertEquals(NativeOfflinePortableArchive.Coverage.PARTIAL, repo.listThreads("34").single().portableCoverage)
        val archive = requireNotNull(repo.readPortableReaderArchive("34", "1001", "old"))
        val reader = NativeOfflineThreadExporter.portableReader("34", archive)
        val html = requireNotNull(reader.render(reader.startPath))
        assertTrue(html.contains(Text.PORTABLE_PARTIAL_NOTICE) && !html.contains(Text.EXPORT_MISSING_CONTENT))
        assertTrue(html.contains("仅存的楼中楼"))
        assertThrows(IllegalStateException::class.java) {
            NativeOfflineThreadExporter.write(repo, "34", "1001", "old") {
                throw AssertionError("Incomplete archive opened the export destination")
            }
        }
    }

    @Test
    fun sortOnlyBatchUpdatesDefaultSortWithoutReplacingSavedPosts() {
        val db = InMemoryArchiveDb()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("archive-sort")) { db }
        repo.applyBatch(
            accountId = "34",
            threadId = "1001",
            hostStamp = "host",
            batch = NativeOfflineArchiveDb.BatchWrite(
                threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite(
                    title = "Thread",
                    forumName = "Forum",
                    stage = 1,
                    hostStamp = "host",
                    headerProto = byteArrayOf(1),
                    defaultSortType = 2,
                    savedAt = 1L,
                ),
                posts = listOf(
                    NativeOfflineArchiveDb.PostRecord(10L, 1, 10, 1L, proto = byteArrayOf(10)),
                    NativeOfflineArchiveDb.PostRecord(20L, 2, 20, 2L, proto = byteArrayOf(20)),
                ),
                hotPages = listOf(HotPageWrite(false, 1, mapOf(20L to 1))),
                updatedAt = 1L,
            ),
        )

        repo.applyBatch(
            accountId = "34",
            threadId = "1001",
            hostStamp = "host",
            batch = NativeOfflineArchiveDb.BatchWrite(defaultSortType = 1, updatedAt = 2L),
        )
        repo.applyBatch(
            accountId = "34",
            threadId = "1001",
            hostStamp = "host",
            batch = NativeOfflineArchiveDb.BatchWrite(
                threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite(
                    "Thread", "Forum", 1, "host", byteArrayOf(2), savedAt = 3L,
                ),
                updatedAt = 3L,
            ),
        )

        val loaded = requireNotNull(repo.readPortableReaderArchive("34", "1001", "host"))
        assertEquals(1, loaded.thread.defaultSortType)
        assertEquals(listOf(10L, 20L), loaded.postHints.map { it.postId })
        assertEquals(listOf(NativeOfflineTrialTargets.HotOrder(false, 20L, 1, 1)), loaded.hotOrders)
    }

    @Test
    fun hotOrdersRemainIndependentAcrossScopesSortChangesAndGenerationsInTheSharedLibrary() {
        val databases = HashMap<File, InMemoryArchiveDb>()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("scoped-orders")) {
            databases.getOrPut(it) { InMemoryArchiveDb() }
        }
        val posts = listOf(
            NativeOfflineArchiveDb.PostRecord(10L, 1, 1, 1L, proto = byteArrayOf(10)),
            NativeOfflineArchiveDb.PostRecord(20L, 2, 2, 1L, proto = byteArrayOf(20)),
            NativeOfflineArchiveDb.PostRecord(30L, 3, 3, 1L, proto = byteArrayOf(30)),
        )
        fun create(account: String, stamp: String, orders: List<NativeOfflineTrialTargets.HotOrder>) {
            repo.applyBatch(
                account, "1001", stamp,
                NativeOfflineArchiveDb.BatchWrite(
                    threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("Thread", "Forum", 1, stamp, byteArrayOf(1), savedAt = 1L),
                    posts = posts,
                    hotPages = orders.asHotPages(),
                ),
            )
        }
        val authorOrders = listOf(
            NativeOfflineTrialTargets.HotOrder(true, 20L, 1, 1),
            NativeOfflineTrialTargets.HotOrder(true, 30L, 1, 2),
        )
        create("34", "host", authorOrders)
        assertFalse(repo.listThreads("34").single().hasHotOrder)
        val allOrders = listOf(
            NativeOfflineTrialTargets.HotOrder(false, 20L, 1, 2),
            NativeOfflineTrialTargets.HotOrder(false, 30L, 1, 1),
        )
        repo.applyBatch("34", "1001", "host", NativeOfflineArchiveDb.BatchWrite(hotPages = allOrders.asHotPages()))
        assertTrue(repo.listThreads("34").single().hasHotOrder)
        val revisited = NativeOfflineTrialTargets.HotOrder(true, 20L, 2, 1)
        repo.applyBatch("34", "1001", "host", NativeOfflineArchiveDb.BatchWrite(hotPages = listOf(revisited).asHotPages()))
        listOf(NativeOfflineTrialTargets.SORT_TYPE_ASC, NativeOfflineTrialTargets.SORT_TYPE_DESC).forEach { sort ->
            repo.applyBatch("34", "1001", "host", NativeOfflineArchiveDb.BatchWrite(defaultSortType = sort))
        }
        val expected = (allOrders + authorOrders.last() + revisited).toSet()
        val saved = requireNotNull(repo.readPortableReaderArchive("34", "1001", "host"))
        assertEquals(expected, saved.hotOrders.toSet())
        assertEquals(listOf(1, 2, 3), saved.postHints.map { it.floor })

        val siblingOrder = NativeOfflineTrialTargets.HotOrder(false, 20L, 3, 1)
        create("34", "new-host", listOf(siblingOrder))
        assertEquals(expected, requireNotNull(repo.readPortableReaderArchive("34", "1001", "host")).hotOrders.toSet())
        assertEquals(expected, requireNotNull(repo.readPortableReaderArchive("35", "1001", "host")).hotOrders.toSet())
        assertEquals(listOf(siblingOrder), requireNotNull(repo.readPortableReaderArchive("34", "1001", "new-host")).hotOrders)
        assertTrue(repo.deleteThread("34", "1001"))
        assertTrue(repo.listThreads("34").isEmpty())
        assertTrue(repo.listThreads("35").isEmpty())
    }

    @Test
    fun descendingSelectionFromPageThreeWinsOverALateSelectionAndSubsequentPagination() {
        checkCaptureOrder { session, worker, load ->
            val capture = NativeOfflineTrialRequestCapture()
            val hot = beginRequest(capture, NativeOfflineTrialTargets.SortMode.HOT)
            publishPage(session, capture, hot, 10L)
            worker.submit { flushSession(session) }.get(5, TimeUnit.SECONDS)
            assertEquals(NativeOfflineTrialTargets.SORT_TYPE_HOT, load().thread.defaultSortType)

            val ascending = beginRequest(capture, NativeOfflineTrialTargets.SortMode.ASC)
            val descending = beginRequest(capture, NativeOfflineTrialTargets.SortMode.DESC, page = 3)
            publishPage(session, capture, descending, 20L)
            worker.submit { flushSession(session) }.get(5, TimeUnit.SECONDS)
            assertEquals(NativeOfflineTrialTargets.SORT_TYPE_DESC, load().thread.defaultSortType)

            publishPage(session, capture, ascending, 30L)
            worker.submit { flushSession(session) }.get(5, TimeUnit.SECONDS)
            assertEquals(NativeOfflineTrialTargets.SORT_TYPE_DESC, load().thread.defaultSortType)
            val pagination = beginRequest(capture, NativeOfflineTrialTargets.SortMode.ASC, page = 2, isExplicitPagination = true)
            publishPage(session, capture, pagination, 40L)
            worker.submit { flushSession(session) }.get(5, TimeUnit.SECONDS)
            val saved = load()
            assertEquals(NativeOfflineTrialTargets.SORT_TYPE_DESC, saved.thread.defaultSortType)
            assertEquals(listOf(10L, 20L, 30L, 40L), saved.postHints.map { it.postId })
            assertEquals(listOf(NativeOfflineTrialTargets.HotOrder(false, 10L, 1, 1)), saved.hotOrders)
        }
    }

    @Test
    fun lateHotRefreshRetainsItsPostsWithoutReplacingNewerRanksInTheSameScopeAndPage() {
        checkCaptureOrder { session, worker, load ->
            val capture = NativeOfflineTrialRequestCapture()
            val earlierPage = beginRequest(capture, NativeOfflineTrialTargets.SortMode.HOT, page = 2, isExplicitPagination = true)
            val older = beginRequest(capture, NativeOfflineTrialTargets.SortMode.HOT)
            val author = beginRequest(capture, NativeOfflineTrialTargets.SortMode.HOT, onlyAuthor = true)
            val newer = beginRequest(capture, NativeOfflineTrialTargets.SortMode.HOT)
            publishPage(session, capture, newer, 20L)
            worker.submit { flushSession(session) }.get(5, TimeUnit.SECONDS)

            publishPage(session, capture, older, 30L)
            publishPage(session, capture, author, 40L)
            publishPage(session, capture, earlierPage, 50L)
            worker.submit { flushSession(session) }.get(5, TimeUnit.SECONDS)
            val saved = load()
            assertEquals(listOf(20L, 30L, 40L, 50L), saved.postHints.map { it.postId })
            assertEquals(setOf(
                NativeOfflineTrialTargets.HotOrder(false, 20L, 1, 1),
                NativeOfflineTrialTargets.HotOrder(true, 40L, 1, 1),
                NativeOfflineTrialTargets.HotOrder(false, 50L, 2, 1),
            ), saved.hotOrders.toSet())
        }
    }

    @Test
    fun lateHotPageKeepsNewerCrossPageRankAndRetainsItsUncontestedRanksInEitherBatchLayout() {
        listOf(false, true).forEach { splitBatch ->
            checkCaptureOrder { session, worker, load ->
                val capture = NativeOfflineTrialRequestCapture()
                val older = beginRequest(capture, NativeOfflineTrialTargets.SortMode.HOT, page = 2, isExplicitPagination = true)
                val newer = beginRequest(capture, NativeOfflineTrialTargets.SortMode.HOT)
                val author = beginRequest(capture, NativeOfflineTrialTargets.SortMode.HOT, onlyAuthor = true)
                publishPage(session, capture, newer, 20L, 30L)
                if (splitBatch) worker.submit { flushSession(session) }.get(5, TimeUnit.SECONDS)
                publishPage(session, capture, author, 40L)
                publishPage(session, capture, older, 40L, 20L, 50L)
                worker.submit { flushSession(session) }.get(5, TimeUnit.SECONDS)

                val saved = load()
                assertEquals(listOf(20L, 30L, 40L, 50L), saved.postHints.map { it.postId })
                assertEquals(setOf(
                    NativeOfflineTrialTargets.HotOrder(false, 20L, 1, 1),
                    NativeOfflineTrialTargets.HotOrder(false, 30L, 1, 2),
                    NativeOfflineTrialTargets.HotOrder(false, 40L, 2, 1),
                    NativeOfflineTrialTargets.HotOrder(false, 50L, 2, 3),
                    NativeOfflineTrialTargets.HotOrder(true, 40L, 1, 1),
                ), saved.hotOrders.toSet())
            }
        }
    }

    @Test
    fun aRetriedHotPageWithOnlySupersededRanksStillDisplacesItsPreviousRanks() {
        val db = InMemoryArchiveDb()
        checkCaptureOrder(db) { session, worker, load ->
            val capture = NativeOfflineTrialRequestCapture()
            val initial = beginRequest(capture, NativeOfflineTrialTargets.SortMode.HOT)
            val previousPage = beginRequest(capture, NativeOfflineTrialTargets.SortMode.HOT, page = 2, isExplicitPagination = true)
            publishPage(session, capture, initial, 10L)
            publishPage(session, capture, previousPage, 60L)
            worker.submit { flushSession(session) }.get(5, TimeUnit.SECONDS)

            val older = beginRequest(capture, NativeOfflineTrialTargets.SortMode.HOT, page = 2, isExplicitPagination = true)
            val newer = beginRequest(capture, NativeOfflineTrialTargets.SortMode.HOT)
            publishPage(session, capture, newer, 20L)
            worker.submit { flushSession(session) }.get(5, TimeUnit.SECONDS)
            publishPage(session, capture, older, 20L)
            worker.submit {
                db.beforeApply = {
                    db.beforeApply = null
                    error("Simulated database write failure")
                }
                val failure = assertThrows(java.lang.reflect.InvocationTargetException::class.java) { flushSession(session) }
                assertEquals("Simulated database write failure", failure.cause?.message)
                assertTrue(load().hotOrders.single { it.postId == 60L }.current)
                flushSession(session)
            }.get(5, TimeUnit.SECONDS)

            val saved = load()
            assertEquals(setOf(10L, 20L, 60L), saved.postHints.map { it.postId }.toSet())
            assertEquals(setOf(
                NativeOfflineTrialTargets.HotOrder(false, 10L, 1, 1, current = false),
                NativeOfflineTrialTargets.HotOrder(false, 20L, 1, 1),
                NativeOfflineTrialTargets.HotOrder(false, 60L, 2, 1, current = false),
            ), saved.hotOrders.toSet())
        }
    }

    @Test
    fun finishingCaptureReadsOnlyItsCommittedGenerationCountsWithoutListingTheAccount() {
        val db = InMemoryArchiveDb()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { db }
        val media = listOf(
            NativeOfflineArchiveDb.MediaRecord("a".repeat(64), "blobs/images/original.jpg", true, null, 100, 0),
            NativeOfflineArchiveDb.MediaRecord("b".repeat(64), "blobs/images/preview.jpg", false, null, 20, 0),
        )
        repo.applyBatch("34", "1001", portableStamp, NativeOfflineArchiveDb.BatchWrite(
            threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("Current", "", 1, portableStamp, byteArrayOf(), savedAt = 1L),
            posts = listOf(
                NativeOfflineArchiveDb.PostRecord(10L, 1, 1, 1L, proto = byteArrayOf(1)),
                NativeOfflineArchiveDb.PostRecord(20L, 2, 2, 2L, proto = byteArrayOf(2)),
                NativeOfflineArchiveDb.PostRecord(30L, 0, 3, 3L, proto = byteArrayOf(3)),
            ),
            subfloorMetas = listOf(NativeOfflineArchiveDb.SubfloorMetaRecord(20L, byteArrayOf(1), 1L)),
            subposts = listOf(
                NativeOfflineArchiveDb.SubpostRecord(20L, 21L, 2, 2L, byteArrayOf(2)),
                NativeOfflineArchiveDb.SubpostRecord(20L, 22L, 3, 3L, byteArrayOf(3)),
            ),
            media = media,
            threadMediaKeys = media.map { it.key },
            updatedAt = 1L,
        ))
        repo.applyBatch("34", "1001", "older", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("Historical", "", 1, "older", byteArrayOf(1), savedAt = 2L),
            updatedAt = 2L,
        ))

        val worker = Executors.newSingleThreadScheduledExecutor()
        val session = storageSession(repo, worker)
        try {
            db.allowThreadListing = false
            val finished = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(finished::complete)
            assertEquals(NativeOfflineArchiveSession.Summary(true, 2, 1, 2, 2, 1, 0, 0, 0), finished.get(5, TimeUnit.SECONDS).getOrThrow())
        } finally {
            session.cancel()
            worker.shutdownNow()
        }
    }

    @Test
    fun finishingCapturePublishesWebpCachedUnderTheDisplayedCdnVariant() {
        val db = InMemoryArchiveDb()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { db }
        val key = "a".repeat(64)
        val primary = "https://tiebapic.baidu.com/forum/w%3D1080/sign=preview/post.jpg?tbpicau=test&size=1080"
        val cached = "https://tiebapic.baidu.com/forum/w%3D1080/sign=preview/post.webp?tbpicau=test&size=1080"
        val webp = byteArrayOf(0x52, 0x49, 0x46, 0x46, 0, 0, 0, 0, 0x57, 0x45, 0x42, 0x50)
        val image = NativeOfflineTrialTargets.Image(key, primary, null, listOf(primary), longPicture = false)
        val opener = NativeOfflineTrialTargets.EncodedPost(
            1001, 1, 1, 1L, 0L,
            NativeOfflineTrialExportPost(1001, 1, 1, 1L, null, listOf(NativeOfflineTrialExportBlock.Image(key, ""))),
            listOf(image), emptyList(),
        )
        val extracted = NativeOfflineTrialTargets.ExtractedCapture(
            1, "Thread", "Forum", 0, true, listOf(opener), emptyList(), hotPage = null,
        )
        val worker = Executors.newSingleThreadScheduledExecutor()
        val session = storageSession(repo, worker, openCachedPreview = { url, _ ->
            if (url == cached) webp.inputStream() else null
        })
        try {
            session.enqueueCapture(NativeOfflineTrialTargets.Capture(1, extracted))
            val finished = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(finished::complete)
            assertEquals(1, finished.get(5, TimeUnit.SECONDS).getOrThrow().imageCount)
            val saved = repo.readThreadState("34", "1001", portableStamp).mediaStates.getValue(key)
            assertTrue(saved.relPath.endsWith(".webp"))
            assertFalse(saved.original)
            assertTrue(repo.hasMediaFile("34", saved))
        } finally {
            session.cancel()
            worker.shutdownNow()
        }
    }

    @Test
    fun mediaCacheMissIsRetriedDuringTheVisitWhenTheHostCacheFills() {
        val db = InMemoryArchiveDb()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { db }
        val key = "b".repeat(64)
        val source = "https://tiebapic.baidu.com/forum/post-late.jpg"
        val image = NativeOfflineTrialTargets.Image(key, source, null, listOf(source), longPicture = false)
        val post = NativeOfflineTrialTargets.EncodedPost(
            1002, 1, 1, 1L, 0L,
            NativeOfflineTrialExportPost(
                1002, 1, 1, 1L, null,
                listOf(NativeOfflineTrialExportBlock.Image(key, "Late image")),
            ),
            listOf(image), emptyList(),
        )
        val extracted = NativeOfflineTrialTargets.ExtractedCapture(
            1, "Thread", "Forum", 0, true, listOf(post), emptyList(), hotPage = null,
        )
        var cacheReady = false
        var clock = System.nanoTime()
        var probes = 0
        val worker = Executors.newSingleThreadScheduledExecutor()
        val session = storageSession(repo, worker, nanoTime = { clock }, openCachedPreview = { url, _ ->
            probes++
            if (cacheReady && url == source) sampleJpeg.inputStream() else null
        })
        try {
            session.enqueueCapture(NativeOfflineTrialTargets.Capture(1, extracted))
            worker.submit {
                flushSession(session)
                assertTrue(repo.readThreadState("34", "1001", portableStamp).mediaStates.isEmpty())
                val before = probes
                cacheReady = true
                flushSession(session)
                assertEquals("A cache miss must back off rather than immediately probing again", before, probes)
                clock += TimeUnit.SECONDS.toNanos(2)
                flushSession(session)
                val saved = repo.readThreadState("34", "1001", portableStamp).mediaStates.getValue(key)
                assertTrue(repo.hasMediaFile("34", saved))
            }.get(5, TimeUnit.SECONDS)
        } finally {
            session.cancel()
            worker.shutdownNow()
        }
    }

    @Test
    fun finishingCaptureRetriesOnlyUnresolvedAvatarsWhenTheHostCacheFillsLate() {
        val db = InMemoryArchiveDb()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { db }
        val source = "https://himg.bdimg.com/sys/portraitn/item/tb.late-avatar?size=80"
        val storedSource = "https://himg.bdimg.com/sys/portraitn/item/tb.already-stored"
        val lateKey = requireNotNull(NativeOfflineTrialImageFiles.avatarKey(source))
        val storedKey = requireNotNull(NativeOfflineTrialImageFiles.avatarKey(storedSource))
        val probes = mutableListOf<String>()
        var cacheReady = false
        val worker = Executors.newSingleThreadScheduledExecutor()
        val session = storageSession(repo, worker, openCachedPreview = { url, _ ->
            probes += url
            when {
                url == storedSource -> sampleJpeg.inputStream()
                cacheReady && url == source -> samplePng.inputStream()
                else -> null
            }
        })
        try {
            worker.submit {
                stageSession(session, header = portableHeader())
                session.enqueueAvatarUrl(lateKey, source)
                session.enqueueAvatarUrl(storedKey, storedSource)
                flushSession(session)
                assertEquals(setOf(storedKey), repo.readThreadState("34", "1001", portableStamp).avatars.map { it.key }.toSet())
                assertTrue(source in probes)

                probes.clear()
                cacheReady = true
                flushSession(session)
                assertTrue("Unrelated batches must not repeatedly probe misses", probes.isEmpty())
            }.get(5, TimeUnit.SECONDS)

            val finished = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(finished::complete)
            assertTrue(finished.get(5, TimeUnit.SECONDS).getOrThrow().saved)
            assertEquals(listOf(source), probes)
            val avatars = repo.readThreadState("34", "1001", portableStamp).avatars
            assertEquals(setOf(lateKey, storedKey), avatars.map { it.key }.toSet())
            assertTrue(avatars.all { repo.hasAvatarFile("34", it) })
        } finally {
            session.cancel()
            worker.shutdownNow()
        }
    }

    @Test
    fun avatarBatchContinuesAfterItsBudgetWithoutAnotherPageEventOrAnExit() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val first = "https://himg.bdimg.com/sys/portraitn/item/tb.first"
        val second = "https://himg.bdimg.com/sys/portraitn/item/tb.second"
        val firstKey = requireNotNull(NativeOfflineTrialImageFiles.avatarKey(first))
        val secondKey = requireNotNull(NativeOfflineTrialImageFiles.avatarKey(second))
        val secondProbe = CompletableFuture<Unit>()
        val worker = Executors.newSingleThreadScheduledExecutor()
        var tick = System.nanoTime()
        val session = storageSession(repo, worker, nanoTime = { tick }, openCachedPreview = { url, _ ->
            when (url) {
                first -> tick += TimeUnit.SECONDS.toNanos(5)
                second -> secondProbe.complete(Unit)
                else -> error("Unexpected cache lookup")
            }
            sampleJpeg.inputStream()
        })
        try {
            worker.submit {
                stageSession(session, header = portableHeader())
                session.enqueueAvatarUrl(firstKey, first)
                session.enqueueAvatarUrl(secondKey, second)
            }.get(5, TimeUnit.SECONDS)
            secondProbe.get(3, TimeUnit.SECONDS)
            val saved = worker.submit<Set<String>> {
                repo.readThreadState("34", "1001", portableStamp).avatars.map { it.key }.toSet()
            }.get(5, TimeUnit.SECONDS)
            assertEquals(setOf(firstKey, secondKey), saved)
        } finally {
            session.cancel()
            worker.shutdownNow()
        }
    }

    @Test
    fun avatarStreamIsClosedWhenTheRepositoryCannotLookUpItsRecord() {
        val db = InMemoryArchiveDb().apply { beforeReadAvatar = { error("Simulated database read failure") } }
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { db }
        val avatar = object : ByteArrayInputStream(sampleJpeg) {
            var closed = false
            override fun close() { closed = true }
        }

        assertThrows(IllegalStateException::class.java) {
            repo.storeAvatarFromStream("34", "a".repeat(64), avatar, Long.MAX_VALUE)
        }
        assertTrue("The cache stream must be closed even before copying starts", avatar.closed)
    }

    @Test
    fun previewStreamIsClosedWhenTheRepositoryCannotReadReusableImage() {
        val memory = InMemoryArchiveDb()
        val db = object : NativeOfflineArchiveDb by memory {
            override fun readMedia(key: String): NativeOfflineArchiveDb.MediaRecord? = error("Simulated database read failure")
        }
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { db }
        val preview = object : ByteArrayInputStream(sampleJpeg) {
            var closed = false
            override fun close() { closed = true }
        }
        assertThrows(IllegalStateException::class.java) {
            repo.storePreviewFromStream("34", "a".repeat(64), preview, Long.MAX_VALUE)
        }
        assertTrue("The preview stream must be closed before copying starts", preview.closed)
    }

    @Test
    fun interruptedAvatarBatchKeepsTheFailedAndUnprocessedItemsForTheNextFlush() {
        val db = InMemoryArchiveDb()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { db }
        val urls = listOf("tb.first", "tb.second", "tb.third").map { "https://himg.bdimg.com/sys/portraitn/item/$it" }
        val keys = urls.map { requireNotNull(NativeOfflineTrialImageFiles.avatarKey(it)) }
        val worker = Executors.newSingleThreadScheduledExecutor()
        val session = storageSession(repo, worker, openCachedPreview = { _, _ -> sampleJpeg.inputStream() })
        try {
            worker.submit {
                stageSession(session, header = portableHeader())
                keys.zip(urls).forEach { (key, url) -> session.enqueueAvatarUrl(key, url) }
                db.beforeReadAvatar = { key -> if (key == keys[1]) error("Simulated database read failure") }
                try {
                    val failure = assertThrows(java.lang.reflect.InvocationTargetException::class.java) { flushSession(session) }
                    assertEquals("Simulated database read failure", failure.cause?.message)
                } finally {
                    db.beforeReadAvatar = null
                }
            }.get(5, TimeUnit.SECONDS)
            val finished = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(finished::complete)
            assertTrue(finished.get(5, TimeUnit.SECONDS).getOrThrow().saved)
            assertEquals(keys.toSet(), repo.readThreadState("34", "1001", portableStamp).avatars.map { it.key }.toSet())
        } finally {
            session.cancel()
            worker.shutdownNow()
        }
    }

    @Test
    fun hostAvatarRequestSupersedesTheEarlierProtocolCacheAlias() {
        val db = InMemoryArchiveDb()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { db }
        val protocolAlias = "https://himg.bdimg.com/sys/portraitn/item/tb.avatar"
        val nativeRequest = "http://tb.himg.baidu.com/sys/portrait/item/tb.avatar?size=80"
        val key = requireNotNull(NativeOfflineTrialImageFiles.avatarKey(nativeRequest))
        assertEquals(key, NativeOfflineTrialImageFiles.avatarKey(protocolAlias))
        val probes = mutableListOf<String>()
        val worker = Executors.newSingleThreadScheduledExecutor()
        val session = storageSession(repo, worker, openCachedPreview = { url, _ ->
            probes += url
            if (url == nativeRequest) samplePng.inputStream() else null
        })
        try {
            worker.submit {
                stageSession(session, header = portableHeader())
                session.enqueueAvatarUrl(key, protocolAlias)
                session.enqueueAvatarUrl(key, nativeRequest)
                flushSession(session)
                assertEquals(listOf(nativeRequest), probes)
                assertTrue(repo.hasAvatarFile("34", repo.readThreadState("34", "1001", portableStamp).avatars.single()))
            }.get(5, TimeUnit.SECONDS)
        } finally {
            session.cancel()
            worker.shutdownNow()
        }
    }

    @Test
    fun favoriteObservedLegacyTypeFindsAnotherAuthorsExistingCache() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val observed = "tb.observed?t=123"
        val earlier = "tb.earlier?t=123"
        val earlierKey = requireNotNull(NativeOfflineTrialImageFiles.avatarKey(earlier))
        val worker = Executors.newSingleThreadScheduledExecutor()
        val session = storageSession(repo, worker, openCachedLegacyAvatar = { source, type, _ ->
            samplePng.inputStream().takeIf { source == earlier && type == 28 }
        })
        try {
            worker.submit {
                stageSession(session, header = portableHeader())
                session.enqueueAvatarUrl(requireNotNull(NativeOfflineTrialImageFiles.avatarKey(observed)), observed, 28)
                session.enqueueAvatarUrl(earlierKey, earlier)
                flushSession(session)
                val saved = repo.readThreadState("34", "1001", portableStamp).avatars.single()
                assertEquals(earlierKey, saved.key)
                assertTrue(repo.hasAvatarFile("34", saved))
            }.get(5, TimeUnit.SECONDS)
        } finally { session.cancel(); worker.shutdownNow() }
    }

    @Test
    fun finishingCaptureRetriesTheLegacyLoaderWithTheExactPortraitAndResourceType() {
        val db = InMemoryArchiveDb()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { db }
        val source = "tb.avatar?t=123"
        val key = requireNotNull(NativeOfflineTrialImageFiles.avatarKey(source))
        val probes = mutableListOf<Pair<String, Int>>()
        val worker = Executors.newSingleThreadScheduledExecutor()
        val session = storageSession(repo, worker, openCachedLegacyAvatar = { requested, type, _ ->
            probes += requested to type
            sampleJpeg.inputStream().takeIf { probes.size == 2 }
        })
        try {
            worker.submit {
                stageSession(session, header = portableHeader())
                session.enqueueAvatarUrl(key, requireNotNull(NativeOfflineTrialImageFiles.avatarUrl(source)))
                session.enqueueAvatarUrl(key, source, legacyType = 28)
                flushSession(session)
                assertEquals(listOf(source to 28), probes)
                assertTrue(repo.readThreadState("34", "1001", portableStamp).avatars.isEmpty())
            }.get(5, TimeUnit.SECONDS)

            val finished = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(finished::complete)
            assertTrue(finished.get(5, TimeUnit.SECONDS).getOrThrow().saved)
            assertEquals(listOf(source to 28, source to 28), probes)
            val saved = repo.readThreadState("34", "1001", portableStamp).avatars.single()
            assertEquals(key, saved.key)
            assertTrue(repo.hasAvatarFile("34", saved))
        } finally {
            session.cancel()
            worker.shutdownNow()
        }
    }

    @Test
    fun finishingCaptureSavesAllUncachedAvatarsAcrossMultipleTimeSlices() {
        val db = InMemoryArchiveDb()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { db }
        val sources = (1..24).map { "tb.uncached-$it" }
        val keys = sources.map { requireNotNull(NativeOfflineTrialImageFiles.avatarKey(it)) }
        val requests = mutableListOf<String>()
        var tick = System.nanoTime()
        val worker = Executors.newSingleThreadScheduledExecutor()
        val session = storageSession(repo, worker, nanoTime = { tick }, storeAvatarFromUrl = { account, key, _, deadline, _ ->
            requests += key
            tick += TimeUnit.SECONDS.toNanos(3)
            if (tick < deadline) repo.storeAvatarFromBytes(account, key, sampleJpeg) else null
        })
        try {
            worker.submit {
                stageSession(session, header = portableHeader())
                keys.zip(sources).forEach { (key, source) -> session.enqueueAvatarUrl(key, source) }
                flushSession(session)
                assertTrue(repo.readThreadState("34", "1001", portableStamp).avatars.isEmpty())
            }.get(5, TimeUnit.SECONDS)

            val finished = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(finished::complete)
            assertTrue(finished.get(5, TimeUnit.SECONDS).getOrThrow().saved)
            assertEquals(keys, requests)
            val saved = repo.readThreadState("34", "1001", portableStamp).avatars
            assertEquals(keys.toSet(), saved.map { it.key }.toSet())
            assertTrue(saved.all { repo.hasAvatarFile("34", it) })
        } finally {
            session.cancel()
            worker.shutdownNow()
        }
    }

    @Test
    fun finishingCaptureContinuesPastAFailedAvatarWithoutRetryingIt() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val sources = (1..4).map { "tb.partial-$it" }
        val keys = sources.map { requireNotNull(NativeOfflineTrialImageFiles.avatarKey(it)) }
        val requests = mutableListOf<String>()
        var tick = System.nanoTime()
        val worker = Executors.newSingleThreadScheduledExecutor()
        val session = storageSession(repo, worker, nanoTime = { tick }, storeAvatarFromUrl = { account, key, _, _, _ ->
            requests += key
            tick += TimeUnit.SECONDS.toNanos(3)
            if (key == keys.first()) null else repo.storeAvatarFromBytes(account, key, sampleJpeg)
        })
        try {
            worker.submit {
                stageSession(session, header = portableHeader())
                keys.zip(sources).forEach { (key, source) -> session.enqueueAvatarUrl(key, source) }
                flushSession(session)
            }.get(5, TimeUnit.SECONDS)
            val finished = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(finished::complete)
            assertTrue(finished.get(5, TimeUnit.SECONDS).getOrThrow().saved)
            assertEquals(keys, requests)
            assertEquals(keys.drop(1).toSet(), repo.readThreadState("34", "1001", portableStamp).avatars.map { it.key }.toSet())
        } finally {
            session.cancel()
            worker.shutdownNow()
        }
    }

    @Test
    fun finishingCaptureDownloadsAnUncachedAvatarOnlyOnce() {
        val db = InMemoryArchiveDb()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { db }
        val source = "tb.topic-author"
        val key = requireNotNull(NativeOfflineTrialImageFiles.avatarKey(source))
        val requests = mutableListOf<Triple<String, String, String>>()
        val worker = Executors.newSingleThreadScheduledExecutor()
        val session = storageSession(repo, worker, storeAvatarFromUrl = { account, avatarKey, url, _, _ ->
            requests += Triple(account, avatarKey, url)
            repo.storeAvatarFromBytes(account, avatarKey, sampleJpeg)
        })
        try {
            worker.submit {
                stageSession(session, header = portableHeader())
                session.enqueueAvatarUrl(key, source)
                flushSession(session)
                assertTrue(repo.readThreadState("34", "1001", portableStamp).avatars.isEmpty())
            }.get(5, TimeUnit.SECONDS)

            val finished = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(finished::complete)
            assertTrue(finished.get(5, TimeUnit.SECONDS).getOrThrow().saved)
            assertEquals(
                listOf(Triple("34", key, "https://himg.bdimg.com/sys/portraitn/item/$source")),
                requests,
            )
            val saved = repo.readThreadState("34", "1001", portableStamp).avatars.single()
            assertEquals(key, saved.key)
            assertTrue(repo.hasAvatarFile("34", saved))
        } finally {
            session.cancel()
            worker.shutdownNow()
        }
    }

    @Test
    fun sessionRetainsViewStateUntilHeaderAndPersistsItWhenContentIsUnchanged() {
        val db = InMemoryArchiveDb()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("session-orders")) { db }
        val worker = Executors.newSingleThreadScheduledExecutor()
        val session = storageSession(repo, worker)
        val initialOrder = NativeOfflineTrialTargets.HotOrder(false, 20L, 1, 1)
        val post = portablePost(20L, 2, 2)
        try {
            session.startAsync()
            worker.submit {
                stageSession(session, hotOrders = listOf(initialOrder), defaultSortType = NativeOfflineTrialTargets.SORT_TYPE_HOT)
                flushSession(session)
            }.get(5, TimeUnit.SECONDS)
            assertTrue(repo.listThreads("34").isEmpty())
            worker.submit {
                stageSession(
                    session,
                    posts = listOf(post),
                    header = portableHeader(),
                )
                flushSession(session)
            }.get(5, TimeUnit.SECONDS)
            assertEquals(listOf(initialOrder), requireNotNull(repo.readPortableThread("34", "1001", portableStamp)).hotOrders)
            assertEquals(NativeOfflineTrialTargets.SORT_TYPE_HOT, requireNotNull(repo.readPortableThread("34", "1001", portableStamp)).thread.defaultSortType)
            val updatedOrder = initialOrder.copy(page = 2)
            worker.submit {
                stageSession(session, posts = listOf(post), hotOrders = listOf(updatedOrder), defaultSortType = NativeOfflineTrialTargets.SORT_TYPE_DESC)
                flushSession(session)
            }.get(5, TimeUnit.SECONDS)
            assertTrue(requireNotNull(db.lastBatch).posts.isEmpty())
            assertEquals(listOf(updatedOrder).asHotPages(), requireNotNull(db.lastBatch).hotPages)
            assertEquals(NativeOfflineTrialTargets.SORT_TYPE_DESC, requireNotNull(db.lastBatch).defaultSortType)
            assertEquals(listOf(updatedOrder), requireNotNull(repo.readPortableThread("34", "1001", portableStamp)).hotOrders)

            worker.submit {
                stageSession(session, hotOrders = listOf(initialOrder.copy(onlyAuthor = true)), defaultSortType = NativeOfflineTrialTargets.SORT_TYPE_ASC)
            }.get(5, TimeUnit.SECONDS)
            session.cancel()
            val finished = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(finished::complete)
            assertFalse(finished.get(5, TimeUnit.SECONDS).getOrThrow().saved)
            assertEquals(listOf(updatedOrder), requireNotNull(repo.readPortableThread("34", "1001", portableStamp)).hotOrders)
            assertEquals(NativeOfflineTrialTargets.SORT_TYPE_DESC, requireNotNull(repo.readPortableThread("34", "1001", portableStamp)).thread.defaultSortType)
        } finally {
            session.cancel()
            worker.shutdownNow()
        }
    }

    @Test
    fun failedSessionBatchRestoresViewStateWithoutReplacingNewerPendingValues() {
        val db = InMemoryArchiveDb()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("session-order-failure")) { db }
        repo.applyPortableBatch(
            "34", "1001",
            NativeOfflineArchiveDb.BatchWrite(
                threadHeader = portableHeader(),
                posts = listOf(portablePost(20L, 2, 2)),
            ),
        )
        val worker = Executors.newSingleThreadScheduledExecutor()
        val session = storageSession(repo, worker)
        val allOrder = NativeOfflineTrialTargets.HotOrder(false, 20L, 1, 1)
        val authorOrder = allOrder.copy(onlyAuthor = true)
        val newerOrder = allOrder.copy(page = 3)
        try {
            session.startAsync()
            worker.submit {
                stageSession(session, hotOrders = listOf(allOrder, authorOrder), defaultSortType = NativeOfflineTrialTargets.SORT_TYPE_HOT)
            }.get(5, TimeUnit.SECONDS)
            db.beforeApply = {
                db.beforeApply = null
                stageSession(session, hotOrders = listOf(newerOrder), defaultSortType = NativeOfflineTrialTargets.SORT_TYPE_DESC)
                error("Simulated database write failure")
            }
            val failed = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(failed::complete)
            assertTrue(failed.get(5, TimeUnit.SECONDS).isFailure)
            assertTrue(requireNotNull(repo.readPortableThread("34", "1001", portableStamp)).hotOrders.isEmpty())
            assertEquals(NativeOfflineTrialTargets.SORT_TYPE_ASC, requireNotNull(repo.readPortableThread("34", "1001", portableStamp)).thread.defaultSortType)
            val retried = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(retried::complete)
            assertTrue(retried.get(5, TimeUnit.SECONDS).getOrThrow().saved)
            assertEquals(listOf(allOrder, authorOrder, newerOrder).asHotPages(), requireNotNull(db.lastBatch).hotPages)
            assertEquals(
                setOf(newerOrder, authorOrder),
                requireNotNull(repo.readPortableThread("34", "1001", portableStamp)).hotOrders.toSet(),
            )
            assertEquals(NativeOfflineTrialTargets.SORT_TYPE_DESC, requireNotNull(repo.readPortableThread("34", "1001", portableStamp)).thread.defaultSortType)
        } finally {
            session.cancel()
            worker.shutdownNow()
        }
    }

    @Test
    fun failedImageCommitRetainsItsReferencesAndPreviouslyCommittedAvatarWithoutRecopying() {
        val memory = InMemoryArchiveDb()
        var failImageCommit = true
        val database = object : NativeOfflineArchiveDb by memory {
            override fun applyBatch(key: NativeOfflineArchiveDb.ThreadKey, batch: NativeOfflineArchiveDb.BatchWrite) {
                if (failImageCommit && batch.media.isNotEmpty()) {
                    failImageCommit = false
                    error("Simulated image commit failure")
                }
                memory.applyBatch(key, batch)
            }
        }
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("media-commit-recovery")) { database }
        val image = NativeOfflineTrialTargets.Image("a".repeat(64),
            "https://tiebapic.baidu.com/forum/recovery.jpg", null, emptyList(), false)
        val portrait = "https://himg.bdimg.com/sys/portrait/item/recovery-avatar"
        val avatarKey = requireNotNull(NativeOfflineTrialImageFiles.avatarKey(portrait))
        val author = NativeOfflineTrialExportAuthor(7L, "author", listOf(portrait))
        val post = NativeOfflineTrialTargets.EncodedPost(1001L, 1, 1, 7L, 0L,
            NativeOfflineTrialExportPost(1001L, 1, 1, 7L, author,
                listOf(NativeOfflineTrialExportBlock.Text("saved body"), NativeOfflineTrialExportBlock.Image(image.key, "image"))),
            listOf(image), listOf(portrait))
        val worker = Executors.newSingleThreadScheduledExecutor()
        var imageCopies = 0
        var avatarEncodings = 0
        val session = storageSession(repo, worker, openCachedPreview = { _, _ ->
            imageCopies++
            sampleJpeg.inputStream()
        })
        try {
            session.enqueueCapture(NativeOfflineTrialTargets.Capture(1,
                NativeOfflineTrialTargets.ExtractedCapture(1, "Thread", "Forum", 0, true, listOf(post), emptyList(), null)))
            val avatarSaved = CompletableFuture<Boolean>()
            assertTrue(session.enqueueRenderedAvatar(avatarKey, { avatarEncodings++; samplePng }, avatarSaved::complete))
            val failed = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(failed::complete)
            assertTrue(avatarSaved.get(5, TimeUnit.SECONDS))
            assertTrue(failed.get(5, TimeUnit.SECONDS).isFailure)
            val beforeRetry = repo.readThreadState("34", "1001", portableStamp)
            assertTrue(beforeRetry.mediaStates.isEmpty())
            assertEquals(setOf(avatarKey), beforeRetry.avatars.map { it.key }.toSet())

            val retried = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(retried::complete)
            assertTrue(retried.get(5, TimeUnit.SECONDS).getOrThrow().saved)
            val saved = requireNotNull(repo.readPortableThread("34", "1001", portableStamp))
            assertEquals(listOf(image.key), saved.media.map { it.key })
            assertEquals(listOf(avatarKey), saved.avatars.map { it.key })
            assertTrue(saved.content.posts.single().content.contains(NativeOfflineTrialExportBlock.Text("saved body")))
            assertArrayEquals(sampleJpeg, saved.media.single().file.readBytes())
            assertArrayEquals(samplePng, saved.avatars.single().file.readBytes())
            assertEquals(1, imageCopies)
            assertEquals(1, avatarEncodings)
        } finally {
            session.cancel()
            worker.shutdownNow()
        }
    }

    @Test
    fun sameThreadAcrossHostGenerationsKeepsOldRowsAndMergesOnlyWithinCurrentGeneration() {
        val db = InMemoryArchiveDb()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("archive-generations")) { db }
        repo.applyBatch(
            "34",
            "1001",
            "old-host",
            NativeOfflineArchiveDb.BatchWrite(
                threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("Old", "F", 1, "old-host", byteArrayOf(1), savedAt = 1L),
                posts = listOf(NativeOfflineArchiveDb.PostRecord(10L, 1, 1, 1L, proto = byteArrayOf(10))),
            ),
        )
        repo.applyBatch(
            "34",
            "1001",
            "new-host",
            NativeOfflineArchiveDb.BatchWrite(
                threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("New", "F", 1, "new-host", byteArrayOf(2), savedAt = 2L),
                posts = listOf(NativeOfflineArchiveDb.PostRecord(20L, 1, 2, 2L, proto = byteArrayOf(20))),
            ),
        )

        val old = requireNotNull(repo.readPortableReaderArchive("34", "1001", "old-host"))
        val current = requireNotNull(repo.readPortableReaderArchive("34", "1001", "new-host"))
        assertEquals(listOf(10L), old.postHints.map { it.postId })
        assertEquals(listOf(20L), current.postHints.map { it.postId })
        assertNotNull(repo.readSaveCounts("34", "1001", "old-host"))
        assertNotNull(repo.readSaveCounts("34", "1001", "new-host"))
        assertEquals(setOf("old-host", "new-host"), repo.listThreads("34").map { it.hostStamp }.toSet())

        assertTrue(repo.deleteThread("34", "1001"))
        assertNull(repo.readPortableReaderArchive("34", "1001", "old-host"))
        assertNull(repo.readPortableReaderArchive("34", "1001", "new-host"))
    }

    @Test
    fun threadUsersPreserveInlineSubpostAuthorsAndCleanOrphansOnDelete() {
        val db = InMemoryArchiveDb()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("archive-users")) { db }
        val author = NativeOfflineTrialExportAuthor(99L, "Inline author", emptyList())
        repo.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = portableHeader(), posts = listOf(portablePost(10L, 1, 1)),
            users = listOf(NativeOfflineArchiveDb.UserRecord(99L, byteArrayOf(), 1L,
                NativeOfflinePortableArchive.encodeAuthor(author))),
        ))
        val saved = requireNotNull(repo.readPortableReaderArchive("34", "1001", portableStamp))
        assertEquals(setOf(99L), db.readLinkedUserIds(saved.thread.generationId, listOf(99L)))
        assertEquals(author, db.readPortableAuthors(portableStamp, setOf(99L))[99L])
        assertTrue(repo.deleteThread("34", "1001"))
        assertTrue(db.readPortableAuthors(portableStamp, setOf(99L)).isEmpty())
    }

    @Test
    fun userLinksStayScopedToTheThreadAndUnchangedAuthorsCanJoinAnotherThread() {
        val db = InMemoryArchiveDb()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("archive-user-links")) { db }
        val user = NativeOfflineArchiveDb.UserRecord(99L, byteArrayOf(), 1L,
            NativeOfflinePortableArchive.encodeAuthor(NativeOfflineTrialExportAuthor(99L, "author", emptyList())))
        repo.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(threadHeader = portableHeader(), threadUserIds = listOf(1L)))
        repo.applyPortableBatch("34", "1002", NativeOfflineArchiveDb.BatchWrite(threadHeader = portableHeader(), users = listOf(user), threadUserIds = listOf(2L)))
        val batch = NativeOfflineArchiveDb.BatchWrite(users = listOf(user), threadUserIds = listOf(1L, 2L, 2L, 3L))
        repo.applyPortableBatch("34", "1001", batch)
        assertEquals(listOf(2L, 3L, 99L), requireNotNull(db.lastBatch).threadUserIds)
        assertTrue(requireNotNull(db.lastBatch).users.isEmpty())
        val other = requireNotNull(db.findGenerationId(NativeOfflineArchiveDb.ThreadKey("1002", portableStamp)))
        assertEquals(setOf(2L, 99L), db.readLinkedUserIds(other, listOf(1L, 2L, 3L, 99L)))
        db.beforeApply = { error("Unchanged links and authors must not be written again") }
        repo.applyPortableBatch("34", "1001", batch)
    }

    @Test
    fun singleThreadDeletionRemovesOnlyUnreferencedBlobsAcrossHostGenerations() {
        val db = InMemoryArchiveDb()
        val root = temporary.newFolder("archive-cas")
        val repo = NativeOfflineArchiveRepository(root) { db }
        val sharedKey = "a".repeat(64)
        val uniqueKey = "b".repeat(64)
        val avatarKey = "c".repeat(64)
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)

        val sharedMedia = requireNotNull(
            repo.storeImageFromStream("34", sharedKey, ByteArrayInputStream(sampleJpeg), isOriginal = false, deadline),
        )
        val uniqueMedia = requireNotNull(
            repo.storeImageFromStream("34", uniqueKey, ByteArrayInputStream(samplePng), isOriginal = true, deadline),
        )
        val sharedAvatar = requireNotNull(repo.storeAvatarFromBytes("34", avatarKey, sampleJpeg))

        repo.applyBatch(
            "34",
            "1001",
            "old-host",
            NativeOfflineArchiveDb.BatchWrite(
                threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("T1", "F1", 12, "old-host", byteArrayOf(1), savedAt = 1L),
                media = listOf(sharedMedia, uniqueMedia),
                threadMediaKeys = listOf(sharedKey, uniqueKey),
                avatars = listOf(sharedAvatar),
                threadAvatarKeys = listOf(avatarKey),
                updatedAt = 1L,
            ),
        )
        repo.applyBatch(
            "34",
            "1002",
            "new-host",
            NativeOfflineArchiveDb.BatchWrite(
                threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("T2", "F1", 12, "new-host", byteArrayOf(2), savedAt = 2L),
                threadMediaKeys = listOf(sharedKey),
                avatars = listOf(sharedAvatar),
                threadAvatarKeys = listOf(avatarKey),
                updatedAt = 2L,
            ),
        )

        val accountDir = repo.archiveDir()
        val sharedFile = File(accountDir, sharedMedia.relPath)
        val uniqueFile = File(accountDir, uniqueMedia.relPath)
        val avatarFile = File(accountDir, sharedAvatar.relPath)
        assertTrue(sharedFile.isFile)
        assertTrue(uniqueFile.isFile)
        assertTrue(avatarFile.isFile)

        assertTrue(repo.deleteThread("34", "1001"))
        assertNull(repo.readPortableReaderArchive("34", "1001", "old-host"))
        assertNotNull(repo.readPortableReaderArchive("34", "1002", "new-host"))
        assertFalse("Unreferenced media file should be removed", uniqueFile.exists())
        assertTrue("Shared media file must remain for thread 1002", sharedFile.isFile)
        assertTrue("Shared avatar file must remain for thread 1002", avatarFile.isFile)

        assertTrue(repo.deleteThread("34", "1002"))
        assertFalse("Last-referenced media file should be removed", sharedFile.exists())
        assertFalse("Last-referenced avatar file should be removed", avatarFile.exists())
    }

    @Test
    fun expiredWriteCleanupDoesNotVisitCommittedBlobShards() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("archive-temp-cleanup")) { InMemoryArchiveDb() }
        val account = repo.archiveDir()
        val expiredAt = System.currentTimeMillis() - TimeUnit.MINUTES.toMillis(15)
        fun file(relative: String, expired: Boolean) = File(account, relative).apply {
            requireNotNull(parentFile).mkdirs()
            writeBytes(sampleJpeg)
            if (expired) assertTrue(setLastModified(expiredAt))
        }
        val stale = file("blobs/.write-staging/.tbhook-image-expired.tmp", expired = true)
        val fresh = file("blobs/.write-staging/.tbhook-image-fresh.tmp", expired = false)
        val legacy = file("blobs/images/aa/.tbhook-image-legacy.tmp", expired = true)
        val committed = file("blobs/images/aa/${"a".repeat(64)}.jpg", expired = true)

        repo.cleanupStaleTemps("34")

        assertFalse(stale.exists())
        assertTrue(fresh.isFile)
        assertTrue(legacy.isFile)
        assertArrayEquals(sampleJpeg, committed.readBytes())
    }

    @Test
    fun imageStreamUsesAccountStagingAndPublishesOnlyTheFinishedBlob() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("archive-temp-write")) { InMemoryArchiveDb() }
        val account = repo.archiveDir()
        val stage = File(account, "blobs/.write-staging")
        val key = "a".repeat(64)
        val blob = File(account, "blobs/images/aa/$key.jpg")
        val stream = object : ByteArrayInputStream(sampleJpeg) {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                assertTrue(stage.listFiles().orEmpty().singleOrNull()?.name?.endsWith(".tmp") == true)
                assertFalse(blob.exists())
                return super.read(buffer, offset, length)
            }
        }

        val result = requireNotNull(repo.storeImageFromStream("34", key, stream, false, Long.MAX_VALUE))

        assertEquals(blob, File(account, result.relPath))
        assertArrayEquals(sampleJpeg, blob.readBytes())
        assertTrue(stage.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun stagingOriginalKeepsCommittedPreviewReadableBeforeAndAfterCommit() {
        val db = InMemoryArchiveDb()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("archive-upgrade")) { db }
        val key = "d".repeat(64)
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        val originalJpeg = sampleJpeg.copyOf().apply { this[lastIndex] = 0x11 }

        val display = requireNotNull(
            repo.storeImageFromStream("34", key, ByteArrayInputStream(sampleJpeg), isOriginal = false, deadline),
        )
        repo.applyBatch(
            "34",
            "1001",
            "h",
            NativeOfflineArchiveDb.BatchWrite(
                threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("T", "F", 12, "h", byteArrayOf(1), savedAt = 1L),
                media = listOf(display),
                threadMediaKeys = listOf(key),
            ),
        )
        assertFalse(display.original)
        assertTrue(display.relPath.endsWith(".jpg"))
        val displayFile = requireNotNull(repo.readPortableReaderArchive("34", "1001", "h")).media.single().file

        val upgraded = requireNotNull(
            repo.storeImageFromStream("34", key, ByteArrayInputStream(originalJpeg), isOriginal = true, deadline),
        )
        val beforeCommit = requireNotNull(repo.readPortableReaderArchive("34", "1001", "h")).media.single()
        assertFalse(beforeCommit.original)
        assertArrayEquals(sampleJpeg, beforeCommit.file.readBytes())

        repo.commitMedia("34", "1001", "h", listOf(upgraded))
        val afterCommit = requireNotNull(repo.readPortableReaderArchive("34", "1001", "h")).media.single()
        assertTrue(afterCommit.original)
        assertEquals(key, afterCommit.key)
        assertEquals(displayFile, afterCommit.preview)
        assertArrayEquals(sampleJpeg, requireNotNull(afterCommit.preview).readBytes())
        assertArrayEquals(originalJpeg, afterCommit.file.readBytes())
        assertFalse(Files.isSameFile(displayFile.toPath(), afterCommit.file.toPath()))

        val revisited = requireNotNull(
            repo.storeImageFromStream("34", key, ByteArrayInputStream(samplePng), isOriginal = false, deadline),
        )
        repo.commitMedia("34", "1001", "h", listOf(revisited))
        val afterRevisit = requireNotNull(repo.readPortableReaderArchive("34", "1001", "h")).media.single()
        assertTrue(afterRevisit.original)
        assertEquals(afterCommit.file, afterRevisit.file)
        assertEquals(displayFile, afterRevisit.preview)
        assertArrayEquals(sampleJpeg, displayFile.readBytes())
        assertArrayEquals(originalJpeg, afterRevisit.file.readBytes())

        assertTrue(repo.deleteThread("34", "1001"))
        assertFalse(displayFile.exists())
        assertFalse(afterRevisit.file.exists())
    }

    @Test
    fun identicalViewedOriginalKeepsTwoStagesOverOneBlobEvenWhenPublicationIsRetried() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("archive-identical-original")) { InMemoryArchiveDb() }
        val key = "d".repeat(64)
        val account = "34"
        val thread = "1001"
        val host = "h"
        val image = sampleJpeg + ByteArray(20_000) { index -> index.toByte() }
        val display = requireNotNull(repo.storeImageFromStream(account, key, image.inputStream(), false, Long.MAX_VALUE))
        repo.applyBatch(account, thread, host, NativeOfflineArchiveDb.BatchWrite(
            threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("T", "F", 1, host, byteArrayOf(1), savedAt = 1L),
            media = listOf(display),
            threadMediaKeys = listOf(key),
        ))

        val staged = requireNotNull(repo.storeImageFromStream(account, key, image.inputStream(), true, Long.MAX_VALUE))
        val retried = requireNotNull(repo.storeImageFromStream(account, key, image.inputStream(), true, Long.MAX_VALUE))
        assertEquals(staged, retried)
        assertFalse(requireNotNull(repo.readPortableReaderArchive(account, thread, host)).media.single().original)
        repo.commitMedia(account, thread, host, listOf(retried))

        val saved = requireNotNull(repo.readPortableReaderArchive(account, thread, host)).media.single()
        val preview = requireNotNull(saved.preview)
        assertTrue(saved.original)
        assertEquals(display.relPath, retried.relPath)
        assertEquals(preview, saved.file)
        assertEquals(listOf(preview), File(repo.archiveDir(), "blobs/images").walkTopDown().filter(File::isFile).toList())
        assertArrayEquals(image, saved.file.readBytes())
        assertTrue(repo.deleteThread(account, thread))
        assertFalse(preview.exists())
        assertFalse(saved.file.exists())
    }

    @Test
    fun galleryOpensOnlyForAMatchingVisitImageAndCanRetryAFailedTransfer() {
        val repository = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val worker = Executors.newSingleThreadScheduledExecutor()
        val session = storageSession(repository, worker)
        val key = "d".repeat(64)
        val image = NativeOfflineTrialTargets.Image(key, "https://example.test/long.jpg", null, emptyList(), true, 7, 10)
        val post = NativeOfflineTrialTargets.EncodedPost(10, 1, 1, null, 0,
            NativeOfflineTrialExportPost(10, 1, 1, null, null, listOf(NativeOfflineTrialExportBlock.Image(key, "Long image"))),
            listOf(image), emptyList())
        val capture = NativeOfflineTrialTargets.ExtractedCapture(1, "Thread", "Forum", null, true, listOf(post), emptyList(), hotPage = null)
        val photo = NativeOfflineGalleryTransfer.Photo(1001, 10, setOf(key), 7)
        try {
            session.enqueueCapture(NativeOfflineTrialTargets.Capture(1, capture))
            fun transfer(offer: NativeOfflineGalleryTransfer.Photo, open: () -> InputStream?): Boolean {
                val result = CompletableFuture<Boolean>()
                assertTrue(session.enqueueGallery(offer, open, result::complete))
                return result.get(5, TimeUnit.SECONDS)
            }
            assertFalse(transfer(photo.copy(postId = 11)) { error("Unowned image opened") })
            assertFalse(transfer(photo) { null })
            assertFalse(transfer(photo.copy(threadId = 0, postId = 0, keys = setOf("e".repeat(64)))) { error("Unknown H5 image opened") })
            assertTrue(transfer(photo.copy(threadId = 0, postId = 0)) { sampleJpeg.inputStream() })
            val saved = requireNotNull(repository.readPortableReaderArchive("34", "1001", portableStamp)).media.single()
            assertFalse(saved.original)
            assertArrayEquals(sampleJpeg, requireNotNull(saved.gallery).readBytes())
        } finally {
            session.cancel()
            worker.shutdownNow()
        }
    }

    @Test
    fun galleryIsIndependentOfInlineAndExplicitOriginalAcrossRevisits() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("archive-gallery")) { InMemoryArchiveDb() }
        val key = "d".repeat(64)
        val account = "34"
        val host = portableStamp
        val galleryBytes = sampleJpeg + byteArrayOf(1, 2, 3)
        val originalBytes = sampleJpeg + byteArrayOf(1, 2, 4)
        val inline = requireNotNull(repo.storeImageFromStream(account, key, sampleJpeg.inputStream(), false, Long.MAX_VALUE))
        val body = NativeOfflinePortableArchive.encodePost(NativeOfflineTrialExportPost(
            10, 1, 1, null, null, listOf(NativeOfflineTrialExportBlock.Image(key, "Long image")),
        ))
        for (thread in listOf("1001", "1002")) {
            repo.applyBatch(account, thread, host, NativeOfflineArchiveDb.BatchWrite(
                threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("T", "F", 1, host, byteArrayOf(1), savedAt = 1L),
                posts = listOf(NativeOfflineArchiveDb.PostRecord(10, 1, 1, null, proto = byteArrayOf(1), portable = body)),
                media = listOf(inline), threadMediaKeys = listOf(key),
            ))
        }
        fun saved() = requireNotNull(repo.readPortableReaderArchive(account, "1001", host)).media.single()

        val gallery = requireNotNull(repo.storeGalleryFromStream(account, key, galleryBytes.inputStream(), Long.MAX_VALUE))
        assertNull(saved().gallery)
        repo.commitMedia(account, "1001", host, listOf(gallery))
        assertFalse(saved().original)
        assertNull(saved().beforeOriginal)
        assertArrayEquals(sampleJpeg, saved().inlineFile.readBytes())
        assertArrayEquals(galleryBytes, saved().fullFile.readBytes())
        val output = ByteArrayOutputStream()
        NativeOfflineThreadExporter.write(repo, account, "1001", host) { output }
        val entries = ZipInputStream(output.toByteArray().inputStream()).use { zip ->
            generateSequence { zip.nextEntry }.associate { it.name to zip.readBytes() }
        }
        val exportedImage = JSONObject(entries.getValue(NativeOfflineArchiveTransfer.MODEL_PATH).toString(Charsets.UTF_8))
            .getJSONArray("media").getJSONObject(0)
        val inlinePath = exportedImage.getString("inline")
        val galleryPath = exportedImage.getString("gallery")
        assertArrayEquals(sampleJpeg, entries.getValue(inlinePath))
        assertArrayEquals(galleryBytes, entries.getValue(galleryPath))
        val html = entries.getValue("index.html").toString(Charsets.UTF_8)
        assertTrue(html.contains("src=\"$inlinePath\""))
        assertTrue(html.contains("href=\"$galleryPath\""))

        val original = requireNotNull(repo.storeImageFromStream(account, key, originalBytes.inputStream(), true, Long.MAX_VALUE))
        repo.commitMedia(account, "1001", host, listOf(original))
        repo.commitMedia(account, "1001", host, listOf(inline))
        val combined = saved()
        assertTrue(combined.original)
        assertArrayEquals(sampleJpeg, combined.inlineFile.readBytes())
        assertArrayEquals(galleryBytes, requireNotNull(combined.beforeOriginal).readBytes())
        assertArrayEquals(originalBytes, combined.fullFile.readBytes())
        val files = listOf(combined.inlineFile, requireNotNull(combined.gallery), combined.fullFile)
        assertEquals(3, files.toSet().size)
        assertTrue(repo.deleteThread(account, "1001"))
        assertTrue(files.all(File::exists))
        assertTrue(repo.deleteThread(account, "1002"))
        assertTrue(files.none(File::exists))
    }

    @Test
    fun galleryAndInlineStagedBeforePublicationKeepBothFilesInEitherCommitOrder() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("archive-gallery-batch")) { InMemoryArchiveDb() }
        val account = "34"
        val thread = "1001"
        val host = "h"
        val fullBytes = sampleJpeg + byteArrayOf(1, 2, 3)
        val records = listOf("a".repeat(64), "b".repeat(64)).flatMapIndexed { index, key ->
            val inline = requireNotNull(repo.storeImageFromStream(account, key, sampleJpeg.inputStream(), false, Long.MAX_VALUE))
            val gallery = requireNotNull(repo.storeGalleryFromStream(account, key, fullBytes.inputStream(), Long.MAX_VALUE))
            if (index == 0) listOf(inline, gallery) else listOf(gallery, inline)
        }
        repo.applyBatch(account, thread, host, NativeOfflineArchiveDb.BatchWrite(
            threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("T", "F", 1, host, byteArrayOf(1), savedAt = 1L),
            media = records,
            threadMediaKeys = records.map { it.key }.distinct(),
        ))

        val saved = requireNotNull(repo.readPortableReaderArchive(account, thread, host)).media
        assertEquals(2, saved.size)
        for (image in saved) {
            assertArrayEquals(sampleJpeg, image.inlineFile.readBytes())
            assertArrayEquals(fullBytes, image.fullFile.readBytes())
            assertFalse(image.original)
        }
    }

    @Test
    fun inlineAndOriginalStagedBeforePublicationKeepBothFilesInEitherCommitOrder() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("archive-original-batch")) { InMemoryArchiveDb() }
        val account = "34"
        val thread = "1001"
        val host = "h"
        val originalBytes = sampleJpeg + byteArrayOf(3, 2, 1)
        val records = listOf("a".repeat(64), "b".repeat(64)).flatMapIndexed { index, key ->
            val inline = requireNotNull(repo.storeImageFromStream(account, key, sampleJpeg.inputStream(), false, Long.MAX_VALUE))
            val original = requireNotNull(repo.storeImageFromStream(account, key, originalBytes.inputStream(), true, Long.MAX_VALUE))
            assertArrayEquals(sampleJpeg, File(repo.archiveDir(), inline.relPath).readBytes())
            assertArrayEquals(originalBytes, File(repo.archiveDir(), original.relPath).readBytes())
            if (index == 0) listOf(inline, original) else listOf(original, inline)
        }
        repo.applyBatch(account, thread, host, NativeOfflineArchiveDb.BatchWrite(
            threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("T", "F", 1, host, byteArrayOf(1), savedAt = 1L),
            media = records,
            threadMediaKeys = records.map { it.key }.distinct(),
        ))

        val saved = requireNotNull(repo.readPortableReaderArchive(account, thread, host)).media
        assertEquals(2, saved.size)
        for (image in saved) {
            assertTrue(image.original)
            assertArrayEquals(sampleJpeg, requireNotNull(image.preview).readBytes())
            assertArrayEquals(sampleJpeg, image.inlineFile.readBytes())
            assertArrayEquals(originalBytes, image.fullFile.readBytes())
        }
        assertTrue(repo.deleteThread(account, thread))
        assertTrue(File(repo.archiveDir(), "blobs/images").walkTopDown().none(File::isFile))
    }

    @Test
    fun galleryOnlyCanGainAnInlinePreviewAndShareBytesWithTheOriginal() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("archive-gallery-first")) { InMemoryArchiveDb() }
        val key = "d".repeat(64)
        val account = "34"
        val thread = "1001"
        val host = "h"
        val fullBytes = sampleJpeg + byteArrayOf(3, 2, 1)
        val gallery = requireNotNull(repo.storeGalleryFromStream(account, key, fullBytes.inputStream(), Long.MAX_VALUE))
        repo.applyBatch(account, thread, host, NativeOfflineArchiveDb.BatchWrite(
            threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("T", "F", 1, host, byteArrayOf(1), savedAt = 1L),
            media = listOf(gallery), threadMediaKeys = listOf(key),
        ))
        val inline = requireNotNull(repo.storeImageFromStream(account, key, sampleJpeg.inputStream(), false, Long.MAX_VALUE))
        repo.commitMedia(account, thread, host, listOf(inline))
        val original = requireNotNull(repo.storeImageFromStream(account, key, fullBytes.inputStream(), true, Long.MAX_VALUE))
        repo.commitMedia(account, thread, host, listOf(original))

        val saved = requireNotNull(repo.readPortableReaderArchive(account, thread, host)).media.single()
        assertTrue(saved.original)
        assertEquals(saved.gallery, saved.fullFile)
        assertNull(saved.beforeOriginal)
        assertArrayEquals(sampleJpeg, saved.inlineFile.readBytes())
        assertEquals(setOf(saved.fullFile, saved.inlineFile),
            File(repo.archiveDir(), "blobs/images").walkTopDown().filter(File::isFile).toSet())
    }

    @Test
    fun recapturedDisplayDoesNotMasqueradeAsAMissingOriginal() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("archive-repair")) { InMemoryArchiveDb() }
        val key = "c".repeat(64)
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        val originalBytes = sampleJpeg + byteArrayOf(1, 2, 3)
        val original = requireNotNull(repo.storeImageFromStream("34", key, ByteArrayInputStream(originalBytes), isOriginal = true, deadline))
        repo.applyBatch("34", "1001", "h", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("T", "F", 1, "h", byteArrayOf(1), savedAt = 1L),
            media = listOf(original),
            threadMediaKeys = listOf(key),
        ))
        assertTrue(File(repo.archiveDir(), original.relPath).delete())

        val display = requireNotNull(repo.storeImageFromStream("34", key, ByteArrayInputStream(sampleJpeg), isOriginal = false, deadline))
        repo.commitMedia("34", "1001", "h", listOf(display))
        val fallback = requireNotNull(repo.readPortableReaderArchive("34", "1001", "h")).media.single()
        assertFalse(fallback.original)
        assertArrayEquals(sampleJpeg, fallback.file.readBytes())

        val repaired = requireNotNull(repo.storeImageFromStream("34", key, ByteArrayInputStream(originalBytes), isOriginal = true, deadline))
        repo.commitMedia("34", "1001", "h", listOf(repaired))
        val restored = requireNotNull(repo.readPortableReaderArchive("34", "1001", "h")).media.single()
        assertTrue(restored.original)
        assertEquals(fallback.file, restored.preview)
        assertArrayEquals(originalBytes, restored.file.readBytes())
    }

    @Test
    fun survivingPreviewIsReadableWithoutOriginalQualityAndMissingMediaIsExcluded() {
        val db = InMemoryArchiveDb()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("archive-preview-fallback")) { db }
        val previewKey = "a".repeat(64)
        val originalKey = "b".repeat(64)
        val missingKey = "c".repeat(64)
        val accountDir = repo.archiveDir().apply { mkdirs() }
        val preview = File(accountDir, "preview.jpg").apply { writeBytes(sampleJpeg) }
        val original = File(accountDir, "original.png").apply { writeBytes(samplePng) }
        repo.applyBatch(
            "34", "1001", "h",
            NativeOfflineArchiveDb.BatchWrite(
                threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("T", "F", 12, "h", byteArrayOf(1), savedAt = 1L),
                media = listOf(
                    NativeOfflineArchiveDb.MediaRecord(previewKey, "missing-original.png", true, "preview.jpg", 100L, preview.length()),
                    NativeOfflineArchiveDb.MediaRecord(originalKey, "original.png", true, "preview.jpg", original.length(), preview.length()),
                    NativeOfflineArchiveDb.MediaRecord(missingKey, "missing.png", true, "missing-preview.jpg", 100L, 100L),
                ),
                threadMediaKeys = listOf(previewKey, originalKey, missingKey),
            ),
        )

        val media = requireNotNull(repo.readPortableReaderArchive("34", "1001", "h")).media.associateBy { it.key }
        assertEquals(setOf(previewKey, originalKey), media.keys)
        assertEquals(preview.canonicalFile, media.getValue(previewKey).file.canonicalFile)
        assertFalse(media.getValue(previewKey).original)
        assertNull(media.getValue(previewKey).preview)
        assertEquals(original.canonicalFile, media.getValue(originalKey).file.canonicalFile)
        assertTrue(media.getValue(originalKey).original)
        assertEquals(preview.canonicalFile, media.getValue(originalKey).preview?.canonicalFile)
        val loaded = requireNotNull(repo.readPortableReaderArchive("34", "1001", "h")).media.associateBy { it.key }
        assertEquals(media.mapValues { it.value.file }, loaded.mapValues { it.value.file })
        assertFalse(loaded.getValue(previewKey).original)
        assertNull(loaded.getValue(previewKey).preview)
    }

    @Test
    fun repositoryMediaAndProjectedRepliesReachZipWithSavedSubfloorPrecedence() {
        val db = InMemoryArchiveDb()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder("archive-export-projection")) { db }
        val imageKey = "d".repeat(64)
        val missingImageKey = "e".repeat(64)
        val portrait = "saved_portrait"
        val avatarKey = requireNotNull(NativeOfflineTrialImageFiles.avatarKey(portrait))
        val accountDir = repo.archiveDir().apply { mkdirs() }
        val preview = File(accountDir, "surviving-preview.jpg").apply { writeBytes(sampleJpeg) }
        val avatar = File(accountDir, "avatar.png").apply { writeBytes(samplePng) }
        repo.applyBatch(
            "34", "1001", "h",
            NativeOfflineArchiveDb.BatchWrite(
                threadHeader = NativeOfflineArchiveDb.ThreadHeaderWrite("Export title", "Forum", 12, "h", byteArrayOf(1), savedAt = 1L),
                posts = listOf(NativeOfflineArchiveDb.PostRecord(10L, 1, 1, 1L, proto = byteArrayOf(10))),
                subfloorMetas = listOf(NativeOfflineArchiveDb.SubfloorMetaRecord(10L, byteArrayOf(2), 2L)),
                subposts = listOf(NativeOfflineArchiveDb.SubpostRecord(10L, 202L, 20, 22L, byteArrayOf(20))),
                media = listOf(NativeOfflineArchiveDb.MediaRecord(imageKey, "missing-original.jpg", true, preview.name, 100L, preview.length())),
                threadMediaKeys = listOf(imageKey),
                avatars = listOf(NativeOfflineArchiveDb.AvatarRecord(avatarKey, avatar.name, avatar.length())),
                threadAvatarKeys = listOf(avatarKey),
            ),
        )
        val saved = requireNotNull(repo.readPortableReaderArchive("34", "1001", "h"))
        val inline = listOf(
            NativeOfflineTrialExportPost(
                201L, 0, 10, 21L,
                NativeOfflineTrialExportAuthor(21L, "Inline author", listOf(avatarKey)),
                listOf(NativeOfflineTrialExportBlock.Text("Inline only"), NativeOfflineTrialExportBlock.Image(imageKey, "Inline image")),
            ),
            NativeOfflineTrialExportPost(202L, 0, 11, 22L, null, listOf(NativeOfflineTrialExportBlock.Text("Short preview"))),
            NativeOfflineTrialExportPost(
                203L, 0, 12, 23L,
                NativeOfflineTrialExportAuthor(23L, "Preview author", listOf(avatarKey)),
                listOf(NativeOfflineTrialExportBlock.Text("Retained preview content")),
            ),
        )
        val projectedPosts = listOf(
            NativeOfflineTrialExportPost(
                10L, 1, 1, 1L, null,
                listOf(NativeOfflineTrialExportBlock.Text("Parent"), NativeOfflineTrialExportBlock.Image(missingImageKey, "Missing")),
                subposts = inline,
            ),
        )
        val projectedSubposts = mapOf(
            10L to listOf(
                NativeOfflineTrialExportPost(
                    202L, 0, 20, 22L,
                    NativeOfflineTrialExportAuthor(22L, "Saved author", emptyList()),
                    listOf(NativeOfflineTrialExportBlock.Text("Complete saved reply")),
                ),
                NativeOfflineTrialExportPost(
                    203L, 0, 0, 23L,
                    NativeOfflineTrialExportAuthor(23L, "", emptyList()),
                    listOf(NativeOfflineTrialExportBlock.Missing),
                ),
                NativeOfflineTrialExportPost(204L, 0, 30, null, null, listOf(NativeOfflineTrialExportBlock.Text("Saved only"))),
            ),
        )

        val archive = NativeOfflineThreadExporter.projectPortable("34", NativeOfflineArchiveRepository.LoadedPortableThread(
            saved.thread, NativeOfflinePortableArchive.Content(projectedPosts, projectedSubposts, NativeOfflinePortableArchive.Coverage.COMPLETE),
            saved.media, saved.avatars))
        val children = archive.posts.single().subposts
        assertEquals(listOf("201", "202", "203", "204"), children.map { it.postId })
        assertEquals("Saved author", children[1].author?.nickname)
        assertEquals(listOf("Complete saved reply", "Short preview"), children[1].content.filterIsInstance<NativeOfflineThreadExportArchive.ContentBlock.Text>().map { it.value })
        assertEquals("Preview author", children[2].author?.nickname)
        assertEquals(12L, children[2].createdAt)
        assertEquals(listOf(NativeOfflineThreadExportArchive.ContentBlock.Text("Retained preview content")), children[2].content)
        assertEquals(avatar.canonicalFile, children[2].author?.avatar?.file?.canonicalFile)
        assertTrue(archive.posts.single().content.last() is NativeOfflineThreadExportArchive.ContentBlock.Missing)
        val output = ByteArrayOutputStream()
        NativeOfflineThreadExportArchive.write(archive, output, "34")
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(output.toByteArray()), Charsets.UTF_8).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes()
                zip.closeEntry()
            }
        }
        assertEquals(setOf("manifest.json", "index.html", "assets/images/$imageKey.jpg", "assets/avatars/$avatarKey.png"), entries.keys)
        assertArrayEquals(sampleJpeg, entries.getValue("assets/images/$imageKey.jpg"))
        assertArrayEquals(samplePng, entries.getValue("assets/avatars/$avatarKey.png"))
        val html = entries.getValue("index.html").toString(Charsets.UTF_8)
        assertTrue(html.contains("Inline only"))
        assertTrue(html.contains("Complete saved reply"))
        assertTrue("A distinct saved preview is retained alongside the expanded reply", html.contains("Short preview"))
        assertTrue(html.contains("Retained preview content"))
        assertTrue(html.contains("Saved only"))
        assertFalse(html.contains("src=\"https://"))
        assertFalse(html.contains("missing-original.jpg"))
    }

    @Test
    fun favoriteReadsNativeOriginalWithoutPriorRecordsAndCapturesSubfloorDuringSaving() {
        val root = temporary.newFolder()
        val db = InMemoryArchiveDb()
        val repo = NativeOfflineArchiveRepository(root) { db }
        val key = "d".repeat(64)
        val pageType = NativeOfflineTrialSubfloorTargets.Page::class.java
        val page = pageType.getDeclaredConstructor(String::class.java, String::class.java, Any::class.java)
            .newInstance("1001", "1001", Any())
        assertTrue(root.listFiles().orEmpty().isEmpty())
        val bytes = byteArrayOf(0x52, 0x49, 0x46, 0x46, 0, 0, 0, 0, 0x57, 0x45, 0x42, 0x50)
        val image = NativeOfflineTrialTargets.Image(key, "https://tiebapic.baidu.com/forum/display.jpg", "https://tiebapic.baidu.com/forum/original.jpg", emptyList(), false, postId = 1001)
        val parent = NativeOfflineTrialTargets.EncodedPost(1001, 1, 1, null, 0L,
            NativeOfflineTrialExportPost(1001, 1, 1, null, null, listOf(NativeOfflineTrialExportBlock.Image(key, ""))),
            listOf(image), emptyList())
        val child = NativeOfflineTrialSubfloorTargets.EncodedSubpost(
            2001, 2, null, byteArrayOf(), emptyList(), emptyList(),
            NativeOfflineTrialExportPost(2001, 0, 2, null, null, listOf(NativeOfflineTrialExportBlock.Text("Expanded while saving"))))
        val extracted = NativeOfflineTrialTargets.ExtractedCapture(1, "Thread", "Forum", 0, true, listOf(parent), emptyList(), null)
        val worker = Executors.newSingleThreadScheduledExecutor()
        var opens = 0
        val session = storageSession(repo, worker,
            openDownloadedOriginal = { requested, _ -> assertEquals(image.originalUrl, requested.originalUrl); opens++; bytes.inputStream() },
            extractSubfloor = { accepted ->
                assertSame(page, accepted)
                NativeOfflineTrialSubfloorTargets.ExtractedPage("1001", byteArrayOf(), listOf(child), emptyList(), emptyList())
            })
        try {
            session.enqueueCapture(NativeOfflineTrialTargets.Capture(1, extracted))
            session.enqueueSubfloor(page)
            val finished = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(finished::complete)
            val summary = finished.get(5, TimeUnit.SECONDS).getOrThrow()
            assertEquals(1, summary.subfloorCount)
            assertEquals(1, summary.originalCount)
            assertTrue(opens > 0)
            val state = repo.readThreadState("34", "1001", portableStamp)
            assertTrue(state.mediaStates.getValue(key).original)
            assertTrue(repo.hasMediaFile("34", state.mediaStates.getValue(key)))
        } finally {
            session.cancel()
            worker.shutdownNow()
        }
    }

    @Test
    fun evictedOriginalCacheKeepsDisplayPreviewWithoutClaimingAnOriginal() {
        val db = InMemoryArchiveDb()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { db }
        val originals = NativeOfflineViewedOriginals()
        val key = "e".repeat(64)
        assertTrue(originals.record(NativeOfflineViewedOriginals.Entry(key, "image/7", "b".repeat(32))))
        val bytes = byteArrayOf(0x52, 0x49, 0x46, 0x46, 0, 0, 0, 0, 0x57, 0x45, 0x42, 0x50)
        val image = NativeOfflineTrialTargets.Image(key, "https://tiebapic.baidu.com/forum/display.jpg", "https://tiebapic.baidu.com/forum/original.jpg", emptyList(), false)
        val post = NativeOfflineTrialTargets.EncodedPost(1001, 1, 1, null, 0L,
            NativeOfflineTrialExportPost(1001, 1, 1, null, null, listOf(NativeOfflineTrialExportBlock.Image(key, ""))), listOf(image), emptyList())
        val extracted = NativeOfflineTrialTargets.ExtractedCapture(1, "Thread", "Forum", 0, true, listOf(post), emptyList(), null)
        val worker = Executors.newSingleThreadScheduledExecutor()
        val session = storageSession(repo, worker, viewedOriginals = originals, openCachedOriginal = { _, _ -> null },
            openCachedPreview = { _, _ -> bytes.inputStream() })
        try {
            session.enqueueCapture(NativeOfflineTrialTargets.Capture(1, extracted))
            val finished = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(finished::complete)
            val summary = finished.get(5, TimeUnit.SECONDS).getOrThrow()
            assertEquals(1, summary.imageCount)
            assertEquals(0, summary.originalCount)
            assertFalse(repo.readThreadState("34", "1001", portableStamp).mediaStates.getValue(key).original)
        } finally {
            session.cancel()
            worker.shutdownNow()
        }
    }

    private fun checkCaptureOrder(
        db: InMemoryArchiveDb = InMemoryArchiveDb(),
        test: (NativeOfflineArchiveSession, ScheduledExecutorService, () -> NativeOfflineArchiveRepository.PortableReaderArchive) -> Unit,
    ) {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { db }
        val worker = Executors.newSingleThreadScheduledExecutor()
        val session = storageSession(repo, worker)
        try {
            test(session, worker) { requireNotNull(repo.readPortableReaderArchive("34", "1001", portableStamp)) }
        } finally {
            session.cancel()
            worker.shutdownNow()
        }
    }

    private fun beginRequest(
        capture: NativeOfflineTrialRequestCapture,
        mode: NativeOfflineTrialTargets.SortMode,
        onlyAuthor: Boolean = false,
        page: Int = 1,
        isExplicitPagination: Boolean = false,
    ): Any = Any().also { model ->
        requireNotNull(capture.begin(model, NativeOfflineTrialRequestCapture.Visit(1L, "1001"),
            NativeOfflineTrialReloadTargets.ReloadRequest(
                NativeOfflineTrialReloadTargets.Kind.FULL, "1001", null, mode, onlyAuthor, isExplicitPagination, page,
            )))
    }

    private fun publishPage(session: NativeOfflineArchiveSession, capture: NativeOfflineTrialRequestCapture, model: Any, vararg postIds: Long) {
        val ticket = requireNotNull(capture.complete(model, 0, accepted = true) { true })
        val request = ticket.request
        val sortType = when (request.sortMode) {
            NativeOfflineTrialTargets.SortMode.ASC -> NativeOfflineTrialTargets.SORT_TYPE_ASC
            NativeOfflineTrialTargets.SortMode.DESC -> NativeOfflineTrialTargets.SORT_TYPE_DESC
            NativeOfflineTrialTargets.SortMode.HOT -> NativeOfflineTrialTargets.SORT_TYPE_HOT
            else -> error("Unexpected test sort ${request.sortMode}")
        }
        val extracted = NativeOfflineTrialTargets.ExtractedCapture(
            1, "Thread", "Forum", sortType.takeUnless { request.onlyAuthor },
            request.pageNumber == 1 && !request.isExplicitPagination,
            postIds.map { postId ->
                NativeOfflineTrialTargets.EncodedPost(postId, postId.toInt(), 1, 1L, 0L,
                    NativeOfflineTrialExportPost(postId, postId.toInt(), 1, 1L, null, emptyList()), emptyList(), emptyList())
            },
            emptyList(),
            HotPage(request.onlyAuthor, request.pageNumber, postIds.withIndex().associate { (index, id) -> id to index + 1 })
                .takeIf { request.sortMode == NativeOfflineTrialTargets.SortMode.HOT },
        )
        session.enqueueCapture(NativeOfflineTrialTargets.Capture(1, extracted), ticket)
    }

    @Test fun favoriteSeedPersistsSelectedHotOrderWithoutARequestTicket() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val worker = Executors.newSingleThreadScheduledExecutor()
        val session = storageSession(repo, worker)
        val post = NativeOfflineTrialTargets.EncodedPost(20L, 2, 1, 1L, 0L,
            NativeOfflineTrialExportPost(20L, 2, 1, 1L, null, emptyList()), emptyList(), emptyList())
        val seed = NativeOfflineTrialTargets.ExtractedCapture(1, "Thread", "Forum", 2, true, listOf(post), emptyList(),
            HotPage(false, 1, mapOf(20L to 1)))
        try {
            session.enqueueCapture(NativeOfflineTrialTargets.Capture(1, seed), seedOrdering = true)
            worker.submit { flushSession(session) }.get(10, TimeUnit.SECONDS)
            val saved = requireNotNull(repo.readPortableThread("34", "1001", portableStamp))
            assertEquals(2, saved.thread.defaultSortType)
            assertEquals(listOf(NativeOfflineTrialTargets.HotOrder(false, 20L, 1, 1)), saved.hotOrders)
        } finally { session.cancel(); worker.shutdownNow() }
    }

    @Test fun favoriteSeedDoesNotFabricateHotOrderWhenServerDoesNotSupportHotSort() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val worker = Executors.newSingleThreadScheduledExecutor()
        val post = NativeOfflineTrialTargets.EncodedPost(20L, 2, 1, 1L, 0L,
            NativeOfflineTrialExportPost(20L, 2, 1, 1L, null, emptyList()), emptyList(), emptyList())
        val cachedPost = NativeOfflineTrialCachedPost::class.java.declaredConstructors.single { it.parameterCount == 9 }
            .apply { isAccessible = true }.newInstance(20L, 1001L, 2, 1, null, emptyList<Any>(), emptyList<Any>(), null, null)
            as NativeOfflineTrialCachedPost
        val session = storageSession(repo, worker, encodeCachedPost = { NativeOfflineTrialTargets.EncodedReply(post, null) })
        val seed = NativeOfflineTrialTargets.ExtractedCapture(
            stage = 1,
            title = "Thread",
            forumName = "Forum",
            defaultSortType = NativeOfflineTrialTargets.SORT_TYPE_ASC,
            hasFirstFloor = true,
            posts = listOf(post),
            users = emptyList(),
            hotPage = null,
            hotSortSupported = false,
        )
        val selectedHot = NativeOfflineTrialTargets.RequestContext(NativeOfflineTrialTargets.SortMode.HOT, onlyAuthor = false)
        try {
            session.enqueueCapture(
                NativeOfflineTrialTargets.Capture(1, seed, selectedHot),
                cachedPosts = listOf(cachedPost),
                seedOrdering = true,
            )
            worker.submit { flushSession(session) }.get(10, TimeUnit.SECONDS)
            val saved = requireNotNull(repo.readPortableThread("34", "1001", portableStamp))
            assertEquals(NativeOfflineTrialTargets.SORT_TYPE_ASC, saved.thread.defaultSortType)
            assertTrue(saved.hotOrders.isEmpty())
        } finally { session.cancel(); worker.shutdownNow() }
    }

    @Test fun currentDocumentsWithMissingOptionalFieldsKeepTheirHealthyContent() {
        val reader = NativeOfflinePortableArchive.ContentReader()
        reader.add(10, 1, 2, null, """{"v":1,"id":10,"extra":true,"content":[["text","saved","new-type",5],["text"]]}""")
        val content = requireNotNull(reader.result { emptyMap() })
        assertEquals(10L, content.posts.single().postId)
        assertEquals(listOf(NativeOfflineTrialExportBlock.Text("saved"), NativeOfflineTrialExportBlock.Text("")), content.posts.single().content)
        assertEquals(NativeOfflinePortableArchive.Coverage.COMPLETE, content.coverage)
    }

    private fun storageSession(
        repository: NativeOfflineArchiveRepository,
        worker: ScheduledExecutorService,
        openCachedPreview: ((String, Long) -> InputStream?)? = null,
        nanoTime: () -> Long = System::nanoTime,
        openCachedLegacyAvatar: ((String, Int, Long) -> InputStream?)? = null,
        viewedOriginals: NativeOfflineViewedOriginals = NativeOfflineViewedOriginals(),
        openCachedOriginal: ((NativeOfflineViewedOriginals.Entry, Long?) -> InputStream?)? = null,
        openDownloadedOriginal: ((NativeOfflineTrialTargets.Image, Long) -> InputStream?)? = null,
        extractSubfloor: ((NativeOfflineTrialSubfloorTargets.Page) -> NativeOfflineTrialSubfloorTargets.ExtractedPage)? = null,
        storeAvatarFromUrl: (String, String, String, Long, Long) -> NativeOfflineArchiveDb.AvatarRecord? =
            repository::storeAvatarFromUrl,
        isCurrent: () -> Boolean = { true },
        openCachedLegacyImage: ((String, Int, Long) -> InputStream?)? = null,
        encodeCachedPost: ((NativeOfflineTrialCachedPost) -> NativeOfflineTrialTargets.EncodedReply)? = null,
    ): NativeOfflineArchiveSession {
        val unsafeField = Unsafe::class.java.getDeclaredField("theUnsafe").apply { isAccessible = true }
        val unsafe = unsafeField.get(null) as Unsafe
        val targets = unsafe.allocateInstance(NativeOfflineTrialTargets::class.java) as NativeOfflineTrialTargets
        val protocol = NativeOfflineTrialTargets::class.java.getDeclaredField("protocol").apply { isAccessible = true }
        protocol.set(targets, unsafe.allocateInstance(protocol.type))
        return NativeOfflineArchiveSession(
            repository, targets, null, null, temporary.newFolder(), viewedOriginals,
            "34", "1001", worker, isCurrent,
            extractCapture = { capture, _ -> capture.response as NativeOfflineTrialTargets.ExtractedCapture },
            openCachedPreview = openCachedPreview,
            nanoTime = nanoTime,
            openCachedLegacyAvatar = openCachedLegacyAvatar,
            storeAvatarFromUrl = storeAvatarFromUrl,
            openCachedOriginal = openCachedOriginal,
            extractSubfloor = extractSubfloor,
            openDownloadedOriginal = openDownloadedOriginal,
            openCachedLegacyImage = openCachedLegacyImage,
            encodeCachedPost = encodeCachedPost ?: targets::encodeCachedPost,
        )
    }

    private fun portableHeader(title: String = "Thread") =
        NativeOfflineArchiveDb.ThreadHeaderWrite(title, "Forum", 0, portableStamp, byteArrayOf(), savedAt = 1L)

    private fun portablePost(id: Long, floor: Int, time: Int, body: String = "body-$id", author: Long = 1L) =
        NativeOfflineArchiveDb.PostRecord(id, floor, time, author, proto = byteArrayOf(), portable = NativeOfflinePortableArchive.encodePost(
            NativeOfflineTrialExportPost(id, floor, time, author, null, listOf(NativeOfflineTrialExportBlock.Text(body))),
        ))

    @Suppress("UNCHECKED_CAST")
    private fun stageSession(
        session: NativeOfflineArchiveSession,
        posts: List<NativeOfflineArchiveDb.PostRecord> = emptyList(),
        hotOrders: List<NativeOfflineTrialTargets.HotOrder> = emptyList(),
        header: NativeOfflineArchiveDb.ThreadHeaderWrite? = null,
        defaultSortType: Int? = null,
    ) {
        val type = NativeOfflineArchiveSession::class.java
        val pendingPosts = type.getDeclaredField("pendingPosts").apply { isAccessible = true }
            .get(session) as MutableMap<Long, NativeOfflineArchiveDb.PostRecord>
        posts.forEach { pendingPosts[it.postId] = it }
        val pendingPages = type.getDeclaredField("pendingHotPages").apply { isAccessible = true }
            .get(session) as MutableList<HotPageWrite>
        pendingPages.addAll(hotOrders.asHotPages())
        if (defaultSortType != null) {
            type.getDeclaredField("pendingDefaultSortType").apply { isAccessible = true }.set(session, defaultSortType)
        }
        if (header != null) {
            type.getDeclaredField("pendingHeader").apply { isAccessible = true }.set(session, header)
            type.getDeclaredField("hasHeader").apply { isAccessible = true }.setBoolean(session, true)
        }
    }

    private fun flushSession(session: NativeOfflineArchiveSession) {
        NativeOfflineArchiveSession::class.java.getDeclaredMethod("flushNow").apply { isAccessible = true }.invoke(session)
    }

    private class InMemoryArchiveDb : NativeOfflineArchiveDb {
        var beforeApply: ((NativeOfflineArchiveDb.BatchWrite) -> Unit)? = null
        var beforeReadAvatar: ((String) -> Unit)? = null
        var lastBatch: NativeOfflineArchiveDb.BatchWrite? = null
        var allowThreadListing = true
        var allowNativeThreadRead = true
        private var nextGenerationId = 0L
        private fun key(thread: NativeOfflineArchiveDb.ThreadKey): String = "${thread.threadId}\u0000${thread.hostStamp}"
        private fun threadId(key: String): String = key.substringBefore('\u0000')
        private fun hostStamp(key: String): String = key.substringAfter('\u0000')
        private val threads = LinkedHashMap<String, NativeOfflineArchiveDb.ThreadRecord>()
        private val nativeHeaders = HashMap<String, ByteArray>()
        private val posts = HashMap<String, LinkedHashMap<Long, NativeOfflineArchiveDb.PostRecord>>()
        private val subfloorHotOrders = HashMap<String, LinkedHashMap<Pair<Long, Long>, NativeOfflineArchiveDb.SubfloorHotOrder>>()
        private val hotOrders = HashMap<String, LinkedHashMap<Pair<Boolean, Long>, NativeOfflineTrialTargets.HotOrder>>()
        private val subfloorMetas = HashMap<String, HashMap<Long, NativeOfflineArchiveDb.SubfloorMetaRecord>>()
        private val subposts = HashMap<String, HashMap<Long, LinkedHashMap<Long, NativeOfflineArchiveDb.SubpostRecord>>>()
        private val users = HashMap<Pair<String, Long>, ByteArray>()
        private val readableUsers = HashMap<Pair<String, Long>, String>()
        private val threadUsers = HashMap<String, LinkedHashSet<Long>>()
        private val media = HashMap<String, NativeOfflineArchiveDb.MediaRecord>()
        private val threadMedia = HashMap<String, LinkedHashSet<String>>()
        private val avatars = HashMap<String, NativeOfflineArchiveDb.AvatarRecord>()
        private val threadAvatars = HashMap<String, LinkedHashSet<String>>()

        override fun listThreads(): List<NativeOfflineArchiveDb.ThreadSummary> {
            check(allowThreadListing) { "Unexpected account-wide thread listing" }
            return threads.values.sortedWith(compareByDescending<NativeOfflineArchiveDb.ThreadRecord> { it.updatedAt }.thenByDescending { it.threadId })
                .map { t ->
                    val thread = threadKey(t.threadId, t.hostStamp)
                    val ms = threadMedia[thread].orEmpty().mapNotNull { media[it] }
                    val counts = saveCounts(thread, ms)
                    NativeOfflineArchiveDb.ThreadSummary(
                        threadId = t.threadId,
                        title = t.title,
                        forumName = t.forumName,
                        hostStamp = t.hostStamp,
                        defaultSortType = t.defaultSortType,
                        savedAt = t.savedAt,
                        updatedAt = t.updatedAt,
                        replyCount = counts.replyCount,
                        subfloorCount = counts.subfloorCount,
                        mediaCount = counts.mediaCount,
                        originalCount = counts.originalCount,
                        mediaBytes = ms.sumOf { it.byteSize + it.previewByteSize },
                        hasHotOrder = hotOrders[threadKey(t.threadId, t.hostStamp)]?.values.orEmpty().any {
                            !it.onlyAuthor && posts[threadKey(t.threadId, t.hostStamp)]?.get(it.postId)?.floor != 1
                        },
                        portableCoverage = readPortableCoverage(t.generationId),
                    )
                }
        }

        override fun readSaveCounts(key: NativeOfflineArchiveDb.ThreadKey): NativeOfflineArchiveDb.SaveCounts? {
            val thread = key(key)
            if (thread !in threads) return null
            return saveCounts(thread, threadMedia[thread].orEmpty().mapNotNull { media[it] })
        }

        private fun saveCounts(thread: String, records: List<NativeOfflineArchiveDb.MediaRecord>) = NativeOfflineArchiveDb.SaveCounts(
            replyCount = posts[thread]?.values?.count { it.floor != 1 } ?: 0,
            subfloorCount = subposts[thread]?.count { it.value.isNotEmpty() } ?: 0,
            mediaCount = records.size,
            originalCount = records.count { it.original },
            subreplyCount = subposts[thread]?.values?.sumOf { it.size } ?: 0,
        )

        override fun readThread(key: NativeOfflineArchiveDb.ThreadKey): NativeOfflineArchiveDb.ThreadRecord? = threads[key(key)]

        override fun findGenerationId(key: NativeOfflineArchiveDb.ThreadKey): Long? = readThread(key)?.generationId

        private fun threadKeyFor(generationId: Long): NativeOfflineArchiveDb.ThreadKey =
            threads.values.single { it.generationId == generationId }.let { NativeOfflineArchiveDb.ThreadKey(it.threadId, it.hostStamp) }

        override fun readPostOrder(generationId: Long, includeMissingParents: Boolean): List<NativeOfflineTrialTargets.PostOrderHint> {
            val key = threadKeyFor(generationId)
            val order = readPosts(key).map { row ->
                NativeOfflineTrialTargets.PostOrderHint(row.postId, row.floor, row.createdAt, row.authorId)
            }
            if (!includeMissingParents) return order
            val missingParents = subposts[this.key(key)].orEmpty().keys - order.mapTo(HashSet()) { it.postId }
            return order + missingParents.map { NativeOfflineTrialTargets.PostOrderHint(it, 0, 0, null) }
        }

        override fun readThreadState(key: NativeOfflineArchiveDb.ThreadKey, includePostMetadata: Boolean): NativeOfflineArchiveDb.ThreadState =
            NativeOfflineArchiveDb.ThreadState(
                hasHeader = key(key) in threads,
                posts = posts[key(key)]?.mapValues {
                    NativeOfflineArchiveDb.KnownPostState(
                        floor = it.value.floor,
                        authorId = it.value.authorId,
                        agreeNum = it.value.agreeNum,
                    )
                }.orEmpty().takeIf { includePostMetadata }.orEmpty(),
                mediaStates = threadMedia[key(key)].orEmpty().mapNotNull { mediaKey -> media[mediaKey]?.let { mediaKey to it } }.toMap(),
                avatars = readThreadAvatars(key),
            )

        override fun readHotOrders(key: NativeOfflineArchiveDb.ThreadKey): List<NativeOfflineTrialTargets.HotOrder> =
            hotOrders[key(key)]?.values.orEmpty().toList()

        override fun readSubfloorHotOrders(key: NativeOfflineArchiveDb.ThreadKey, parentIds: Set<Long>?) =
            subfloorHotOrders[key(key)]?.values.orEmpty().filter { parentIds == null || it.parentId in parentIds }

        fun readPosts(key: NativeOfflineArchiveDb.ThreadKey): List<NativeOfflineArchiveDb.PostRecord> =
            posts[key(key)]?.values.orEmpty().sortedWith(
                compareBy<NativeOfflineArchiveDb.PostRecord>(
                    { when { it.floor == 1 -> 0; it.floor > 1 -> 1; else -> 2 } },
                    { if (it.floor > 0) it.floor else Int.MAX_VALUE },
                    { if (it.createdAt > 0) it.createdAt else Int.MAX_VALUE },
                    { it.postId },
                ),
            )

        override fun readStoredPost(generationId: Long, postId: Long, parentId: Long?): String? {
            val storageKey = key(threadKeyFor(generationId))
            return if (parentId == null) posts[storageKey]?.get(postId)?.portable else subposts[storageKey]?.get(parentId)?.get(postId)?.portable
        }

        override fun readSubpostIds(generationId: Long, parentId: Long, ids: Collection<Long>): Set<Long> =
            ids.filterTo(HashSet()) { it in subposts[key(threadKeyFor(generationId))]?.get(parentId).orEmpty() }

        override fun readPortableAuthors(hostStamp: String, userIds: Set<Long>): Map<Long, NativeOfflineTrialExportAuthor> =
            userIds.mapNotNull { id -> readableUsers[hostStamp to id]?.let { NativeOfflinePortableArchive.decodeAuthor(it, id) } }
                .associateBy { it.userId }
        override fun readLinkedUserIds(generationId: Long, userIds: List<Long>): Set<Long> =
            userIds.filterTo(HashSet()) { it in threadUsers[key(threadKeyFor(generationId))].orEmpty() }
        override fun readLinkedMediaKeys(generationId: Long, keys: List<String>): Set<String> =
            keys.filterTo(HashSet()) { it in threadMedia[key(threadKeyFor(generationId))].orEmpty() }
        override fun readLinkedAvatarKeys(generationId: Long, keys: List<String>): Set<String> =
            keys.filterTo(HashSet()) { it in threadAvatars[key(threadKeyFor(generationId))].orEmpty() }

        override fun readPortableSubfloor(
            key: NativeOfflineArchiveDb.ThreadKey, parentId: Long, order: NativeOfflineArchiveDb.SubfloorOrder, offset: Int, limit: Int,
        ): NativeOfflinePortableArchive.Content? {
            val parent = posts[key(key)]?.get(parentId)
            val reader = portableRows(key, listOfNotNull(parent), emptyList())
            val children = readSubposts(key, parentId)
            val ranks = readSubfloorHotOrders(key).filter { it.current && it.parentId == parentId }.associateBy { it.postId }
            val ordered = when (order) {
                NativeOfflineArchiveDb.SubfloorOrder.HOT -> children.sortedWith(compareBy(
                    { ranks[it.subpostId] == null }, { ranks[it.subpostId]?.page ?: Int.MAX_VALUE },
                    { ranks[it.subpostId]?.position ?: Int.MAX_VALUE }, { if (it.createdAt > 0) it.createdAt else Int.MAX_VALUE }, { it.subpostId }))
                NativeOfflineArchiveDb.SubfloorOrder.EARLIEST -> children
            }
            ordered.drop(offset).take(limit).forEach { child ->
                reader.add(child.subpostId, 0, child.createdAt, child.authorId, child.portable, parentId)
            }
            return reader.result(NativeOfflinePortableArchive.Coverage.COMPLETE) { emptyMap() }
        }

        override fun readPortableCoverage(generationId: Long): NativeOfflinePortableArchive.Coverage {
            val key = threadKeyFor(generationId)
            val rows = readPosts(key)
            val projected = rows.map { it.portable } + subposts[this.key(key)].orEmpty().values.flatMap { children ->
                children.values.map { it.portable }
            }
            return NativeOfflinePortableArchive.Coverage.fromPresence(projected.any { it != null }, rows.isEmpty() || projected.any { it == null })
        }

        override fun readPortableContent(key: NativeOfflineArchiveDb.ThreadKey): NativeOfflinePortableArchive.Content? =
            portableRows(key, readPosts(key), subposts[this.key(key)].orEmpty().keys).result { emptyMap() }

        override fun readPortablePage(
            generationId: Long, hostStamp: String, postIds: List<Long>, coverage: NativeOfflinePortableArchive.Coverage,
        ): NativeOfflinePortableArchive.Content? {
            val key = threadKeyFor(generationId)
            check(key.hostStamp == hostStamp)
            val canonical = hostStamp == NativeOfflinePortableArchive.STORAGE_KEY
            val reader = portableRows(key, postIds.mapNotNull { posts[this.key(key)]?.get(it) }, if (canonical) emptyList() else postIds)
            if (canonical) postIds.forEach(reader::addAbsentParent)
            return reader.result(coverage) { emptyMap() }
        }

        private fun portableRows(
            key: NativeOfflineArchiveDb.ThreadKey, rows: List<NativeOfflineArchiveDb.PostRecord>, parentIds: Iterable<Long>,
        ): NativeOfflinePortableArchive.ContentReader {
            val reader = NativeOfflinePortableArchive.ContentReader()
            rows.forEach { post -> reader.add(post.postId, post.floor, post.createdAt, post.authorId, post.portable) }
            parentIds.forEach { parent ->
                readSubposts(key, parent).forEach { child ->
                    reader.add(child.subpostId, 0, child.createdAt, child.authorId, child.portable, parent)
                }
            }
            return reader
        }

        fun readSubposts(key: NativeOfflineArchiveDb.ThreadKey, parentPostId: Long): List<NativeOfflineArchiveDb.SubpostRecord> =
            subposts[key(key)]?.get(parentPostId)?.values.orEmpty().sortedWith(
                compareBy<NativeOfflineArchiveDb.SubpostRecord>(
                    { if (it.createdAt > 0) it.createdAt else Int.MAX_VALUE },
                    { it.subpostId },
                ),
            )

        override fun readSubfloorCounts(key: NativeOfflineArchiveDb.ThreadKey): Map<Long, Int> =
            subposts[key(key)].orEmpty().mapValues { it.value.size }.filterValues { it > 0 }

        override fun readMedia(key: String): NativeOfflineArchiveDb.MediaRecord? = media[key]

        override fun readThreadMedia(key: NativeOfflineArchiveDb.ThreadKey): List<NativeOfflineArchiveDb.MediaRecord> =
            threadMedia[key(key)].orEmpty().mapNotNull { media[it] }

        override fun readAvatar(key: String): NativeOfflineArchiveDb.AvatarRecord? {
            beforeReadAvatar?.invoke(key)
            return avatars[key]
        }

        override fun readThreadAvatars(key: NativeOfflineArchiveDb.ThreadKey): List<NativeOfflineArchiveDb.AvatarRecord> =
            threadAvatars[key(key)].orEmpty().mapNotNull { avatars[it] }

        override fun applyBatch(key: NativeOfflineArchiveDb.ThreadKey, batch: NativeOfflineArchiveDb.BatchWrite) {
            beforeApply?.invoke(batch)
            lastBatch = batch
            val threadKey = key(key)
            val threadId = key.threadId
            batch.threadHeader?.let { h ->
                val existing = threads[threadKey]
                threads[threadKey] = NativeOfflineArchiveDb.ThreadRecord(
                    generationId = existing?.generationId ?: ++nextGenerationId,
                    threadId = threadId,
                    title = h.title.ifEmpty { existing?.title.orEmpty() },
                    forumName = h.forumName.ifEmpty { existing?.forumName.orEmpty() },
                    stage = h.stage,
                    hostStamp = h.hostStamp,
                    defaultSortType = batch.defaultSortType ?: h.defaultSortType ?: existing?.defaultSortType ?: 0,
                    savedAt = existing?.savedAt ?: h.savedAt,
                    updatedAt = batch.updatedAt,
                    firstSaveInfo = batch.firstSaveInfo ?: existing?.firstSaveInfo,
                    lastSaveInfo = batch.lastSaveInfo ?: existing?.lastSaveInfo,
                )
                nativeHeaders[threadKey] = h.headerProto
            }
            batch.users.forEach {
                users[key.hostStamp to it.userId] = it.proto
                it.portable?.let { json -> readableUsers[key.hostStamp to it.userId] = json }
            }
            batch.media.forEach { incoming -> media[incoming.key] = media[incoming.key]?.mergedWith(incoming) ?: incoming }
            batch.avatars.forEach { avatars[it.key] = it }
            if (threadKey !in threads) return
            val postMap = posts.getOrPut(threadKey) { LinkedHashMap() }
            batch.posts.forEach { incoming ->
                val existing = postMap[incoming.postId]
                if (existing == null) {
                    postMap[incoming.postId] = incoming
                } else {
                    val replaceMetadata = AndroidSqliteArchiveDb.shouldReplacePostMetadata(existing.floor, incoming.floor)
                    postMap[incoming.postId] = NativeOfflineArchiveDb.PostRecord(
                        postId = existing.postId,
                        floor = if (replaceMetadata) incoming.floor else existing.floor,
                        createdAt = if (replaceMetadata && incoming.createdAt > 0) incoming.createdAt else existing.createdAt,
                        authorId = if (replaceMetadata) (incoming.authorId ?: existing.authorId) else (existing.authorId ?: incoming.authorId),
                        agreeNum = maxOf(existing.agreeNum, incoming.agreeNum),
                        proto = incoming.proto,
                        portable = incoming.portable ?: existing.portable,
                    )
                }
            }
            val orderMap = hotOrders.getOrPut(threadKey) { LinkedHashMap() }
            batch.hotPages.forEach { page ->
                orderMap.replaceAll { _, order ->
                    if (order.onlyAuthor == page.onlyAuthor && (page.replacesRanking || order.page == page.page && order.postId !in page.positions)) {
                        order.copy(current = false)
                    } else order
                }
                page.positions.forEach { (postId, position) ->
                    require(postId in postMap && position > 0)
                    orderMap[page.onlyAuthor to postId] = NativeOfflineTrialTargets.HotOrder(page.onlyAuthor, postId, page.page, position)
                }
            }
            val metaMap = subfloorMetas.getOrPut(threadKey) { HashMap() }
            batch.subfloorMetas.forEach { metaMap[it.parentPostId] = it }
            val subMap = subposts.getOrPut(threadKey) { HashMap() }
            batch.subposts.forEach { sub ->
                val parent = subMap.getOrPut(sub.parentPostId) { LinkedHashMap() }
                val existing = parent[sub.subpostId]
                parent[sub.subpostId] = sub.copy(
                    createdAt = sub.createdAt.takeIf { it > 0 } ?: existing?.createdAt ?: 0,
                    authorId = sub.authorId ?: existing?.authorId,
                )
            }
            val subOrder = subfloorHotOrders.getOrPut(threadKey) { LinkedHashMap() }
            batch.subfloorHotPages.forEach { page ->
                subOrder.replaceAll { _, rank ->
                    if (rank.parentId == page.parentId && (page.replacesRanking || rank.page == page.page)) rank.copy(current = false) else rank
                }
                page.positions.forEach { (postId, position) ->
                    require(subMap[page.parentId]?.containsKey(postId) == true && position > 0)
                    subOrder[page.parentId to postId] = NativeOfflineArchiveDb.SubfloorHotOrder(page.parentId, postId, page.page, position)
                }
            }
            threadMedia.getOrPut(threadKey) { LinkedHashSet() }.addAll(batch.threadMediaKeys)
            threadAvatars.getOrPut(threadKey) { LinkedHashSet() }.addAll(batch.threadAvatarKeys)
            val linkedUsers = threadUsers.getOrPut(threadKey) { LinkedHashSet() }
            linkedUsers.addAll(batch.threadUserIds)
            batch.users.forEach { linkedUsers += it.userId }
            if (batch.threadHeader == null || batch.firstSaveInfo != null || batch.lastSaveInfo != null) {
                threads[threadKey] = threads.getValue(threadKey).copy(
                    defaultSortType = batch.defaultSortType ?: threads.getValue(threadKey).defaultSortType,
                    updatedAt = batch.updatedAt,
                    firstSaveInfo = batch.firstSaveInfo ?: threads.getValue(threadKey).firstSaveInfo,
                    lastSaveInfo = batch.lastSaveInfo ?: threads.getValue(threadKey).lastSaveInfo,
                )
            }
        }

        override fun deleteThread(threadId: String): NativeOfflineArchiveDb.DeleteResult {
            val keys = threads.keys.filter { this.threadId(it) == threadId }
            val removed = keys.isNotEmpty()
            keys.forEach {
                threads.remove(it)
                nativeHeaders.remove(it)
                posts.remove(it)
                hotOrders.remove(it)
                subfloorHotOrders.remove(it)
                subfloorMetas.remove(it)
                subposts.remove(it)
                threadUsers.remove(it)
                threadMedia.remove(it)
                threadAvatars.remove(it)
            }
            return collectOrphans(removed)
        }

        override fun deleteAllThreads(): NativeOfflineArchiveDb.DeleteResult {
            val removed = threads.isNotEmpty()
            threads.clear()
            nativeHeaders.clear()
            posts.clear()
            hotOrders.clear()
            subfloorHotOrders.clear()
            subfloorMetas.clear()
            subposts.clear()
            threadUsers.clear()
            threadMedia.clear()
            threadAvatars.clear()
            return collectOrphans(removed)
        }

        private fun collectOrphans(deleted: Boolean): NativeOfflineArchiveDb.DeleteResult {
            val referencedUsers = LinkedHashSet<Pair<String, Long>>()
            posts.forEach { (threadKey, map) ->
                map.values.mapNotNullTo(referencedUsers) { post -> post.authorId?.let { hostStamp(threadKey) to it } }
            }
            subposts.forEach { (threadKey, map) ->
                map.values.forEach { subs ->
                    subs.values.mapNotNullTo(referencedUsers) { subpost -> subpost.authorId?.let { hostStamp(threadKey) to it } }
                }
            }
            threadUsers.forEach { (threadKey, ids) -> ids.mapTo(referencedUsers) { hostStamp(threadKey) to it } }
            users.keys.removeAll { it !in referencedUsers }
            readableUsers.keys.removeAll { it !in referencedUsers }
            val referencedMedia = threadMedia.values.flatten().toSet()
            val orphanMedia = ArrayList<String>()
            media.keys.filter { it !in referencedMedia }.forEach { key ->
                val rec = media.remove(key) ?: return@forEach
                orphanMedia += rec.relPath
                rec.galleryRelPath?.takeUnless { it == rec.relPath || it == rec.previewRelPath }?.let(orphanMedia::add)
                rec.previewRelPath?.let { orphanMedia += it }
            }
            val referencedAvatars = threadAvatars.values.flatten().toSet()
            val orphanAvatars = ArrayList<String>()
            avatars.keys.filter { it !in referencedAvatars }.forEach { key ->
                val rec = avatars.remove(key) ?: return@forEach
                orphanAvatars += rec.relPath
            }
            return NativeOfflineArchiveDb.DeleteResult(deleted, orphanMedia, orphanAvatars)
        }

        override fun close() = Unit

        private fun threadKey(threadId: String, hostStamp: String): String = "$threadId\u0000$hostStamp"
    }
}
