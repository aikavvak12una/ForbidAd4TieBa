package com.forbidad4tieba.hook.feature.ad

import com.forbidad4tieba.hook.config.TestPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

class BlockCountStatsTest {
    @Test
    fun recordingAtTheCounterLimitSaturatesAndRemainsFlushable() = withPendingCounts { ad, custom ->
        val context = BlockCountTestContext.create()
        ad.set(Long.MAX_VALUE - 1)
        custom.set(Long.MAX_VALUE - 1)
        BlockCountStats.recordAdOnce(Any(), 3)
        BlockCountStats.recordCustomPost(3)
        val expected = BlockCountStats.Snapshot(Long.MAX_VALUE, Long.MAX_VALUE)
        assertEquals(expected, BlockCountStats.snapshot(context))
        assertTrue(BlockCountStats.flush(context.preferences.prefs))
        assertEquals(Long.MAX_VALUE, context.preferences.values["block_stats_ad_total"])
        assertEquals(Long.MAX_VALUE, context.preferences.values["block_stats_custom_post_total"])
    }

    @Test
    fun failedCommitRestorationSaturatesWithCountsRecordedDuringTheWrite() = withPendingCounts { ad, custom ->
        val context = BlockCountTestContext.create()
        ad.set(Long.MAX_VALUE - 1)
        custom.set(Long.MAX_VALUE - 1)
        var succeed = false
        context.preferences = TestPreferences(mutableMapOf(),
            readMethods = setOf("getLong"), editorMethods = setOf("putLong", "commit", "apply"),
            onCommit = {
                if (!succeed) {
                    BlockCountStats.recordAdOnce(Any(), 3)
                    BlockCountStats.recordCustomPost(3)
                }
                succeed
            })
        try {
            assertFalse(BlockCountStats.flush(context.preferences.prefs))
            assertEquals(BlockCountStats.Snapshot(Long.MAX_VALUE, Long.MAX_VALUE), BlockCountStats.snapshot(context))
            succeed = true
            assertTrue(BlockCountStats.flush(context.preferences.prefs))
            assertEquals(Long.MAX_VALUE, context.preferences.values["block_stats_ad_total"])
            assertEquals(Long.MAX_VALUE, context.preferences.values["block_stats_custom_post_total"])
        } finally {
            succeed = true
            BlockCountStats.flush(context.preferences.prefs)
        }
    }

    @Test
    fun explicitFlushSavesPendingBatchesOnceAndAnIdleFlushDoesNotWrite() {
        val context = BlockCountTestContext.create()
        assertTrue(BlockCountStats.flush(context.preferences.prefs))
        val before = BlockCountStats.snapshot(context)
        val writes = context.preferences.writes
        val batch = Any()
        BlockCountStats.recordAdOnce(batch, 3)
        BlockCountStats.recordAdOnce(batch, 3)
        BlockCountStats.recordAdOnce(null, 3)
        BlockCountStats.recordAdOnce(Any(), 0)
        BlockCountStats.recordCustomPost(2)
        assertEquals(writes, context.preferences.writes)
        assertEquals(before.copy(adCount = before.adCount + 3, customPostCount = before.customPostCount + 2),
            BlockCountStats.snapshot(context))

        assertTrue(BlockCountStats.flush(context.preferences.prefs))
        assertEquals(writes + 1, context.preferences.writes)
        assertEquals(before.adCount + 3, context.preferences.values["block_stats_ad_total"])
        assertEquals(before.customPostCount + 2, context.preferences.values["block_stats_custom_post_total"])
        assertTrue(BlockCountStats.flush(context.preferences.prefs))
        assertEquals(writes + 1, context.preferences.writes)
    }

    @Test
    fun failedCommitRestoresVisibleCountsAndRetryPersistsExactlyOnce() {
        val context = BlockCountTestContext.create()
        assertTrue(BlockCountStats.flush(context.preferences.prefs))
        val before = BlockCountStats.snapshot(context)
        var succeed = false
        context.preferences = TestPreferences(context.preferences.values,
            readMethods = setOf("getLong"), editorMethods = setOf("putLong", "commit", "apply"),
            onCommit = { succeed })
        BlockCountStats.recordAdOnce(Any())
        BlockCountStats.recordCustomPost()
        val expected = before.copy(adCount = before.adCount + 1, customPostCount = before.customPostCount + 1)
        assertFalse(BlockCountStats.flush(context.preferences.prefs))
        assertEquals(expected, BlockCountStats.snapshot(context))
        assertEquals(before.adCount, context.preferences.values["block_stats_ad_total"])
        succeed = true
        assertTrue(BlockCountStats.flush(context.preferences.prefs))
        assertEquals(expected, BlockCountStats.snapshot(context))
        assertEquals(expected.adCount, context.preferences.values["block_stats_ad_total"])
        assertEquals(expected.customPostCount, context.preferences.values["block_stats_custom_post_total"])
    }

    private fun withPendingCounts(block: (AtomicLong, AtomicLong) -> Unit) {
        val ad = BlockCountStats::class.java.getDeclaredField("pendingAdCount").apply { isAccessible = true }
            .get(null) as AtomicLong
        val custom = BlockCountStats::class.java.getDeclaredField("pendingCustomPostCount").apply { isAccessible = true }
            .get(null) as AtomicLong
        val previousAd = ad.getAndSet(0L)
        val previousCustom = custom.getAndSet(0L)
        try {
            block(ad, custom)
        } finally {
            ad.set(previousAd)
            custom.set(previousCustom)
        }
    }
}
