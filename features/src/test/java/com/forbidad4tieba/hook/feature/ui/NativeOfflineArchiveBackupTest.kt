package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.config.PostFilterPreferences
import com.forbidad4tieba.hook.config.backup.SettingsBackupDocument
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportBlock
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportPost
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialLink
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NativeOfflineArchiveBackupTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun defaultBackupFileNameIncludesZeroPaddedTimestamp() {
        assertEquals(
            "FA4TB-backup-20261219-040509.zip",
            NativeOfflineArchiveBackup.defaultFileName(LocalDateTime.of(2026, 12, 19, 4, 5, 9)),
        )
    }

    @Test fun settingsOnlyBackupDoesNotLoadPostsAndPostsOnlyBackupDeduplicatesSharedAssetsWithoutAccountDigest() {
        val settings = """{"format":"FA4TB","settings":{"enabled":true}}"""
        val settingsOutput = ByteArrayOutputStream()
        NativeOfflineArchiveBackup.write(settingsOutput, settings.toByteArray(), emptyList()) { error("Unselected posts must not be loaded") }
        val settingsZipFile = temporary.newFile("settings-backup.zip").apply { writeBytes(settingsOutput.toByteArray()) }
        ZipFile(settingsZipFile).use { zip ->
            assertEquals(NativeOfflineArchiveBackup.ARCHIVE_COMMENT, zip.comment)
            val metas = zip.entries().toList()
            assertTrue(metas.all { it.comment == null && it.time > 1_000_000_000_000L })
        }
        assertTrue(settingsZipFile.delete())
        val settingsEntries = entries(settingsOutput.toByteArray())
        assertEquals(setOf("manifest.json", "settings.json"), settingsEntries.keys)
        val settingsManifest = JSONObject(settingsEntries.getValue("manifest.json").toString(Charsets.UTF_8))
        assertFalse(settingsManifest.has("accountIdSha256"))
        assertTrue(settingsManifest.getBoolean("settings"))
        val image = temporary.newFile("shared.jpg").apply { writeBytes(byteArrayOf(-1, -40, -1, -32, 0, 0, 0, 0)) }
        val key = "a".repeat(64)
        val output = ByteArrayOutputStream()
        NativeOfflineArchiveBackup.write(output, null, listOf("1001", "1002")) { id ->
            saved(id).copy(media = listOf(NativeOfflineArchiveMedia(key, image, false)), avatars = listOf(NativeOfflineArchiveMedia(key, image, false)))
        }
        val rows = entries(output.toByteArray())
        assertFalse(JSONObject(rows.getValue("manifest.json").toString(Charsets.UTF_8)).has("accountIdSha256"))
        listOf("1001", "1002").forEach { id ->
            assertFalse(JSONObject(rows.getValue("threads/$id.json").toString(Charsets.UTF_8)).has("accountIdSha256"))
        }
        assertFalse(rows.containsKey("settings.json"))
        assertEquals(1, rows.keys.count { it.startsWith("assets/") })
        NativeOfflineArchiveBackup.read(output.toByteArray().inputStream(), temporary.root).use { selection ->
            assertEquals(2, selection.threadCount)
            selection.validatePosts()
        }
        assertEquals(setOf("shared.jpg"), temporary.root.listFiles()!!.map { it.name }.toSet())
    }

    @Test fun combinedBackupChecksUtf8SettingsSizeBeforeWritingOrLoadingPosts() {
        val key = PostFilterPreferences.FILTER_POST_CONTENT_KEYWORD_LIST.key
        fun document(value: String) = SettingsBackupDocument(mapOf(key to value), null)
        val remaining = SettingsBackupDocument.MAX_BYTES - document("中文").encodeBytes().size
        val keyword = "中文" + "x".repeat(remaining)
        val output = ByteArrayOutputStream()
        val oversized = document(keyword + "x")
        assertThrows(SettingsBackupDocument.TooLargeException::class.java) { oversized.encodeBytes() }
        assertThrows(SettingsBackupDocument.TooLargeException::class.java) {
            NativeOfflineArchiveBackup.write(output, oversized.encode().toByteArray(), listOf("1001")) {
                error("Oversized settings must fail before loading any posts")
            }
        }
        assertEquals(0, output.size())

        val payload = document(keyword).encodeBytes()
        assertEquals(SettingsBackupDocument.MAX_BYTES, payload.size)
        NativeOfflineArchiveBackup.write(output, payload, listOf("1001"), ::saved)
        NativeOfflineArchiveBackup.read(output.toByteArray().inputStream(), temporary.root).use { selection ->
            assertEquals(keyword, SettingsBackupDocument.decode(requireNotNull(selection.settings)).settings[key])
            assertEquals(1, selection.threadCount)
            selection.validatePosts()
        }
    }

    @Test fun backupRejectsInvalidLaterModelAndCleansStagingBeforeAnyRestore() {
        val output = ByteArrayOutputStream()
        NativeOfflineArchiveBackup.write(output, null, listOf("1001", "1002"), ::saved)
        val valid = entries(output.toByteArray())
        val broken = ByteArrayOutputStream()
        ZipOutputStream(broken).use { zip -> valid.forEach { (name, bytes) ->
            zip.putNextEntry(ZipEntry(name))
            zip.write(if (name == "threads/1002.json") "{}".toByteArray() else bytes)
            zip.closeEntry()
        } }
        NativeOfflineArchiveBackup.read(broken.toByteArray().inputStream(), temporary.root).use { selection ->
            assertThrows(Exception::class.java) { selection.validatePosts() }
        }
        assertTrue(temporary.root.listFiles()!!.isEmpty())
    }

    @Test fun restoreRevalidatesTheLastModelBeforeWritingTheFirstThread() {
        val staging = temporary.newFolder("staging")
        val first = staging.resolve("first").apply { writeText(NativeOfflineArchiveTransfer.export(saved("1001")).model) }
        val last = staging.resolve("last").apply { writeText(NativeOfflineArchiveTransfer.export(saved("1002")).model) }
        val models = linkedMapOf("1001" to first, "1002" to last)
        val db = NativeOfflineArchiveTestBase.InMemoryArchiveDb()
        val target = NativeOfflineArchiveRepository(temporary.newFolder("target")) { db }
        NativeOfflineArchiveBackup.Selection(staging, null, models, emptyMap()).use { selection ->
            selection.validatePosts()
            last.writeText(first.readText())
            assertThrows(IllegalArgumentException::class.java) { selection.restorePosts(target, "78") { true } }
            assertTrue(db.listThreads().isEmpty())
        }
        assertFalse(staging.exists())
    }

    @Test fun combinedBackupRejectsChangedAssetBytesAndCleansStaging() {
        val image = temporary.newFile("shared.jpg").apply { writeBytes(byteArrayOf(-1, -40, -1, -32, 0, 0, 0, 0)) }
        val output = ByteArrayOutputStream()
        NativeOfflineArchiveBackup.write(output, null, listOf("1001")) { id ->
            saved(id).copy(media = listOf(NativeOfflineArchiveMedia("a".repeat(64), image, false)))
        }
        val broken = ByteArrayOutputStream()
        ZipOutputStream(broken).use { zip -> entries(output.toByteArray()).forEach { (name, bytes) ->
            zip.putNextEntry(ZipEntry(name))
            zip.write(if (name.startsWith("assets/blobs/")) bytes.copyOf().apply { this[lastIndex] = 1 } else bytes)
            zip.closeEntry()
        } }
        val failure = assertThrows(IllegalArgumentException::class.java) {
            NativeOfflineArchiveBackup.read(broken.toByteArray().inputStream(), temporary.root).close()
        }
        assertEquals("Backup asset digest mismatch", failure.message)
        assertEquals(setOf("shared.jpg"), temporary.root.listFiles()!!.map { it.name }.toSet())
    }

    @Test fun combinedBackupRejectsExtensionHeaderMismatchViaSinglePassCheck() {
        val pngBytes = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10, 0, 0, 0, 13, 73, 72, 68, 82)
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(pngBytes)
            .joinToString("") { "%02x".format(it) }
        val manifest = JSONObject().put("format", "fa4tb-backup").put("version", 1)
            .put("settings", true).put("threads", org.json.JSONArray()).toString()
        val broken = ByteArrayOutputStream()
        ZipOutputStream(broken).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json")); zip.write(manifest.toByteArray()); zip.closeEntry()
            zip.putNextEntry(ZipEntry("settings.json")); zip.write("{}".toByteArray()); zip.closeEntry()
            zip.putNextEntry(ZipEntry("assets/blobs/$digest.jpg")); zip.write(pngBytes); zip.closeEntry()
        }
        assertThrows(IllegalArgumentException::class.java) {
            NativeOfflineArchiveBackup.read(broken.toByteArray().inputStream(), temporary.root).close()
        }
        assertTrue(temporary.root.listFiles()!!.isEmpty())
    }

    @Test fun exportPreservesSaveTimesAndWebLinkParametersWithoutAccountDigest() {
        val address = "https://example.com/中文路径?token=public-param#section"
        val block = NativeOfflineTrialExportBlock.Text(address, NativeOfflineTrialLink.Web.parse(address))
        val child = NativeOfflineTrialExportPost(20, 0, 3, 4, null, listOf(block))
        val content = saved("1001").content.copy(posts = listOf(saved("1001").content.posts.single().copy(content = listOf(block), subposts = listOf(child))),
            subposts = mapOf(10L to listOf(child)))
        val source = saved("1001").copy(content = content)
        val output = NativeOfflineArchiveTransfer.export(source).model
        val json = JSONObject(output)
        assertFalse(json.has("accountIdSha256"))
        assertEquals(1234567890L, json.getLong("savedAt"))
        assertEquals(2345678901L, json.getLong("updatedAt"))
        assertEquals(1234567890L, json.getJSONObject("firstSaveInfo").getLong("savedAt"))
        assertTrue(output.contains("token=public-param#section"))
        assertEquals(address, (source.content.posts.single().content.single() as NativeOfflineTrialExportBlock.Text).value)
        assertEquals(4, json.getJSONArray("replies").getJSONObject(0).getInt("uid"))
        val restoredPost = requireNotNull(NativeOfflinePortableArchive.readPost(json.getJSONArray("posts").getJSONObject(0)))
        val restoredBlock = restoredPost.content.single() as NativeOfflineTrialExportBlock.Text
        assertEquals(address, restoredBlock.value)
        assertEquals(NativeOfflineTrialLink.Web.parse(address), restoredBlock.link)

        val storedWithCheckUrl = JSONObject("""{"v":1,"id":10,"floor":1,"time":2,"uid":3,"content":[["text","网页链接","web","https://tieba.baidu.com/mo/q/checkurl?url=https%3A%2F%2Fmp.weixin.qq.com%2Fs%2FLJ3uamNXEERRQg9vzFv9Nw&urlrefer=d319c171a1202bbe8e2e0ba1730da3c1"]]}""")
        val readStored = requireNotNull(NativeOfflinePortableArchive.readPost(storedWithCheckUrl))
        val reexported = NativeOfflineArchiveTransfer.export(
            saved("1001").copy(content = NativeOfflinePortableArchive.Content(listOf(readStored), emptyMap(), NativeOfflinePortableArchive.Coverage.COMPLETE)),
        ).model
        assertTrue(reexported.contains("https:\\/\\/mp.weixin.qq.com\\/s\\/LJ3uamNXEERRQg9vzFv9Nw") || reexported.contains("https://mp.weixin.qq.com/s/LJ3uamNXEERRQg9vzFv9Nw"))
        assertFalse(reexported.contains("checkurl"))
        assertFalse(reexported.contains("urlrefer"))
    }

    @Test fun exportRetainsAWebLinkWhenCheckUrlUnwrappingReachesItsLimit() {
        var deepCheckUrl = "https://example.org/end"
        var retainedCheckUrl = ""
        repeat(4) { index ->
            deepCheckUrl = "https://tieba.baidu.com/mo/q/checkurl?url=${java.net.URLEncoder.encode(deepCheckUrl, "UTF-8")}&urlrefer=deadbeef"
            if (index == 0) retainedCheckUrl = deepCheckUrl
        }
        val stored = JSONObject().apply {
            put("v", 1)
            put("id", 11)
            put("floor", 1)
            put("time", 2)
            put("uid", 3)
            put("content", org.json.JSONArray().put(
                org.json.JSONArray().put("text").put("深层链接").put("web").put(deepCheckUrl),
            ))
        }
        val readStored = requireNotNull(NativeOfflinePortableArchive.readPost(stored))
        val storedLink = (readStored.content.single() as NativeOfflineTrialExportBlock.Text).link
        assertEquals(retainedCheckUrl, (storedLink as NativeOfflineTrialLink.Web).uri.toASCIIString())

        val reexported = NativeOfflineArchiveTransfer.export(
            saved("1001").copy(content = NativeOfflinePortableArchive.Content(listOf(readStored), emptyMap(), NativeOfflinePortableArchive.Coverage.COMPLETE)),
        ).model
        assertTrue(reexported.contains("checkurl"))
        val restored = requireNotNull(NativeOfflinePortableArchive.readPost(JSONObject(reexported).getJSONArray("posts").getJSONObject(0)))
        assertEquals("https://example.org/end", ((restored.content.single() as NativeOfflineTrialExportBlock.Text).link as NativeOfflineTrialLink.Web).uri.toASCIIString())
    }

    @Test fun importCannotNormalizeNonIntegerIdentityVersionOrTimestampIntoAcceptedIntegers() {
        for ((field, value) in listOf("id" to 10.0, "v" to 1.0)) {
            val model = JSONObject(NativeOfflineArchiveTransfer.export(saved("1001")).model)
            model.getJSONArray("posts").getJSONObject(0).put(field, value)
            assertThrows(IllegalArgumentException::class.java) { NativeOfflineArchiveTransfer.prepare(model, emptyMap()) }
        }
        for (field in listOf("savedAt", "updatedAt")) {
            val model = JSONObject(NativeOfflineArchiveTransfer.export(saved("1001")).model)
            model.put(field, 10.0)
            assertThrows(IllegalArgumentException::class.java) { NativeOfflineArchiveTransfer.prepare(model, emptyMap()) }
        }
    }

    @Test fun libraryShowsOnePortableRowPerThreadAndKeepsReplyAndImageCountsSeparate() {
        fun row(id: String, stamp: String, time: Long) = NativeOfflineArchiveDb.ThreadSummary(id, id, "Forum", stamp,
            updatedAt = time, replyCount = 100, mediaCount = 5,
            mediaBytes = 10, portableCoverage = NativeOfflinePortableArchive.Coverage.COMPLETE)
        val selected = NativeOfflineArchiveRepository.selectLibrary(listOf(row("1001", "legacy", 100), row("1003", "legacy", 100), row("1001", "portable-v1", 10), row("1002", "portable-v1", 20)))
        assertEquals(listOf("1002", "1001"), selected.map { it.threadId })
        assertEquals("portable-v1", selected.last().hostStamp)
        assertEquals(100, selected.last().replyCount)
        assertEquals(5, selected.last().mediaCount)
    }

    private fun saved(id: String) = NativeOfflineArchiveRepository.LoadedPortableThread(
        NativeOfflineArchiveDb.ThreadRecord(1, id, "Title", "Forum", 0, "portable-v1", savedAt = 1234567890, updatedAt = 2345678901,
            firstSaveInfo = NativeOfflineArchiveSaveInfo("module", 51, "host", 123, 1234567890)),
        NativeOfflinePortableArchive.Content(listOf(NativeOfflineTrialExportPost(10, 1, 2, 3, null, listOf(NativeOfflineTrialExportBlock.Text("body")))),
            emptyMap(), NativeOfflinePortableArchive.Coverage.COMPLETE), emptyList(), emptyList())

    private fun entries(bytes: ByteArray): Map<String, ByteArray> = buildMap {
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                put(entry.name, zip.readBytes())
            }
        }
    }
}
