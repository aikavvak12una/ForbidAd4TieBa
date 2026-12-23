package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialSubfloorTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportAuthor
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportBlock
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportPost
import com.forbidad4tieba.hook.ui.UiText.NativeOfflineTrial as Text
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.assertSame
import org.junit.Test

class NativeOfflineArchiveMediaAndAvatarTest : NativeOfflineArchiveTestBase() {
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
    fun corruptViewedOriginalFallsThroughToNativeOriginalWhileSubfloorIsCaptured() {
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
        val viewed = NativeOfflineViewedOriginals()
        assertTrue(viewed.record(NativeOfflineViewedOriginals.Entry(key, "image/7", "b".repeat(32))))
        val session = storageSession(repo, worker, viewedOriginals = viewed,
            openCachedOriginal = { _, _ -> "corrupt".byteInputStream() },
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
    fun archivedViewedOriginalUsesTheMatchingCacheUrlAndNeverAdoptsAnUnverifiedPreview() {
        val db = InMemoryArchiveDb()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { db }
        val originals = NativeOfflineViewedOriginals()
        val file = "0123456789abcdef0123456789abcdef.jpg"
        val actual = "https://tiebapic.baidu.com/forum/pic/item/$file"
        val scaled = "https://tiebapic.baidu.com/forum/w%3D960/sign=raw/$file"
        val md5 = java.security.MessageDigest.getInstance("MD5").digest(actual.toByteArray())
            .joinToString("") { "%02x".format(it) }
        val matched = "a".repeat(64)
        val unknown = "b".repeat(64)
        val signed = "c".repeat(64)
        val signedUrl = "$actual?tbpicau=test&w=960"
        assertTrue(originals.record(NativeOfflineViewedOriginals.Entry(signed, "image/7", "1".repeat(32), sourceUrl = signedUrl)))
        assertTrue(originals.record(NativeOfflineViewedOriginals.Entry(matched, "image/7", md5)))
        assertTrue(originals.record(NativeOfflineViewedOriginals.Entry(unknown, "image/7", "0".repeat(32))))
        val images = listOf(matched, unknown, signed).map { key ->
            NativeOfflineTrialTargets.Image(key, scaled, scaled, emptyList(), false)
        }
        val post = NativeOfflineTrialTargets.EncodedPost(1001, 1, 1, null, 0L,
            NativeOfflineTrialExportPost(1001, 1, 1, null, null, images.map { NativeOfflineTrialExportBlock.Image(it.key, "") }),
            images, emptyList())
        val extracted = NativeOfflineTrialTargets.ExtractedCapture(1, "Thread", "Forum", 0, true, listOf(post), emptyList(), null)
        val worker = Executors.newSingleThreadScheduledExecutor()
        try {
            repeat(2) { visit ->
                val session = storageSession(repo, worker, viewedOriginals = originals,
                    openCachedOriginal = { _, _ -> check(visit == 0); sampleJpeg.inputStream() },
                    openDownloadedOriginal = { _, _ -> error("Already viewed") })
                session.enqueueCapture(NativeOfflineTrialTargets.Capture(1, extracted))
                val finished = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
                session.finishAndFlush(finished::complete)
                assertEquals(3, finished.get(8, TimeUnit.SECONDS).getOrThrow().originalCount)
                val records = repo.readThreadState("34", "1001", portableStamp).mediaStates
                assertEquals(actual, records.getValue(matched).sourceUrl)
                assertEquals(signedUrl, records.getValue(signed).sourceUrl)
                assertNull(records.getValue(unknown).sourceUrl)
            }
            val gallery = repo.storeGalleryFromStream("34", unknown, sampleJpeg.inputStream(), Long.MAX_VALUE, scaled)
            assertNull(requireNotNull(gallery).sourceUrl)
        } finally { worker.shutdownNow() }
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

    @Test
    fun revisitUsesLegacyImageAndRepairsMissingSourceWithoutDuplicatingTheBlock() {
        fun digest(text: String) = java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
            .joinToString("") { "%02x".format(it) }
        val db = InMemoryArchiveDb()
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { db }
        val file = "0123456789abcdef0123456789abcdef.heic"
        val path = "tiebapic.baidu.com/forum/pic/item/$file"
        val old = digest("path:$path")
        val canonical = digest("pic:$file")
        val url = "https://$path"
        fun post(key: String) = NativeOfflineTrialExportPost(1001, 1, 1, null, null,
            listOf(NativeOfflineTrialExportBlock.Image(key, "")))
        val stored = requireNotNull(repo.storeImageFromStream("34", old, sampleJpeg.inputStream(), true, Long.MAX_VALUE))
        repo.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = portableHeader(), media = listOf(stored), threadMediaKeys = listOf(old),
            posts = listOf(portablePost(1001, 1, 1).copy(portable = NativeOfflinePortableArchive.encodePost(post(old)))),
        ))
        val image = NativeOfflineTrialTargets.Image(canonical, url, url, emptyList(), false)
        val encoded = NativeOfflineTrialTargets.EncodedPost(1001, 1, 1, null, 0, post(canonical), listOf(image), emptyList())
        val worker = Executors.newSingleThreadScheduledExecutor()
        val session = storageSession(repo, worker, openDownloadedOriginal = { _, _ -> error("Already archived") })
        try {
            session.enqueueCapture(NativeOfflineTrialTargets.Capture(1, NativeOfflineTrialTargets.ExtractedCapture(
                1, "Thread", "Forum", 0, true, listOf(encoded), emptyList(), null)))
            val completed = CompletableFuture<Result<NativeOfflineArchiveSession.Summary>>()
            session.finishAndFlush(completed::complete)
            completed.get(10, TimeUnit.SECONDS).getOrThrow()
            val archive = requireNotNull(repo.readPortableThread("34", "1001", portableStamp))
            assertEquals(post(old).content, archive.content.posts.single().content)
            assertEquals(url, archive.media.single().sourceUrl)
            val preview = temporary.newFile().apply { writeBytes(sampleJpeg + byteArrayOf(1)) }
            val imported = repo.stageImportedImage("34", old, preview, null, null, sourceUrl = "https://example.com/preview")
            assertTrue(imported.original)
            assertEquals(url, imported.sourceUrl)
            val plan = NativeOfflineArchiveTransfer.ImportPlan("1001", NativeOfflineArchiveDb.BatchWrite(
                posts = listOf(portablePost(1001, 1, 1).copy(portable = NativeOfflinePortableArchive.encodePost(post(canonical)))),
            ), listOf(NativeOfflineArchiveTransfer.ArchiveImage(canonical, preview, null, null, url)), emptyList())
            NativeOfflineArchiveTransfer.apply(repo, "34", plan) { true }
            val merged = requireNotNull(repo.readPortableThread("34", "1001", portableStamp))
            assertEquals(post(old).content, merged.content.posts.single().content)
            assertEquals(old, merged.media.single().key)
        } finally {
            worker.shutdownNow()
        }
    }

    @Test
    fun mediaRecordMergePreservesOriginalSourceUrlAndSchemaSupportsMigrationFrom12To13() {
        val heicDisplay = "https://tiebapic.baidu.com/forum/w%3D720/sign=aaa/0123456789abcdef0123456789abcdef.heic?tbpicau=1"
        val heicOrig = "https://tiebapic.baidu.com/forum/pic/item/0123456789abcdef0123456789abcdef.heic"

        val original = NativeOfflineArchiveDb.MediaRecord(
            key = "f".repeat(64),
            relPath = "blobs/images/orig.heic",
            original = true,
            previewRelPath = null,
            byteSize = 1000L,
            previewByteSize = 0L,
            sourceUrl = heicOrig,
        )
        val display = NativeOfflineArchiveDb.MediaRecord(
            key = "f".repeat(64),
            relPath = "blobs/images/preview.jpg",
            original = false,
            previewRelPath = null,
            byteSize = 200L,
            previewByteSize = 0L,
            sourceUrl = heicDisplay,
        )
        val merged = original.mergedWith(display)
        assertTrue(merged.original)
        assertEquals(heicOrig, merged.sourceUrl)
        assertEquals("blobs/images/preview.jpg", merged.previewRelPath)

        assertTrue(NativeOfflineArchiveSchema.isSupportedVersion(12))
        assertTrue(NativeOfflineArchiveSchema.isSupportedVersion(13))
        assertFalse(NativeOfflineArchiveSchema.isSupportedVersion(11))
    }
}
