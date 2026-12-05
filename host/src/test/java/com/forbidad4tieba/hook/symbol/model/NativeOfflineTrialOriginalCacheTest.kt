package com.forbidad4tieba.hook.symbol.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer

class NativeOfflineTrialOriginalCacheTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun downloadedOriginalIsLocatedInTheHostSiblingCache() {
        val cache = temporary.newFolder("cache")
        val key = "a".repeat(32)
        val original = File(temporary.newFolder("cacheimage", "7"), key).apply { writeBytes(byteArrayOf(1, 2, 3)) }
        assertEquals(original.canonicalFile, originalPictureFile(cache, "image/7", key))
        assertTrue(hasOriginalPictureCacheEntry(cache, "image/7", key, limit = 1024L))
        assertFalse(hasOriginalPictureCacheEntry(cache, "image/7", key, limit = 2L))
        assertFalse(hasOriginalPictureCacheEntry(cache, "image/7", "c".repeat(32), limit = 1024L))
    }

    @Test
    fun anOriginalLookupDoesNotReturnBytesFromTheGenericPreviewCache() {
        val cacheDir = temporary.newFolder("cache")
        val preview = temporary.newFile("preview").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val url = preview.toURI().toString()
        val cache = requireNotNull(NativeOfflineTrialImageCache.restore(javaClass.classLoader!!).cache)

        assertEquals(preview.readBytes().toList(), cache.openPreview(url, limit = 1024L)?.use { it.readBytes().toList() })
        assertNull(cache.openDownloadedOriginal(cacheDir, url, emptyList(), limit = 1024L)?.use { it.readBytes() })
    }

    @Test
    fun hostBucketAndKeyCannotEscapeTheOriginalCacheLayout() {
        val cache = temporary.newFolder("cache")
        val key = "b".repeat(32)
        assertNull(originalPictureFile(cache, "image/../other", key))
        assertNull(originalPictureFile(cache, "image/20", key))
        assertNull(originalPictureFile(cache, "image/7", "../$key"))
    }

    @Test
    fun sizeBasedOriginalMarkerCannotOpenADifferentlySizedFile() {
        val cacheDir = temporary.newFolder("cache")
        val key = "c".repeat(32)
        val original = File(temporary.newFolder("cacheimage", "7"), key).apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val cache = requireNotNull(NativeOfflineTrialImageCache.restore(javaClass.classLoader!!).cache)

        assertNull(cache.openOriginalEntry(cacheDir, "image/7", key, limit = 1024L, expectedSize = 4L))
        assertEquals(original.readBytes().toList(), cache.openOriginalEntry(cacheDir, "image/7", key, limit = 1024L, expectedSize = 3L)?.use { it.readBytes().toList() })
    }

    @Test
    fun imageCacheRestoreReportsUnavailableSourcesAndFailureReasons() {
        val result = NativeOfflineTrialImageCache.restore(object : ClassLoader(null) {})

        assertNull(result.cache)
        assertEquals(setOf("original", "fresco", "large", "legacy avatar"), result.sources.map { it.name }.toSet())
        assertTrue(result.sources.all { !it.available && !it.failure.isNullOrBlank() })
    }

    @Test
    fun legacyPortraitCacheYieldsOnlyTheEncodedPayloadOfAnEligibleEntry() {
        val file = temporary.newFile("portrait")
        val jpeg = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte())
        val header = ByteBuffer.allocate(14).putInt(0x6A7D5C3F).put(0).putLong(200L).put(0).array()
        file.writeBytes(header + jpeg)

        assertEquals(jpeg.toList(), openLegacyAvatarPayload(file, 3, 100)?.use { it.readBytes().toList() })
        assertNull(openLegacyAvatarPayload(file, 2, 100))
        assertNull(openLegacyAvatarPayload(file, 3, 201))
        header[0] = 0
        file.writeBytes(header + jpeg)
        assertNull(openLegacyAvatarPayload(file, 3, 100))
    }

    @Test
    fun canonicalImageKeyDeduplicatesVolatileTokensAndResizeVariants() {
        val hash = "5272007b02087bf47ac477e0b4d3572c10dfcff2.jpg"
        val fromPost = canonicalNativeOfflineImageKey(
            displayUrl = "https://tiebapic.baidu.com/forum/w%3D580%3B/sign=aaa/$hash?tbpicau=2026-11-29-05_111",
            originalUrl = "https://tiebapic.baidu.com/forum/pic/item/$hash?tbpicau=2026-11-29-05_222",
        )
        val fromSubfloor = canonicalNativeOfflineImageKey(
            displayUrl = "https://tiebapic.baidu.com/forum/whfpf%3D720%2C4096%2C0%3Bq%3D60/sign=bbb/$hash?tbpicau=2026-11-30-05_333",
            originalUrl = "https://tiebapic.baidu.com/forum/pic/item/$hash?tbpicau=2026-11-30-05_444",
        )
        val displayOnly = canonicalNativeOfflineImageKey(
            displayUrl = "https://tiebapic.baidu.com/forum/whfpf%3D720%2C4096%2C0%3Bq%3D80/sign=ccc/$hash",
            originalUrl = null,
        )
        val other = canonicalNativeOfflineImageKey(
            displayUrl = "https://tiebapic.baidu.com/forum/pic/item/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.jpg",
            originalUrl = null,
        )
        assertEquals(fromPost, fromSubfloor)
        assertEquals(fromPost, displayOnly)
        assertNotEquals(fromPost, other)
    }
}
