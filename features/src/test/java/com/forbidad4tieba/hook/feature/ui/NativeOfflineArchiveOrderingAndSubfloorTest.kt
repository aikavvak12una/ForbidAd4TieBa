package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.feature.ui.NativeOfflineArchiveDb.HotPageWrite
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialSubfloorTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets.HotPage
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportBlock
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportPost
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialLink
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialCachedPost
import com.forbidad4tieba.hook.ui.UiText.NativeOfflineTrial as Text
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeOfflineArchiveOrderingAndSubfloorTest : NativeOfflineArchiveTestBase() {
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
            val model = org.json.JSONObject(NativeOfflineArchiveTransfer.export(saved).model)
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

    @Test fun expandedReplyRetainsRealBodyPunctuationBeforeAnImage() {
        val content = listOf(NativeOfflineTrialExportBlock.Text(":"),
            NativeOfflineTrialExportBlock.Image("a".repeat(64), "image", 10, 20),
            NativeOfflineTrialExportBlock.Text("正文"))
        val child = NativeOfflineTrialExportPost(21L, 0, 2, 30L, null, content)
        val preview = child.copy(content = listOf(NativeOfflineTrialExportBlock.Text(" : ")) + content)
        assertEquals(content, NativeOfflinePortableArchive.mergeReplyForReading(child, preview).content)
    }

    @Test fun truncatedPreviewKeepsExpandedBodyAndPreviewImagesInEitherCaptureOrder() {
        val text = NativeOfflineTrialExportBlock.Text("abcd", NativeOfflineTrialLink.User(42))
        val image = NativeOfflineTrialExportBlock.Image("cover", "preview image")
        val full = NativeOfflineTrialExportPost(21, 0, 1, 42, null, listOf(text))
        for (marker in listOf("...", "…", "……")) {
            val preview = full.copy(content = listOf(NativeOfflineTrialExportBlock.Text("abc$marker"), image))
            val expected = listOf(text, image)
            assertEquals(expected, NativeOfflinePortableArchive.mergeReplyForReading(full, preview).content)
            assertEquals(expected, NativeOfflinePortableArchive.mergePost(preview, full).content)
            val savedWithEcho = full.copy(content = full.content + preview.content)
            assertEquals(expected, NativeOfflinePortableArchive.mergeReplyForReading(savedWithEcho, preview).content)
            assertEquals(expected, NativeOfflinePortableArchive.mergePost(full, savedWithEcho).content)
            assertEquals(savedWithEcho.content, NativeOfflinePortableArchive.mergePost(preview, savedWithEcho).content)
        }
        val unrelated = NativeOfflineTrialExportBlock.Text("elsewhere…")
        assertEquals(listOf(text, unrelated), NativeOfflinePortableArchive.mergePost(full, full.copy(content = listOf(unrelated))).content)
        val repeated = full.copy(content = listOf(NativeOfflineTrialExportBlock.Text("abcdabc...")))
        val preview = full.copy(content = listOf(NativeOfflineTrialExportBlock.Text("abc…")))
        assertEquals(repeated.content, NativeOfflinePortableArchive.mergePost(repeated, preview).content)
        assertEquals(preview.content, NativeOfflinePortableArchive.mergePost(preview,
            full.copy(content = listOf(NativeOfflineTrialExportBlock.Text("abc...")))).content)
    }

    @Test fun capturedInlinePrefixesDoNotBecomeExpandedReplySuffixes() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val worker = Executors.newSingleThreadScheduledExecutor()
        val bodies = listOf(
            listOf(NativeOfflineTrialExportBlock.Text("正文与展开后的尾部")),
            listOf(NativeOfflineTrialExportBlock.Text("回复 "), NativeOfflineTrialExportBlock.Text("收件人", NativeOfflineTrialLink.User(43)),
                NativeOfflineTrialExportBlock.Text(" :正文")),
        )
        val children = bodies.mapIndexed { index, body -> NativeOfflineTrialExportPost(21L + index, 0, 2, 42, null, body) }
        val previews = children.mapIndexed { index, child -> child.copy(content = if (index == 0)
            listOf(NativeOfflineTrialExportBlock.Text(" : "), NativeOfflineTrialExportBlock.Text("正文...")) else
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
        fun savedOrders() = requireNotNull(repo.readPortableReaderArchive("34", "1001", "host")).hotOrders.toSet()
        assertEquals(authorOrders.toSet(), savedOrders())
        val allOrders = listOf(
            NativeOfflineTrialTargets.HotOrder(false, 20L, 1, 2),
            NativeOfflineTrialTargets.HotOrder(false, 30L, 1, 1),
        )
        repo.applyBatch("34", "1001", "host", NativeOfflineArchiveDb.BatchWrite(hotPages = allOrders.asHotPages()))
        assertEquals((authorOrders + allOrders).toSet(), savedOrders())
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
}
