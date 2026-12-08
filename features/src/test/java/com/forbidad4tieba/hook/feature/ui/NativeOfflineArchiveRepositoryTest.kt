package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.feature.ui.NativeOfflineArchiveDb.HotPageWrite
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportAuthor
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportBlock
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportPost
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialAuthorBadge
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialAuthorDetails
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialLink
import com.forbidad4tieba.hook.ui.UiText.NativeOfflineTrial as Text
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeOfflineArchiveRepositoryTest : NativeOfflineArchiveTestBase() {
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
}
