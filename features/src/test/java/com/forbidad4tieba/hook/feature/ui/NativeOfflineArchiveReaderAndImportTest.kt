package com.forbidad4tieba.hook.feature.ui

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
import java.util.zip.ZipInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeOfflineArchiveReaderAndImportTest : NativeOfflineArchiveTestBase() {
    @Test fun libraryExportBecomesAvailableWhenTheMissingParentArrivesInTheSameThread() {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val orphan = NativeOfflineArchiveDb.SubpostRecord(20, 21, 1, 1, byteArrayOf(), portablePost(21, 0, 1).portable)
        repo.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(threadHeader = portableHeader(),
            posts = listOf(portablePost(10, 1, 1)), subposts = listOf(orphan)))
        val parent = portablePost(20, 2, 1)
        repo.applyPortableBatch("34", "1002", NativeOfflineArchiveDb.BatchWrite(threadHeader = portableHeader(), posts = listOf(parent)))
        fun listedCoverage() = repo.listThreads("34").single { it.threadId == "1001" }.portableCoverage
        fun readCoverage() = repo.readPortableThread("34", "1001", portableStamp)!!.content.coverage
        assertEquals(NativeOfflinePortableArchive.Coverage.PARTIAL, readCoverage())
        assertEquals(readCoverage(), listedCoverage())
        repo.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(posts = listOf(parent)))
        assertTrue(listedCoverage().canExport)
        assertEquals(readCoverage(), listedCoverage())
    }

    @Test
    fun exportedVersionsPreserveTimestampsWithoutAccountDigestAndSupportIncrementalUpdatesAfterImport() {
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
        assertFalse(manifestRoot.has("accountIdSha256"))
        val model = ZipInputStream(output.toByteArray().inputStream()).use { zip ->
            requireNotNull(generateSequence { zip.nextEntry }.firstOrNull { it.name == "archive.json" })
            JSONObject(zip.readBytes().toString(Charsets.UTF_8))
        }
        assertFalse(model.has("accountIdSha256"))
        val manifest = manifestRoot.getJSONObject("thread")
        assertEquals("origin-module", manifest.getJSONObject("firstSaveInfo").getString("moduleVersionName"))
        assertEquals("updated-module", manifest.getJSONObject("lastSaveInfo").getString("moduleVersionName"))
        assertEquals(10L, manifest.getLong("savedAt"))
        assertEquals(20L, manifest.getLong("updatedAt"))
        assertEquals(10L, manifest.getJSONObject("firstSaveInfo").getLong("savedAt"))
        assertEquals(20L, manifest.getJSONObject("lastSaveInfo").getLong("savedAt"))
        assertEquals(10L, model.getLong("savedAt"))
        assertEquals(20L, model.getLong("updatedAt"))
        assertEquals(10L, model.getJSONObject("firstSaveInfo").getLong("savedAt"))
        assertEquals(20L, model.getJSONObject("lastSaveInfo").getLong("savedAt"))

        val target = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        fun import() = NativeOfflineArchiveTransfer.import(target, "78", output.toByteArray().inputStream(), temporary.root) { true }
        import()
        val original = requireNotNull(target.readPortableThread("78", "1001", portableStamp)).thread
        assertEquals(10L, original.savedAt)
        assertEquals(20L, original.updatedAt)
        assertEquals(first, original.firstSaveInfo)
        assertEquals(last, original.lastSaveInfo)
        // Reader opens the imported archive without any accountIdSha256 metadata.
        val readerArchive = requireNotNull(target.readPortableReaderArchive("78", "1001", portableStamp))
        val document = NativeOfflineThreadExporter.portableReader("78", readerArchive)
        try {
            assertTrue(requireNotNull(document.render(document.startPath)).contains("body-10"))
        } finally {
            document.close()
        }
        // Re-importing the identical archive is idempotent.
        import()
        assertEquals(original, requireNotNull(target.readPortableThread("78", "1001", portableStamp)).thread)
        // Identical live revisit does not refresh updatedAt.
        target.applyPortableBatch("78", "1001", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = portableHeader().copy(savedAt = 25L), posts = listOf(portablePost(10, 1, 1)),
            lastSaveInfo = last.copy(savedAt = 25L), updatedAt = 25L))
        assertEquals(original, requireNotNull(target.readPortableThread("78", "1001", portableStamp)).thread)
        // Incremental update after import keeps savedAt fixed and advances updatedAt.
        val recent = last.copy(moduleVersionName = "local-module", savedAt = 30L)
        target.applyPortableBatch("78", "1001", NativeOfflineArchiveDb.BatchWrite(
            posts = listOf(portablePost(20, 2, 2)), lastSaveInfo = recent, updatedAt = 30L))
        val updated = requireNotNull(target.readPortableThread("78", "1001", portableStamp)).thread
        assertEquals(10L, updated.savedAt)
        assertEquals(30L, updated.updatedAt)
        assertEquals(first, updated.firstSaveInfo)
        assertEquals(recent, updated.lastSaveInfo)
        // Re-importing an older archive (even when filling a missing reply) cannot move updatedAt or lastSaveInfo backward.
        import()
        val gapFillModel = JSONObject(model.toString()).apply {
            getJSONArray("posts").put(JSONObject(requireNotNull(portablePost(15, 2, 2).portable)))
        }
        NativeOfflineArchiveTransfer.apply(target, "78", NativeOfflineArchiveTransfer.prepare(gapFillModel, emptyMap())) { true }
        val restored = requireNotNull(target.readPortableThread("78", "1001", portableStamp))
        assertEquals(setOf(10L, 15L, 20L), restored.content.posts.map { it.postId }.toSet())
        assertEquals(10L, restored.thread.savedAt)
        assertEquals(30L, restored.thread.updatedAt)
        assertEquals(first, restored.thread.firstSaveInfo)
        assertEquals(recent, restored.thread.lastSaveInfo)
        // Importing a legacy model that still carries accountIdSha256 and omits timestamps remains supported.
        val legacyModel = JSONObject(model.toString()).apply {
            put("accountIdSha256", com.forbidad4tieba.hook.ui.TiebaAccountIdentity.accountIdSha256("34"))
            remove("savedAt")
            remove("updatedAt")
            getJSONObject("firstSaveInfo").remove("savedAt")
            getJSONObject("lastSaveInfo").remove("savedAt")
        }
        val legacyTarget = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val legacyImportStarted = System.currentTimeMillis()
        NativeOfflineArchiveTransfer.apply(legacyTarget, "78", NativeOfflineArchiveTransfer.prepare(legacyModel, emptyMap())) { true }
        val legacyThread = requireNotNull(legacyTarget.readPortableThread("78", "1001", portableStamp)).thread
        assertTrue(legacyThread.savedAt in legacyImportStarted..System.currentTimeMillis())
        assertEquals(legacyThread.savedAt, legacyThread.updatedAt)
        assertEquals(first.copy(savedAt = 0L), legacyThread.firstSaveInfo)
        assertEquals(last.copy(savedAt = 0L), legacyThread.lastSaveInfo)

        val reexported = ByteArrayOutputStream()
        NativeOfflineThreadExporter.write(target, "78", "1001", portableStamp) { reexported }
        val reexportedManifest = ZipInputStream(reexported.toByteArray().inputStream()).use { zip ->
            requireNotNull(generateSequence { zip.nextEntry }.firstOrNull { it.name == "manifest.json" })
            JSONObject(zip.readBytes().toString(Charsets.UTF_8))
        }
        assertFalse(reexportedManifest.has("accountIdSha256"))
        assertEquals(10L, reexportedManifest.getJSONObject("thread").getLong("savedAt"))
        assertEquals(30L, reexportedManifest.getJSONObject("thread").getLong("updatedAt"))
    }

    @Test fun combinedBackupValidatesAllPostsBeforeMergeAndRepeatedRestoreKeepsExistingReplies() {
        val source = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        val target = NativeOfflineArchiveRepository(temporary.newFolder()) { InMemoryArchiveDb() }
        source.applyPortableBatch("34", "1001", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = portableHeader(), posts = listOf(portablePost(10, 1, 1), portablePost(20, 2, 2))))
        target.applyPortableBatch("78", "1001", NativeOfflineArchiveDb.BatchWrite(
            threadHeader = portableHeader(), posts = listOf(portablePost(10, 1, 1), portablePost(30, 3, 3))))
        val output = ByteArrayOutputStream()
        NativeOfflineArchiveBackup.write(output, null, listOf("1001")) {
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
        NativeOfflineThreadExportArchive.write(archive, output)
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

    @Test fun currentDocumentsWithMissingOptionalFieldsKeepTheirHealthyContent() {
        val reader = NativeOfflinePortableArchive.ContentReader()
        reader.add(10, 1, 2, null, """{"v":1,"id":10,"extra":true,"content":[["text","saved","new-type",5],["text"]]}""")
        val content = requireNotNull(reader.result { emptyMap() })
        assertEquals(10L, content.posts.single().postId)
        assertEquals(listOf(NativeOfflineTrialExportBlock.Text("saved"), NativeOfflineTrialExportBlock.Text("")), content.posts.single().content)
        assertEquals(NativeOfflinePortableArchive.Coverage.COMPLETE, content.coverage)
    }
}
