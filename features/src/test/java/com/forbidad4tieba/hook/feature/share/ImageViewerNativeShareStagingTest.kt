package com.forbidad4tieba.hook.feature.share

import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ImageViewerNativeShareStagingTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun interruptedWritesRemoveOnlyTheirPartialFile() {
        val cache = temp.newFolder()
        val retained = ImageViewerNativeShareHook.stageImage(cache, ".png", { it.writeText("retained") }, { it })
        try {
            ImageViewerNativeShareHook.stageImage<File>(cache, ".png", { file ->
                file.writeText("partial")
                throw IOException("interrupted")
            }, { fail("Incomplete image published"); it })
            fail("Write failure swallowed")
        } catch (_: IOException) { }
        assertEquals("retained", retained!!.readText())
        assertEquals(listOf(retained), retained.parentFile!!.listFiles()!!.toList())
    }

    @Test
    fun emptyOrUnpublishableImagesDoNotLeaveFiles() {
        val cache = temp.newFolder()
        var target: File? = null
        assertNull(ImageViewerNativeShareHook.stageImage<File>(cache, ".gif", { target = it }, {
            fail("Empty image published"); it
        }))
        assertFalse(target!!.exists())
        assertNull(ImageViewerNativeShareHook.stageImage<File>(cache, ".png", {
            target = it; it.writeText("image")
        }, { null }))
        assertFalse(target!!.exists())
    }

    @Test
    fun publishedImagesRemainAvailableAndTheSourceIsUntouched() {
        val cache = temp.newFolder()
        val source = temp.newFile().apply { writeText("source image") }
        val uri = ImageViewerNativeShareHook.stageImage(cache, ".webp", {
            source.copyTo(it, overwrite = true)
        }, { "content://share/" + it.name })
        assertTrue(uri!!.startsWith("content://share/"))
        assertEquals("source image", source.readText())
        val copy = cache.walkTopDown().single { it.isFile }
        assertEquals("source image", copy.readText())
    }

    @Test
    fun publicationFailureRemovesTheCompletedUnsharedImage() {
        val cache = temp.newFolder()
        var target: File? = null
        try {
            ImageViewerNativeShareHook.stageImage<File>(cache, ".png", {
                target = it; it.writeText("complete")
            }, { throw IOException("provider unavailable") })
            fail("Publication failure swallowed")
        } catch (_: IOException) { }
        assertFalse(target!!.exists())
    }

    @Test
    fun pruneStaleStagedFilesRemovesExpiredAndExcessFilesWhileKeepingOtherFiles() {
        val dir = temp.newFolder()
        val nowMs = 1_000_000_000L
        val expired = File(dir, "share_expired.jpg").apply {
            writeText("old")
            setLastModified(nowMs - 11L * 60L * 1000L)
        }
        val freshOldest = File(dir, "share_fresh_1.jpg").apply {
            writeText("1")
            setLastModified(nowMs - 40_000L)
        }
        val fresh2 = File(dir, "share_fresh_2.jpg").apply {
            writeText("2")
            setLastModified(nowMs - 30_000L)
        }
        val fresh3 = File(dir, "share_fresh_3.jpg").apply {
            writeText("3")
            setLastModified(nowMs - 20_000L)
        }
        val freshNewest = File(dir, "share_fresh_4.jpg").apply {
            writeText("4")
            setLastModified(nowMs - 10_000L)
        }
        val unrelated = File(dir, "other.tmp").apply {
            writeText("keep")
            setLastModified(nowMs - 99L * 60L * 1000L)
        }

        ImageViewerNativeShareHook.pruneStaleStagedFiles(dir, nowMs)

        assertFalse(expired.exists())
        assertFalse(freshOldest.exists())
        assertTrue(fresh2.exists())
        assertTrue(fresh3.exists())
        assertTrue(freshNewest.exists())
        assertTrue(unrelated.exists())
    }

}
