package com.forbidad4tieba.hook.feature.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NativeOfflineTrialImageFilesTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun relativePortraitKeepsItsQueryOnTheHttpsEndpointAndMatchesTheHostRequest() {
        val expected = "https://himg.bdimg.com/sys/portraitn/item/tb.1.sample_avatar?t=123&size=20"
        val nativeRequest = "http://tb.himg.baidu.com/sys/portrait/item/tb.1.sample_avatar?t=123&size=20"
        assertEquals(expected, NativeOfflineTrialImageFiles.avatarUrl("tb.1.sample_avatar?t=123&size=20"))
        assertEquals(NativeOfflineTrialImageFiles.avatarKey(nativeRequest), NativeOfflineTrialImageFiles.avatarKey(expected))
        assertEquals(nativeRequest, NativeOfflineTrialImageFiles.avatarCacheSources(nativeRequest).first())
        assertEquals(expected, NativeOfflineTrialImageFiles.avatarCacheSources("tb.1.sample_avatar?t=123&size=20").first())
        assertNull(NativeOfflineTrialImageFiles.avatarUrl("//example.org/tb.1.sample_avatar?t=123"))
        assertTrue(NativeOfflineTrialImageFiles.avatarCacheSources("//example.org/tb.1.sample_avatar?t=123").isEmpty())
    }

    @Test
    fun barePortraitAndBothHostSizesShareAnArchiveIdentity() {
        val url = requireNotNull(NativeOfflineTrialImageFiles.avatarUrl("tb.1.sample_avatar"))
        val key = NativeOfflineTrialImageFiles.avatarKey(url)
        assertNotNull(key)
        assertEquals(key, NativeOfflineTrialImageFiles.avatarKey("tb.1.sample_avatar"))
        assertEquals(key, NativeOfflineTrialImageFiles.avatarKey("tb.1.sample_avatar?t=1795872896"))
        assertEquals(key, NativeOfflineTrialImageFiles.avatarKey("http://tb.himg.baidu.com/sys/portrait/item/tb.1.sample_avatar?size=2"))
        assertNotEquals(key, NativeOfflineTrialImageFiles.avatarKey("https://tb.himg.baidu.com/sys/portraitn/item/tb.1.other"))
    }

    @Test
    fun successfulOriginalEvidenceStaysInMemoryAndRejectsInvalidCacheLocations() {
        val originals = NativeOfflineViewedOriginals()
        val entry = NativeOfflineViewedOriginals.Entry("a".repeat(64), "image/7", "0".repeat(32))
        assertTrue(originals.record(entry))
        assertEquals(entry, originals.read(entry.imageKey))
        assertFalse(originals.record(entry.copy(imageKey = "../bad")))
        assertFalse(originals.record(entry.copy(relativeDirectory = "image/99")))
        assertFalse(originals.record(entry.copy(md5 = "not-md5")))
        assertEquals(entry, originals.read(entry.imageKey))
    }

    @Test
    fun successfulOriginalMatchesPictureAliasesAndRejectsAmbiguousPostSizes() {
        val originals = NativeOfflineViewedOriginals()
        val entry = NativeOfflineViewedOriginals.Entry(
            "2".repeat(64), "image/11", "a".repeat(32), listOf("3".repeat(64)),
            picId = 301L, postId = 1001L, originalSize = 46842L,
            sourceUrl = "https://tiebapic.baidu.com/forum/pic/item/viewed.jpg?tbpicau=test",
        )
        assertTrue(originals.record(entry))
        assertEquals(entry, originals.read("1".repeat(64), picId = 301L, postId = 1001L))
        assertEquals(entry, originals.read("3".repeat(64)))
        assertEquals(entry.copy(matchedBySize = true), originals.read("5".repeat(64), postId = 1001L, originSize = 46842L))
        // The same picture can appear under a parent and a subpost; only the size fallback depends on post identity.
        assertEquals(entry, originals.read("1".repeat(64), picId = 301L, postId = 2001L))
        assertNull(originals.read("5".repeat(64), postId = 2001L, originSize = 46842L))
        assertTrue(originals.record(entry.copy(imageKey = "4".repeat(64), md5 = "b".repeat(32), alternateKeys = emptyList(), picId = 302L)))
        assertNull(originals.read("5".repeat(64), postId = 1001L, originSize = 46842L))
    }

    @Test
    fun unrelatedHostsAndNonPortraitPathsCannotAccessAvatarFiles() {
        assertNull(NativeOfflineTrialImageFiles.avatarKey("https://tb.himg.baidu.com.example.org/sys/portrait/item/tb.1.sample_avatar"))
        assertNull(NativeOfflineTrialImageFiles.avatarKey("https://tb.himg.baidu.com/sys/portrait/item/%2e%2e"))
        assertNull(NativeOfflineTrialImageFiles.avatarUrl("https://tb.himg.baidu.com/other/tb.1.sample_avatar"))
    }
}
