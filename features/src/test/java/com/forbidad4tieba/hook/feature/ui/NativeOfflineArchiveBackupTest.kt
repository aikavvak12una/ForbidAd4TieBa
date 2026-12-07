package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportBlock
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportPost
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialLink
import java.io.ByteArrayOutputStream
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

    @Test fun settingsBackupWithoutLoginDoesNotInventAnAccountDigest() {
        val output = ByteArrayOutputStream()
        NativeOfflineArchiveBackup.write(output, "{}", emptyList(), null) { error("No selected posts") }
        val manifest = JSONObject(entries(output.toByteArray()).getValue("manifest.json").toString(Charsets.UTF_8))
        assertFalse(manifest.has("accountIdSha256"))
        assertTrue(manifest.getBoolean("settings"))
    }

    @Test fun settingsOnlyBackupDoesNotLoadPostsAndPostsOnlyBackupDeduplicatesSharedAssets() {
        val settings = """{"format":"FA4TB","settings":{"enabled":true}}"""
        val settingsOutput = ByteArrayOutputStream()
        NativeOfflineArchiveBackup.write(settingsOutput, settings, emptyList(), "12345") { error("Unselected posts must not be loaded") }
        val settingsEntries = entries(settingsOutput.toByteArray())
        assertEquals(setOf("manifest.json", "settings.json"), settingsEntries.keys)
        assertEquals("5994471abb01112afcc18159f6cc74b4f511b99806da59b3caf5a9c173cacfc5",
            JSONObject(settingsEntries.getValue("manifest.json").toString(Charsets.UTF_8)).getString("accountIdSha256"))
        val image = temporary.newFile("shared.jpg").apply { writeBytes(byteArrayOf(-1, -40, -1, -32, 0, 0, 0, 0)) }
        val key = "a".repeat(64)
        val output = ByteArrayOutputStream()
        NativeOfflineArchiveBackup.write(output, null, listOf("1001", "1002"), "12345") { id ->
            saved(id).copy(media = listOf(NativeOfflineArchiveMedia(key, image, false)), avatars = listOf(NativeOfflineArchiveMedia(key, image, false)))
        }
        val rows = entries(output.toByteArray())
        val accountDigest = JSONObject(rows.getValue("manifest.json").toString(Charsets.UTF_8)).getString("accountIdSha256")
        listOf("1001", "1002").forEach { id ->
            assertEquals(accountDigest, JSONObject(rows.getValue("threads/$id.json").toString(Charsets.UTF_8)).getString("accountIdSha256"))
        }
        assertFalse(rows.containsKey("settings.json"))
        assertEquals(1, rows.keys.count { it.startsWith("assets/") })
        NativeOfflineArchiveBackup.read(output.toByteArray().inputStream(), temporary.root).use { selection ->
            assertEquals(2, selection.threadCount)
            selection.validatePosts()
        }
        assertEquals(setOf("shared.jpg"), temporary.root.listFiles()!!.map { it.name }.toSet())
    }

    @Test fun backupRejectsInvalidLaterModelAndCleansStagingBeforeAnyRestore() {
        val output = ByteArrayOutputStream()
        NativeOfflineArchiveBackup.write(output, null, listOf("1001", "1002"), "12345", ::saved)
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

    @Test fun combinedBackupRejectsChangedAssetBytesAndCleansStaging() {
        val image = temporary.newFile("shared.jpg").apply { writeBytes(byteArrayOf(-1, -40, -1, -32, 0, 0, 0, 0)) }
        val output = ByteArrayOutputStream()
        NativeOfflineArchiveBackup.write(output, null, listOf("1001"), "12345") { id ->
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

    @Test fun exportDropsSaveTimesAndLinkParametersRecursivelyWithoutChangingLocalContent() {
        val address = "https://example.com/中文路径?token=private-marker#tracking"
        val block = NativeOfflineTrialExportBlock.Text(address, NativeOfflineTrialLink.Web.parse(address))
        val child = NativeOfflineTrialExportPost(20, 0, 3, 4, null, listOf(block))
        val content = saved("1001").content.copy(posts = listOf(saved("1001").content.posts.single().copy(content = listOf(block), subposts = listOf(child))),
            subposts = mapOf(10L to listOf(child)))
        val source = saved("1001").copy(content = content)
        val output = NativeOfflineArchiveTransfer.export(source, "12345").model
        assertFalse(output.contains("private-marker"))
        assertFalse(output.contains("tracking"))
        assertFalse(output.contains("savedAt"))
        assertFalse(output.contains("updatedAt"))
        assertEquals(address, (source.content.posts.single().content.single() as NativeOfflineTrialExportBlock.Text).value)
        assertEquals(4, JSONObject(output).getJSONArray("replies").getJSONObject(0).getInt("uid"))
    }

    @Test fun importCannotNormalizeNonIntegerIdentityOrVersionIntoAcceptedIntegers() {
        for ((field, value) in listOf("id" to 10.0, "v" to 1.0)) {
            val model = JSONObject(NativeOfflineArchiveTransfer.export(saved("1001"), "12345").model)
            model.getJSONArray("posts").getJSONObject(0).put(field, value)
            assertThrows(IllegalArgumentException::class.java) { NativeOfflineArchiveTransfer.prepare(model, emptyMap()) }
        }
    }

    @Test fun libraryShowsOnePortableRowPerThreadAndKeepsReplyAndImageCountsSeparate() {
        fun row(id: String, stamp: String, time: Long) = NativeOfflineArchiveDb.ThreadSummary(id, id, "Forum", stamp,
            savedAt = 1, updatedAt = time, replyCount = 100, subfloorCount = 20, mediaCount = 5,
            originalCount = 1, mediaBytes = 10, hasHotOrder = false, portableCoverage = NativeOfflinePortableArchive.Coverage.COMPLETE)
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
                assertEquals(0L, entry.time)
                put(entry.name, zip.readBytes())
            }
        }
    }
}
