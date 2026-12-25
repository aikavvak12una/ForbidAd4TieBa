package com.forbidad4tieba.hook

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.MessageQueue
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.ui.InitialScanStart
import java.util.ArrayDeque
import java.util.Locale

internal data class DeferredHookTask(
    val processName: String,
    val phase: String,
    val entry: HookInstallEntry,
    val classLoader: ClassLoader,
)

internal data class DeferredDrainResult(
    val ran: Int,
    val remaining: Int,
    val elapsedNanos: Long,
)

/**
 * Pure queue engine for time-sliced post-launch hook installation.
 * Never holds its lock while executing a hook installer.
 */
internal class DeferredHookQueue(
    private val nanoTime: () -> Long = System::nanoTime,
    private val sliceBudgetNanos: Long = SLICE_BUDGET_NANOS,
    private val executeTask: (DeferredHookTask) -> Unit,
) {
    private val lock = Any()
    private val queue = ArrayDeque<DeferredHookTask>()

    fun enqueue(plan: HookInstallPlan, cl: ClassLoader): Int {
        if (plan.entries.isEmpty()) return 0
        synchronized(lock) {
            for (entry in plan.entries) {
                queue.addLast(DeferredHookTask(plan.processName, plan.phase, entry, cl))
            }
            return queue.size
        }
    }

    fun hasPending(): Boolean = synchronized(lock) { queue.isNotEmpty() }

    fun pendingCount(): Int = synchronized(lock) { queue.size }

    fun drainSlice(): DeferredDrainResult {
        val start = nanoTime()
        var ran = 0
        while (true) {
            val task = synchronized(lock) { queue.pollFirst() } ?: break
            executeTask(task)
            ran++
            if (nanoTime() - start >= sliceBudgetNanos) break
        }
        val remaining = pendingCount()
        return DeferredDrainResult(ran, remaining, nanoTime() - start)
    }

    fun flushAll(): DeferredDrainResult {
        val start = nanoTime()
        var ran = 0
        while (true) {
            val task = synchronized(lock) { queue.pollFirst() } ?: break
            executeTask(task)
            ran++
        }
        return DeferredDrainResult(ran, remaining = 0, elapsedNanos = nanoTime() - start)
    }

    companion object {
        const val SLICE_BUDGET_NANOS = 4_000_000L
    }
}

/**
 * Waits for home to draw and handle focus before consuming idle time. A service-only start
 * still makes progress on a bounded timeout.
 * Flushes pending work synchronously when an activity other than the launcher or home is created.
 */
internal object DeferredHookScheduler {
    private const val NO_HOME_TIMEOUT_MS = 10_000L
    private const val NEXT_SLICE_FALLBACK_DELAY_MS = 80L
    private const val LOGO_ACTIVITY_CLASS = "com.baidu.tieba.LogoActivity"

    private val queue = DeferredHookQueue { task ->
        HookInstaller.installEntry(task.processName, task.phase, task.entry, task.classLoader)
    }
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private var appRef: Application? = null
    private var lifecycleRegistered = false
    private var waitingForHome: InitialScanStart? = null
    private var idleScheduled = false
    private var totalDrained = 0
    private var totalElapsedNanos = 0L

    private val fallbackRunnable = Runnable { runSlice("fallback") }

    private val idleHandler = MessageQueue.IdleHandler { runSlice("idle") }
    private val beginDrain = Runnable {
        waitingForHome?.cancel()
        waitingForHome = null
        if (queue.hasPending() && !idleScheduled) {
            idleScheduled = true
            Looper.myQueue().addIdleHandler(idleHandler)
            mainHandler.postDelayed(fallbackRunnable, NEXT_SLICE_FALLBACK_DELAY_MS)
        }
    }

