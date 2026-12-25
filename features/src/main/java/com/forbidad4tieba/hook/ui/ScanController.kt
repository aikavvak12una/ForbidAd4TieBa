package com.forbidad4tieba.hook.ui

import android.content.Context
import android.widget.Toast
import com.forbidad4tieba.hook.HookSymbolResolver
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.config.FeatureFailureStore
import com.forbidad4tieba.hook.contracts.Diagnostics
import com.forbidad4tieba.hook.diagnostic.HookSymbolScanDiagnostics
import com.forbidad4tieba.hook.symbol.model.HookSymbols
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import kotlin.concurrent.thread

/** Owns user-triggered scan effects. Host scanning itself only returns data. */
internal object ScanController {
    fun rescan(context: Context, cl: ClassLoader, logger: ScanLogger? = null): HookSymbols {
        FeatureFailureStore.clear(context)
        val symbols = HookSymbolResolver.rescan(context, cl, logger)
        val statusMap = HookSymbolResolver.featureStatusMap(symbols)
        FeatureFailureStore.recordScanFailures(context, symbols, statusMap)
        ConfigManager.applyScanAvailability(context, statusMap, refreshRuntime = true)
        return symbols
    }

    fun recordFailure(failure: Throwable): String {
        val detail = HookSymbolScanDiagnostics.formatScanException(failure)
        FeatureFailureStore.recordRuntimeFailure("scan", "SymbolScan", null, detail, showToast = false)
        Diagnostics.log(failure)
        return UiText.Settings.scanException(detail)
    }

    fun manualRescanAsync(context: Context, classLoader: ClassLoader?) {
        val appCtx = context.applicationContext ?: context
        val cl = classLoader ?: appCtx.classLoader
        if (cl == null) {
            toastOnMain(appCtx, UiText.SymbolResolverToast.CLASSLOADER_UNAVAILABLE)
            return
        }
        toastOnMain(appCtx, UiText.SymbolResolverToast.MANUAL_SCAN_START)

        thread(name = "tbhook-manual-rescan", isDaemon = true) {
            val symbols = try {
                rescan(appCtx, cl)
            } catch (failure: Throwable) {
                toastOnMain(appCtx, recordFailure(failure))
                return@thread
            }
            val versionWarning = ScanMessages.versionWarning(symbols)
            when {
                versionWarning != null -> toastOnMain(appCtx, versionWarning)
                HookSymbolResolver.hasScanErrors(symbols) -> toastOnMain(appCtx, ScanMessages.featureWarning())
                else -> toastOnMain(appCtx, UiText.SymbolResolverToast.MANUAL_SCAN_DONE)
            }
        }
    }

    private fun toastOnMain(context: Context, text: String) {
        try {
            val appCtx = context.applicationContext ?: context
            val handler = android.os.Handler(android.os.Looper.getMainLooper())
            handler.post {
                try {
                    Toast.makeText(appCtx, text, Toast.LENGTH_SHORT).show()
                } catch (t: Throwable) { Diagnostics.logD("HookSymbolResolver: ${t.message}") }
            }
        } catch (t: Throwable) { Diagnostics.logD("HookSymbolResolver: ${t.message}") }
    }
}
