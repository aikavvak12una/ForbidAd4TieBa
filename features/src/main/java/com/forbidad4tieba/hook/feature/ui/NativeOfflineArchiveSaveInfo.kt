package com.forbidad4tieba.hook.feature.ui

import android.content.Context
import android.os.Build
import com.forbidad4tieba.hook.contracts.BuildIdentity
import com.forbidad4tieba.hook.core.XposedCompat
import org.json.JSONObject

/** Environment of an actual archive write, independent of the portable content format. */
internal data class NativeOfflineArchiveSaveInfo(
    val moduleVersionName: String,
    val moduleVersionCode: Int,
    val tiebaVersionName: String?,
    val tiebaVersionCode: Long?,
    val savedAt: Long,
) {
    init {
        require(moduleVersionName.length in 1..128 && moduleVersionCode >= 0 && savedAt >= 0L)
        require(tiebaVersionName == null || tiebaVersionName.length in 1..128)
        require(tiebaVersionCode == null || tiebaVersionCode >= 0L)
    }

    fun sameEnvironment(other: NativeOfflineArchiveSaveInfo?): Boolean = other != null &&
        copy(savedAt = 0L) == other.copy(savedAt = 0L)

    fun toJson(): JSONObject = JSONObject().apply {
        put("moduleVersionName", moduleVersionName)
        put("moduleVersionCode", moduleVersionCode)
        tiebaVersionName?.let { put("tiebaVersionName", it) }
        tiebaVersionCode?.let { put("tiebaVersionCode", it) }
        put("savedAt", savedAt)
    }

    companion object {
        fun fromJson(value: JSONObject): NativeOfflineArchiveSaveInfo = NativeOfflineArchiveSaveInfo(
            value.get("moduleVersionName") as String,
            value.get("moduleVersionCode") as Int,
            if (value.has("tiebaVersionName")) value.get("tiebaVersionName") as String else null,
            if (value.has("tiebaVersionCode")) number(value.get("tiebaVersionCode")) else null,
            number(value.get("savedAt")),
        )

        private fun number(value: Any): Long = when (value) {
            is Int -> value.toLong()
            is Long -> value
            else -> error("Invalid archive save time or version code")
        }

        // Called once by the archive worker after a save visit starts, never by browsing hooks.
        @Suppress("DEPRECATION")
        fun capture(context: Context): NativeOfflineArchiveSaveInfo {
            val module = BuildIdentity.current
            val host = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }
                .onFailure { XposedCompat.logW("[NativeOfflineArchive] host save version unavailable: ${it.javaClass.simpleName}") }
                .getOrNull()
            return NativeOfflineArchiveSaveInfo(module.versionName, module.versionCode,
                host?.versionName?.takeIf(String::isNotBlank),
                host?.let { if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else it.versionCode.toLong() }, 0L)
        }
    }
}