    private val activityBarrier = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityPreCreated(activity: Activity, savedInstanceState: Bundle?) {
            maybeFlushForActivity(activity)
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
            maybeFlushForActivity(activity)
        }

        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityResumed(activity: Activity) {
            if (idleScheduled || !queue.hasPending() ||
                activity.javaClass.name != StableTiebaHookPoints.MAIN_TAB_ACTIVITY_CLASS) return
            mainHandler.removeCallbacks(beginDrain)
            waitingForHome?.cancel()
            waitingForHome = InitialScanStart.afterFirstFrame(activity.window.decorView) { beginDrain.run() }
        }
        override fun onActivityPaused(activity: Activity) {
            if (waitingForHome == null || activity.javaClass.name != StableTiebaHookPoints.MAIN_TAB_ACTIVITY_CLASS) return
            waitingForHome?.cancel()
            waitingForHome = null
            mainHandler.postDelayed(beginDrain, NO_HOME_TIMEOUT_MS)
        }
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    fun schedule(app: Application, plan: HookInstallPlan, cl: ClassLoader) {
        if (plan.entries.isEmpty()) return
        val pending = queue.enqueue(plan, cl)
        // Both plans are submitted by Application.attach on the main looper.
        if (!lifecycleRegistered) {
            appRef = app
            lifecycleRegistered = true
            app.registerActivityLifecycleCallbacks(activityBarrier)
            mainHandler.postDelayed(beginDrain, NO_HOME_TIMEOUT_MS)
        }
        XposedCompat.logD {
            "[DeferredHookScheduler] queued phase=${plan.phase} added=${plan.entries.size} pending=$pending"
        }
    }

    fun flushIfPending(reason: String) {
        if (!queue.hasPending()) return
        val result = queue.flushAll()
        recordDrain(result)
        cleanupIfEmpty("flush:$reason")
    }

    internal fun shouldBypassFlushForActivity(activityClassName: String): Boolean {
        return activityClassName == StableTiebaHookPoints.MAIN_TAB_ACTIVITY_CLASS ||
            activityClassName == LOGO_ACTIVITY_CLASS
    }

    private fun maybeFlushForActivity(activity: Activity) {
        if (!queue.hasPending()) {
            cleanupIfEmpty("barrier-empty")
            return
        }
        val className = activity.javaClass.name
        if (shouldBypassFlushForActivity(className)) return
        flushIfPending("activity:${activity.javaClass.simpleName}")
    }

    private fun runSlice(source: String): Boolean {
        if (!queue.hasPending()) {
            cleanupIfEmpty(source)
            return false
        }
        val result = queue.drainSlice()
        recordDrain(result)
        if (result.remaining > 0) {
            mainHandler.removeCallbacks(fallbackRunnable)
            mainHandler.postDelayed(fallbackRunnable, NEXT_SLICE_FALLBACK_DELAY_MS)
            return true
        }
        cleanupIfEmpty(source)
        return false
    }

    private fun recordDrain(result: DeferredDrainResult) {
        if (result.ran <= 0) return
        totalDrained += result.ran
        totalElapsedNanos += result.elapsedNanos
    }

    private fun cleanupIfEmpty(trigger: String) {
        if (queue.hasPending()) return
        val appToUnregister = appRef
        appRef = null
        lifecycleRegistered = false
        val drainedCount = totalDrained
        val elapsedNanos = totalElapsedNanos
        totalDrained = 0
        totalElapsedNanos = 0L
        mainHandler.removeCallbacks(beginDrain)
        waitingForHome?.cancel()
        waitingForHome = null
        if (idleScheduled) {
            Looper.myQueue().removeIdleHandler(idleHandler)
            idleScheduled = false
        }
        mainHandler.removeCallbacks(fallbackRunnable)
        appToUnregister?.unregisterActivityLifecycleCallbacks(activityBarrier)
        if (drainedCount > 0) {
            val ms = String.format(Locale.US, "%.1f", elapsedNanos / 1_000_000.0)
            XposedCompat.log(
                "[DeferredHookScheduler] drained count=$drainedCount elapsedMs=$ms trigger=$trigger",
            )
        }
    }
}
