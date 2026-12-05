package com.forbidad4tieba.hook.feature.ui

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import java.util.UUID

internal class NativeOfflineTrialVisit(
    private val app: Application,
    private val intent: Intent,
    private val onAttached: (Activity) -> Unit,
    private val onExit: () -> Unit,
    private val onAbandoned: () -> Unit,
) : Application.ActivityLifecycleCallbacks {
    private val main = Handler(Looper.getMainLooper())
    private val token = UUID.randomUUID().toString()
    private val timeout = Runnable { abandon() }
    private var page: Activity? = null
    private var registered = false
    private var released = false

    fun attach(source: Activity) {
        checkMain()
        if (registered || released) return
        try {
            require(source.intent === intent && !source.isFinishing && !source.isDestroyed)
            intent.putExtra(MARKER, token)
            app.registerActivityLifecycleCallbacks(this)
            registered = true
            onActivityCreated(source, null)
        } catch (_: Throwable) {
            abandon()
        }
    }

    fun cancel() {
        checkMain()
        release()
    }

    fun owns(activity: Activity): Boolean = !released && activity.intent?.getStringExtra(MARKER) == token

    override fun onActivityCreated(activity: Activity, state: Bundle?) {
        if (page != null || !owns(activity)) return
        page = activity
        main.removeCallbacks(timeout)
        runCatching { onAttached(activity) }.onFailure { abandon() }
    }

    override fun onActivityDestroyed(activity: Activity) {
        if (released || activity !== page) return
        page = null
        if (activity.isChangingConfigurations) {
            main.postDelayed(timeout, ATTACH_TIMEOUT_MS)
        } else {
            release()
            runCatching { onExit() }
        }
    }

    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit

    private fun abandon() {
        if (released) return
        release()
        runCatching { onAbandoned() }
    }

    private fun release() {
        if (released) return
        released = true
        if (intent.getStringExtra(MARKER) == token) intent.removeExtra(MARKER)
        page = null
        main.removeCallbacks(timeout)
        if (registered) {
            registered = false
            runCatching { app.unregisterActivityLifecycleCallbacks(this) }
        }
    }

    private fun checkMain() {
        check(Looper.myLooper() == Looper.getMainLooper())
    }

    private companion object {
        const val MARKER = "com.forbidad4tieba.hook.native_offline_trial_visit"
        const val ATTACH_TIMEOUT_MS = 8_000L
    }
}
