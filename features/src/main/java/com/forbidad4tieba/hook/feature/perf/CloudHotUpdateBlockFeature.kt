package com.forbidad4tieba.hook.feature.perf

import android.content.Context
import com.forbidad4tieba.hook.FeatureDefinition
import com.forbidad4tieba.hook.FeaturePhase
import com.forbidad4tieba.hook.FeatureProcess
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.contract.CloudHotUpdateContract
import com.forbidad4tieba.hook.symbol.contract.CloudHotUpdateTargets
import io.github.libxposed.api.XposedInterface
import java.io.File
import java.lang.reflect.Method

internal object EarlyCloudHotUpdateGate {
    @Volatile
    private var earlyEnabled: Boolean = false

    fun publishEarly(enabled: Boolean) {
        earlyEnabled = enabled
    }

    fun shouldBlockTitanLoad(): Boolean =
        if (ConfigManager.isInitialized()) ConfigManager.snapshot().isCloudHotUpdateBlocked
        else earlyEnabled
}

internal object CloudHotUpdateCleaner {
    private const val TITAN_DIR = "titan"
    private const val TITAN_HEAD_FILE = "head"
    private const val TITAN_PATCHES_DIR = "patches"
    private const val PMS_DIR = "pms"

    /**
     * Idempotently removes installed Titan hotfix patches and PMS downloaded packages.
     * Safe to invoke before Application.attach completes; no-op when directories are absent.
     */
    fun cleanInstalledHotUpdates(context: Context): Int {
        val dataDir = context.applicationInfo?.dataDir?.let(::File)
        val filesDir = runCatching { context.filesDir }.getOrNull()
        return cleanDirectories(dataDir = dataDir, filesDir = filesDir)
    }

    internal fun cleanDirectories(dataDir: File?, filesDir: File?): Int {
        var removedCount = 0
        if (dataDir != null) {
            val titanDir = File(dataDir, TITAN_DIR)
            removedCount += deleteQuietly(File(titanDir, TITAN_HEAD_FILE))
            removedCount += deleteQuietly(File(titanDir, TITAN_PATCHES_DIR))
        }
        if (filesDir != null) {
            val pmsDir = File(filesDir, PMS_DIR)
            if (pmsDir.isDirectory) {
                pmsDir.listFiles()?.forEach { child ->
                    removedCount += deleteQuietly(child)
                }
            }
        }
        return removedCount
    }

    private fun deleteQuietly(target: File): Int {
        if (!target.exists()) return 0
        return if (runCatching { target.deleteRecursively() }.getOrDefault(false)) 1 else 0
    }
}

/**
 * Installed in STATIC phase so Titan's LoaderManager.load() inside TiebaBaseApplication.attachBaseContext
 * is intercepted before Application.attach returns.
 */
internal val CloudHotUpdateEarlyTitanFeature = FeatureDefinition.observed(
    id = "CloudHotUpdateEarlyTitanHook",
    phase = FeaturePhase.STATIC,
    process = FeatureProcess.MAIN,
) { cl, _ ->
    val targets = CloudHotUpdateContract.resolveEarlyTitanLoadTargets(cl).methods()
    val api = XposedCompat.module ?: return@observed
    if (targets.isNotEmpty()) {
        CloudHotUpdateBlockHook.installTitanLoad(api, targets) {
            EarlyCloudHotUpdateGate.shouldBlockTitanLoad()
        }
    }
}

internal val CloudHotUpdateBlockFeature = FeatureDefinition.observed(
    id = "CloudHotUpdateBlockHook",
    phase = FeaturePhase.POST_ATTACH,
    process = FeatureProcess.MAIN,
    enabled = { it.isCloudHotUpdateBlocked },
    deferAfterLaunch = false,
) { cl, _ ->
    val targets = CloudHotUpdateContract.resolveRuntimeTargets(cl, symbols)
    val api = XposedCompat.module ?: return@observed
    if (!targets.isEmpty()) {
        CloudHotUpdateBlockHook.installRuntime(api, targets) {
            ConfigManager.snapshot().isCloudHotUpdateBlocked
        }
    }
}

internal object CloudHotUpdateBlockHook {
    internal const val TITAN_LOAD_STATE_ERROR_NOPATCH = -1

    fun installTitanLoad(
        api: XposedInterface,
        targets: List<Method>,
        enabled: () -> Boolean,
    ) {
        for (method in targets) {
            RuntimeHooks.builder(api, method, "CloudHotUpdateBlockHook", "titanLoad").intercept { chain ->
                if (enabled()) TITAN_LOAD_STATE_ERROR_NOPATCH else chain.proceed()
            }
        }
    }

    fun installRuntime(
        api: XposedInterface,
        targets: CloudHotUpdateTargets,
        enabled: () -> Boolean,
    ) {
        if (!enabled()) return
        val points = listOfNotNull(
            targets.pmsGetPostData?.let { "pmsGetPostData" to it },
            targets.pmsProcessServiceData?.let { "pmsProcessServiceData" to it },
            targets.pmsRequestTaskRun?.let { "pmsRequestTaskRun" to it },
            targets.pmsDownloadStart?.let { "pmsDownloadStart" to it },
            targets.titanInstallPatch?.let { "titanInstallPatch" to it },
            targets.h5OfflineDownload?.let { "h5OfflineDownload" to it },
            targets.h5OfflineFetch?.let { "h5OfflineFetch" to it },
        )
        for ((pointName, method) in points) {
            RuntimeHooks.builder(api, method, "CloudHotUpdateBlockHook", pointName).intercept { chain ->
                if (enabled()) null else chain.proceed()
            }
        }
    }
}
