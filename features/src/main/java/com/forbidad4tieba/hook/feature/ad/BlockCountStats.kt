package com.forbidad4tieba.hook.feature.ad

import android.content.Context
import android.content.SharedPreferences
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.core.XposedCompat
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

internal object BlockCountStats {
    private const val KEY_AD_TOTAL = "block_stats_ad_total"
    private const val KEY_CUSTOM_POST_TOTAL = "block_stats_custom_post_total"
    private const val FLUSH_DELAY_MS = 2000L

    private val pendingAdCount = AtomicLong(0L)
    private val pendingCustomPostCount = AtomicLong(0L)
    private val flushScheduled = AtomicBoolean(false)
    private val fileLock = Any()
    private val persistence = StatsPersistenceState()

    private val executor: ScheduledExecutorService by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "tbhook-block-count-stats").apply {
                isDaemon = true
            }
        }
    }

    fun recordAd(count: Int = 1) {
        record(count, pendingAdCount)
    }

    fun recordCustomPost(count: Int = 1) {
        record(count, pendingCustomPostCount)
    }

    fun snapshot(context: Context): Snapshot = synchronized(fileLock) {
        val stored = persistedCounts(ConfigManager.getModuleStatePrefs(context))
        Snapshot(
            adCount = addCount(stored.adCount, pendingAdCount.get()),
            customPostCount = addCount(stored.customPostCount, pendingCustomPostCount.get()),
        )
    }

    fun prepareBackupRestore(context: Context, counts: Snapshot): Pair<SharedPreferences.Editor, SharedPreferences.Editor> {
        check(ConfigManager.getAppContext() == null) { "Counts must be restored before initialization" }
        val prefs = ConfigManager.getModuleStatePrefs(context)
        val previous = prefs.edit()
        for (key in listOf(KEY_AD_TOTAL, KEY_CUSTOM_POST_TOTAL)) {
            if (prefs.contains(key)) previous.putLong(key, prefs.getLong(key, 0L)) else previous.remove(key)
        }
        return editCounts(prefs, counts) to previous
    }

    private fun persistedCounts(prefs: SharedPreferences): Snapshot = Snapshot(
        prefs.getLong(KEY_AD_TOTAL, 0L).coerceAtLeast(0L),
        prefs.getLong(KEY_CUSTOM_POST_TOTAL, 0L).coerceAtLeast(0L),
    )

    private fun editCounts(prefs: SharedPreferences, counts: Snapshot): SharedPreferences.Editor = prefs.edit()
        .putLong(KEY_AD_TOTAL, counts.adCount)
        .putLong(KEY_CUSTOM_POST_TOTAL, counts.customPostCount)

    private fun addCount(total: Long, delta: Long): Long = total + delta.coerceAtMost(Long.MAX_VALUE - total)

    private fun record(count: Int, pending: AtomicLong) {
        if (count <= 0) return
        pending.addAndGet(count.toLong())
        if (ConfigManager.getAppContext() != null && !isPersistenceDisabled()) scheduleFlush()
    }

    private fun scheduleFlush() {
        if (!flushScheduled.compareAndSet(false, true)) return
        executor.schedule({
            try {
                flushPending()
            } finally {
                flushScheduled.set(false)
                if (hasPending() && !isPersistenceDisabled()) scheduleFlush()
            }
        }, FLUSH_DELAY_MS, TimeUnit.MILLISECONDS)
    }

    private fun flushPending() {
        val context = ConfigManager.getAppContext() ?: return
        synchronized(fileLock) {
            if (persistence.disabled) return
            val adDelta = pendingAdCount.getAndSet(0L)
            val customPostDelta = pendingCustomPostCount.getAndSet(0L)
            if (adDelta <= 0L && customPostDelta <= 0L) return
            val persisted = try {
                val prefs = ConfigManager.getModuleStatePrefs(context)
                val previous = persistedCounts(prefs)
                val next = Snapshot(addCount(previous.adCount, adDelta), addCount(previous.customPostCount, customPostDelta))
                val committed = editCounts(prefs, next).commit()
                if (!committed) editCounts(prefs, previous).apply()
                committed
            } catch (failure: Exception) {
                XposedCompat.logW("[BlockCountStats] flush exception: ${failure.message}")
                false
            }
            if (persisted) {
                persistence.succeeded()
                return
            }

            persistence.failed()
            if (persistence.failureCount >= persistence.failureLimit) {
                restorePending(adDelta, customPostDelta)
                XposedCompat.logW(
                    "[BlockCountStats] persistence disabled after " +
                        "${persistence.failureCount} consecutive failures"
                )
            } else {
                restorePending(adDelta, customPostDelta)
                XposedCompat.logW(
                    "[BlockCountStats] flush failed " +
                        "(${persistence.failureCount}/${persistence.failureLimit})"
                )
            }
        }
    }

    private fun restorePending(adDelta: Long, customPostDelta: Long) {
        if (adDelta > 0L) pendingAdCount.addAndGet(adDelta)
        if (customPostDelta > 0L) pendingCustomPostCount.addAndGet(customPostDelta)
    }

    private fun hasPending(): Boolean {
        return pendingAdCount.get() > 0L || pendingCustomPostCount.get() > 0L
    }

    private fun isPersistenceDisabled(): Boolean {
        return persistence.disabled
    }

    data class Snapshot(
        val adCount: Long,
        val customPostCount: Long,
    )
}
