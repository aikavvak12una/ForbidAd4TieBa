package com.forbidad4tieba.hook.ui.settings

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.forbidad4tieba.hook.config.backup.SettingsBackup
import com.forbidad4tieba.hook.contracts.MemberAccess
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import io.github.libxposed.api.XposedInterface

internal object BackupDocumentPicker {
    private const val REQUEST_BASE = 0xFA40
    private const val REQUEST_COUNT = 64
    private var nextRequest = 0
    private var active: Selection? = null

    fun launch(activity: Activity, onSelected: (Uri) -> Unit) {
        if (active != null) return
        val selection = Selection(activity, REQUEST_BASE + nextRequest, onSelected)
        nextRequest = (nextRequest + 1) % REQUEST_COUNT
        active = selection
        try {
            selection.open()
        } catch (failure: Throwable) {
            selection.close()
            throw failure
        }
    }

    private class Selection(
        private val owner: Activity,
        private val requestCode: Int,
        private val onSelected: (Uri) -> Unit,
    ) : Application.ActivityLifecycleCallbacks {
        private var handle: XposedInterface.HookHandle? = null

        @Suppress("DEPRECATION")
        fun open() {
            val module = checkNotNull(XposedCompat.module)
            val callback = checkNotNull(generateSequence<Class<*>>(owner.javaClass) { it.superclass }
                .takeWhile(Activity::class.java::isAssignableFrom)
                .firstNotNullOfOrNull { type ->
                    MemberAccess.findMethodOrNull(type, "onActivityResult", Integer.TYPE, Integer.TYPE, Intent::class.java)
                })
            handle = RuntimeHooks.builder(module, callback, "SettingsBackup", "selectDocument").intercept { chain ->
                if (active !== this || chain.thisObject !== owner || chain.args.getOrNull(0) != requestCode) {
                    return@intercept chain.proceed()
                }
                val uri = if (chain.args.getOrNull(1) == Activity.RESULT_OK) {
                    (chain.args.getOrNull(2) as? Intent)?.data
                } else {
                    null
                }
                val result = try {
                    chain.proceed()
                } finally {
                    close()
                }
                if (uri != null) Handler(Looper.getMainLooper()).post {
                    if (!owner.isFinishing && !owner.isDestroyed) onSelected(uri)
                }
                result
            }
            owner.application.registerActivityLifecycleCallbacks(this)
            owner.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(SettingsBackup.MIME_TYPE, "application/octet-stream", "text/plain"))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, requestCode)
        }

        fun close() {
            if (active !== this) return
            active = null
            owner.application.unregisterActivityLifecycleCallbacks(this)
            handle?.let { installed ->
                runCatching { installed.unhook() }.onFailure { failure ->
                    XposedCompat.logW("[SettingsBackup] picker unhook failed: ${failure.javaClass.simpleName}")
                }
            }
            handle = null
        }

        override fun onActivityDestroyed(activity: Activity) {
            if (activity === owner) close()
        }
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    }
}
