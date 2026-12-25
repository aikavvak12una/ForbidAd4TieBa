package com.forbidad4tieba.hook.ui

import android.app.Activity
import com.forbidad4tieba.hook.core.XposedCompat
import java.lang.ref.WeakReference

/** Main process only. Showing a dialog inside onResume gives it input focus
 * while the host may still spend several seconds laying out the first feed. */
internal object InitialScanDialogInstaller {
    private var installed = false

    fun ensureInstalled(show: (Activity) -> Unit) {
        if (installed) return
        installed = true

        val listener = object : (Activity) -> Unit {
            // A transient activity can disappear without ever drawing its window.
            private var pending: WeakReference<InitialScanStart>? = null

            override fun invoke(activity: Activity) {
                pending?.get()?.cancel()
                val decor = activity.window?.decorView ?: return
                val task = InitialScanStart.afterFirstFrame(decor) {
                    if (ModuleForegroundActivityTracker.currentActivity() !== activity) return@afterFirstFrame
                    try {
                        show(activity)
                        ModuleForegroundActivityTracker.removeResumeListener(this)
                    } catch (failure: RuntimeException) {
                        XposedCompat.logW("[InitialScanDialogInstaller] show failed: ${failure.javaClass.simpleName}")
                    }
                }
                pending = WeakReference(task)
            }
        }
        ModuleForegroundActivityTracker.addResumeListener(listener)
        ModuleForegroundActivityTracker.currentActivity()?.let(listener)
    }
}
