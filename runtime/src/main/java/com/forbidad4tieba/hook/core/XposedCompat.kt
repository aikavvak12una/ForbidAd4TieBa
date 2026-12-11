package com.forbidad4tieba.hook.core

import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Executable
import java.util.concurrent.ConcurrentHashMap

/**
 * Holds the API 102 module lifecycle object and shared Xposed helpers.
 *
 * Feature hooks install through the owned runtime boundary:
 * ```
 * XposedCompat.interceptHook("FeatureId", method) { chain ->
 *     // chain.thisObject, chain.args and chain.proceed(args) are available here.
 * }
 * ```
 *
 * This object centralizes:
 * - module reference management
 * - structured logging
 * - entry into the owned hook runtime
 */
object XposedCompat {
    private const val MODULE_LOG_TAG = "TbHook"

    @Volatile
    var module: XposedModule? = null
        private set

    private val installInfoOnce = ConcurrentHashMap.newKeySet<String>()

    fun attachModule(xposedModule: XposedModule) {
        module = xposedModule
    }

    fun interceptHook(
        featureId: String,
        executable: Executable,
        hooker: XposedInterface.Hooker,
    ): XposedInterface.HookHandle? {
        val mod = module ?: run {
            log("[XposedCompat] hook skipped, module unavailable: feature=$featureId")
            return null
        }
        return RuntimeHooks.builder(mod, executable, featureId, "entry").intercept(hooker)
    }

    // Logging.

    fun log(msg: String) {
        if (isSuccessfulHookInstallLog(msg)) {
            if (!installInfoOnce.add(msg)) return
            android.util.Log.println(android.util.Log.INFO, MODULE_LOG_TAG, msg)
            module?.log(android.util.Log.INFO, MODULE_LOG_TAG, msg)
            return
        }
        if (isStaticDispatchLog(msg)) {
            return
        }
        if (!isReleaseKeyInfo(msg)) return
        android.util.Log.i(MODULE_LOG_TAG, msg)
        module?.log(android.util.Log.INFO, MODULE_LOG_TAG, msg)
    }

    fun logD(msg: String) = Unit

    inline fun logD(msg: () -> String) = Unit

    fun logW(msg: String) {
        android.util.Log.w(MODULE_LOG_TAG, msg)
        module?.log(android.util.Log.WARN, MODULE_LOG_TAG, msg)
    }

    fun log(t: Throwable) {
        val summary = "${t.javaClass.name}: ${t.message.orEmpty()}"
        android.util.Log.e(MODULE_LOG_TAG, summary)
        module?.log(android.util.Log.ERROR, MODULE_LOG_TAG, summary)
    }

    private fun isSuccessfulHookInstallLog(msg: String): Boolean {
        if (msg.contains("FAILED", ignoreCase = true) || msg.contains("no hooks installed", ignoreCase = true)) {
            return false
        }
        return msg.contains("hook INSTALLED", ignoreCase = true) ||
            msg.contains("hooks INSTALLED", ignoreCase = true)
    }

    private fun isStaticDispatchLog(msg: String): Boolean {
        return msg.contains("All static hooks dispatched", ignoreCase = true)
    }

    private fun isReleaseKeyInfo(msg: String): Boolean {
        return msg.contains("[CustomPostModelScoreStats] auto percentile effective", ignoreCase = true) ||
            msg.contains("failed", ignoreCase = true) ||
            msg.contains("error", ignoreCase = true) ||
            msg.contains("exception", ignoreCase = true) ||
            msg.contains("abort", ignoreCase = true) ||
            msg.contains("unsupported", ignoreCase = true) ||
            msg.contains("unavailable", ignoreCase = true)
    }

}
