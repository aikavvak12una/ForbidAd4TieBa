package com.forbidad4tieba.hook.feature.ui

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.config.SimpleToggle
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialCurrentPageTargets
import com.forbidad4tieba.hook.ui.ModuleForegroundActivityTracker
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** One bounded, idle-time check per page resume. Unmarked browsing creates no archive session. */
internal class NativeOfflineFavoriteRevisit(
    private val app: Application,
    private val targets: NativeOfflineTrialCurrentPageTargets,
) : Application.ActivityLifecycleCallbacks {
    private val main = Handler(Looper.getMainLooper())
    private class Pending(val page: WeakReference<Activity>, val account: String, val deletionEpoch: Long) {
        var attempts = 0
        var cancelled = false
        lateinit var task: Runnable
    }
    private val pending = WeakHashMap<Activity, Pending>()

    fun register() {
        app.registerActivityLifecycleCallbacks(this)
        NativeOfflineTrial.observeFavoritePagePublished(::onPagePublished)
    }

    private fun onPagePublished() {
        main.post { ModuleForegroundActivityTracker.currentActivity()?.let(::onActivityResumed) }
    }

    override fun onActivityResumed(activity: Activity) {
        cancel(activity)
        if (!enabled() || !targets.isPageActivity(activity)) return
        val account = NativeOfflineTrial.currentAccount() ?: return
        val check = Pending(WeakReference(activity), account, NativeOfflineTrial.archiveDeletionEpoch())
        check.task = Runnable {
            if (!check.cancelled) Looper.myQueue().addIdleHandler {
                inspect(check)
                false
            }
        }
        pending[activity] = check
        main.postDelayed(check.task, 1_500L)
    }

    private fun inspect(check: Pending) {
        if (check.cancelled) return
        val page = check.page.get() ?: return
        if (!enabled() || page.isFinishing || page.isDestroyed ||
            ModuleForegroundActivityTracker.currentActivity() !== page || NativeOfflineTrial.currentAccount() != check.account ||
            NativeOfflineTrial.archiveDeletionEpoch() != check.deletionEpoch) {
            cancel(page)
            return
        }
        try {
            val state = targets.loadedFavorite(page)
            if (state == null && ++check.attempts < 3) {
                main.postDelayed(check.task, 1_500L)
                return
            }
            cancel(page)
            if (state?.marked == true) NativeOfflineTrial.saveCurrentPage(page, state.threadId, check.account)
        } catch (failure: Throwable) {
            cancel(page)
            XposedCompat.logW("[NativeOfflineFavoriteArchive] revisit check failed: ${failure.javaClass.simpleName}")
        }
    }

    private fun enabled() = ConfigManager.snapshot()[SimpleToggle.ARCHIVE_THREAD_ON_FAVORITE]
    private fun cancel(page: Activity) {
        pending.remove(page)?.let { it.cancelled = true; main.removeCallbacks(it.task) }
    }
    override fun onActivityPaused(activity: Activity) = cancel(activity)
    override fun onActivityDestroyed(activity: Activity) = cancel(activity)
    override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
}
