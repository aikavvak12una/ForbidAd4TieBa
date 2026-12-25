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
    private var activeRequest: Any? = null

    fun launch(activity: Activity, onSelected: (Uri) -> Unit) {
        launchSelection(
            activity = activity,
            tag = "SettingsBackup",
            intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(SettingsBackup.MIME_TYPE, "application/zip", "application/x-zip-compressed", "application/octet-stream", "text/plain"))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },
            onSelected = onSelected,
        )
    }

    fun create(activity: Activity, fileName: String, onSelected: (Uri) -> Unit) {
        launchSelection(
            activity = activity,
            tag = "NativeOfflineTrial",
            intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/zip"
                putExtra(Intent.EXTRA_TITLE, fileName)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            },
            onSelected = onSelected,
        )
    }

    fun openArchive(activity: Activity, onSelected: (Uri) -> Unit) {
        launchSelection(
            activity = activity,
            tag = "NativeOfflineTrial",
            intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },
            onSelected = onSelected,
        )
    }

    private fun launchSelection(
        activity: Activity,
        tag: String,
        intent: Intent,
        onSelected: (Uri) -> Unit,
    ) {
        if (activeRequest != null) return
        val selection = Selection(activity, REQUEST_BASE + nextRequest, tag, intent, onSelected)
        nextRequest = (nextRequest + 1) % REQUEST_COUNT
        activeRequest = selection.token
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
        private val tag: String,
        private val intent: Intent,
        private val onSelected: (Uri) -> Unit,
    ) : Application.ActivityLifecycleCallbacks {
        val token = Any()
        private var handle: XposedInterface.HookHandle? = null

        @Suppress("DEPRECATION")
        fun open() {
            val module = checkNotNull(XposedCompat.module)
            val callback = checkNotNull(generateSequence<Class<*>>(owner.javaClass) { it.superclass }
                .takeWhile(Activity::class.java::isAssignableFrom)
                .firstNotNullOfOrNull { type ->
                    MemberAccess.findMethodOrNull(type, "onActivityResult", Integer.TYPE, Integer.TYPE, Intent::class.java)
                })
            handle = RuntimeHooks.builder(module, callback, tag, "selectDocument").intercept { chain ->
                if (activeRequest !== token || chain.thisObject !== owner || chain.args.getOrNull(0) != requestCode) {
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
            owner.startActivityForResult(intent, requestCode)
        }

        fun close() {
            if (activeRequest !== token) return
            activeRequest = null
            owner.application.unregisterActivityLifecycleCallbacks(this)
            handle?.let { installed ->
                runCatching { installed.unhook() }.onFailure { failure ->
                    XposedCompat.logW("[$tag] picker unhook failed: ${failure.javaClass.simpleName}")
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
