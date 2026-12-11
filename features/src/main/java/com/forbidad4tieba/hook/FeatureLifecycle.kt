package com.forbidad4tieba.hook

import com.forbidad4tieba.hook.config.SettingsDiagnostics
import com.forbidad4tieba.hook.symbol.contract.*

import com.forbidad4tieba.hook.contracts.BuildIdentity
import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.config.FirstInstallWarningState
import com.forbidad4tieba.hook.config.ModuleUserDataCleaner
import com.forbidad4tieba.hook.config.SettingsSnapshot
import com.forbidad4tieba.hook.config.backup.SettingsBackup
import com.forbidad4tieba.hook.core.Constants
import com.forbidad4tieba.hook.core.DetailedLogSession
import com.forbidad4tieba.hook.core.TitanRuntimeState
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.feature.ad.CustomPostModelScoreStats
import com.forbidad4tieba.hook.feature.perf.CloudHotUpdateCleaner
import com.forbidad4tieba.hook.feature.perf.EarlyCloudHotUpdateGate
import com.forbidad4tieba.hook.feature.signin.AutoSignInManager
import com.forbidad4tieba.hook.feature.ui.AutoRefreshHook
import com.forbidad4tieba.hook.ui.AboutInfoManager
import com.forbidad4tieba.hook.ui.FirstInstallWarningInstaller
import com.forbidad4tieba.hook.ui.ModuleForegroundActivityTracker
import com.forbidad4tieba.hook.ui.UiText
import com.forbidad4tieba.hook.ui.settings.SettingsScanController
import com.forbidad4tieba.hook.symbol.model.HookSymbols

internal class FeatureLifecycle(private val detach: () -> Unit) : HookLifecycle {
    private data class SymbolLoadResult(
        val symbols: HookSymbols,
        val pendingScan: Boolean,
    )

    @Volatile private var sAppContext: Context? = null
    @Volatile private var sAttachHookInstalled = false
    @Volatile private var sStaticHooksInstalled = false
    @Volatile private var sPostAttachStaticHooksInstalled = false
    @Volatile private var sSymbolHooksInstalled = false
    @Volatile private var sTitanStartupLogged = false
    private var sResetChecked = false
    private var sPendingReset: ModuleUserDataCleaner.Result? = null
    private var sPendingRestore: SettingsBackup.RestoreResult? = null
    private var processName: String = ""

    override fun onModuleLoaded(processName: String) {
        this.processName = processName
        XposedCompat.log("[MainHook] onModuleLoaded: process=${processName}")
    }

    override fun onPackageLoaded(packageName: String, defaultClassLoader: ClassLoader) {
        XposedCompat.log("[MainHook] onPackageLoaded: pkg=${packageName}, cl=${defaultClassLoader}")

        if (packageName != Constants.TARGET_PACKAGE) return
        // Titan patch loading only runs in the main process.
        if (!HookProcess.isMain(processName)) return
        // Install before Application.attach so Titan patch loading can be blocked early.
    }

    override fun onPackageReady(packageName: String, classLoader: ClassLoader) {
        XposedCompat.log("[MainHook] onPackageReady: pkg=${packageName}, process=$processName")

        if (packageName == HookProcess.SYSTEM_UI_PACKAGE && HookProcess.isSystemUi(processName)) {
            // System splash screens precede the host Application. No host bootstrap or scan here.
            installStaticHooks(classLoader)
            return
        }

        if (packageName != Constants.TARGET_PACKAGE) {
            XposedCompat.log("[MainHook] onPackageReady: SKIP - non-target package (${packageName})")
            return
        }
        if (!isTargetProcess(processName)) {
            XposedCompat.log("[MainHook] onPackageReady: SKIP - non-target process ($processName)")
            detach()
            return
        }
        if (!shouldHandleProcess(processName)) {
            XposedCompat.logD("[MainHook] onPackageReady: SKIP - process not in hook whitelist ($processName)")
            detach()
            return
        }
        val cl = classLoader
        XposedCompat.log("[MainHook] onPackageReady: using app classloader=$cl")

        handleLoadPackage(packageName, cl)
    }

    private fun handleLoadPackage(packageName: String, cl: ClassLoader) {
        XposedCompat.log("[MainHook] handleLoadPackage: pkg=$packageName, cl=$cl")
        installStaticHooks(cl)

        if (!shouldInstallAttachHook(processName)) {
            XposedCompat.logD("[MainHook] Application.attach hook skipped by process whitelist: $processName")
            return
        }

        installApplicationAttachHook(cl)
    }

    private fun installStaticHooks(cl: ClassLoader) {
        val staticPlan = FeatureCatalog.staticPlan(processName)
        if (staticPlan.isEmpty()) {
            XposedCompat.logD("[MainHook] static hook plan empty for process=$processName, skip")
        } else if (markStaticHooksInstalled()) {
            try {
                XposedCompat.log("[MainHook] initialized. version=${BuildIdentity.current.versionName}(${BuildIdentity.current.versionCode})")
                HookInstaller.install(staticPlan, cl)
                XposedCompat.log("[MainHook] All static hooks dispatched.")
            } catch (t: Throwable) {
                synchronized(this) { sStaticHooksInstalled = false }
                XposedCompat.log("[MainHook] static hook install FAILED: ${t.message}")
                XposedCompat.log(t)
            }
        } else {
            XposedCompat.log("[MainHook] static hooks already installed, skip duplicate install")
        }
    }

    private fun installApplicationAttachHook(cl: ClassLoader) {
        if (!markAttachHookInstalled()) {
            XposedCompat.log("[MainHook] Application.attach hook already installed, skip")
            return
        }

        try {
            val attachMethod = android.app.Application::class.java
                .getDeclaredMethod("attach", Context::class.java)
            attachMethod.isAccessible = true
            XposedCompat.log("[MainHook] Application.attach method found, installing hook...")

            XposedCompat.interceptHook("MainHook.ApplicationAttach", attachMethod) { chain ->
                XposedCompat.log("[MainHook] > Application.attach INTERCEPTED, thisObj=${chain.thisObject?.javaClass?.name}")
                val result = attachWithPreparedData(chain.args.getOrNull(0) as? Context) { chain.proceed() }
                XposedCompat.log("[MainHook] > Application.attach proceed() returned")

                val app = chain.thisObject as? Application
                if (app == null) {
                    XposedCompat.log("[MainHook] > Symbol hooks skipped: app=false")
                } else {
                    handleApplicationReady(app, cl)
                }

                result
            }
            XposedCompat.log("[MainHook] Application.attach hook INSTALLED")
        } catch (t: Throwable) {
            synchronized(this) { sAttachHookInstalled = false }
            XposedCompat.log("[MainHook] FAILED to hook Application.attach: ${t.message}")
            XposedCompat.log(t)
        }
    }

    /** Application.attach runs on the main thread; early host readers must see reset preferences. */
    private inline fun <T> attachWithPreparedData(context: Context?, attachHost: () -> T): T {
        if (!sResetChecked && HookProcess.isMain(processName) && context != null) {
            sResetChecked = true
            sPendingReset = ModuleUserDataCleaner.completePendingReset(context)
            if (sPendingReset == null) {
                sPendingRestore = SettingsBackup.applyPendingBeforeBootstrap(context)
            } else {
                runCatching { SettingsBackup.discardPending(context) }.onFailure { failure ->
                    XposedCompat.logW("[SettingsBackup] restore request cleanup failed: ${failure.javaClass.simpleName}")
                }
            }
            val earlyCloudHotUpdateBlocked = ConfigManager.readEarlyCloudHotUpdateBlockEnabled(context)
            EarlyCloudHotUpdateGate.publishEarly(earlyCloudHotUpdateBlocked)
            if (earlyCloudHotUpdateBlocked) {
                val removed = CloudHotUpdateCleaner.cleanInstalledHotUpdates(context)
                if (removed > 0) {
                    XposedCompat.log("[CloudHotUpdate] cleaned installed hot-update entries: $removed")
                }
            }
        }
        return attachHost()
    }

    private fun handleApplicationReady(
        app: Application,
        cl: ClassLoader,
    ) {
        val firstApplicationReady = sAppContext == null
        if (firstApplicationReady) {
            sPendingRestore?.let { result ->
                sPendingRestore = null
                val message = when (result) {
                    SettingsBackup.RestoreResult.APPLIED -> UiText.Settings.RESTORE_APPLIED
                    SettingsBackup.RestoreResult.FAILED -> UiText.Settings.RESTORE_FAILED
                    SettingsBackup.RestoreResult.ROLLBACK_FAILED -> UiText.Settings.RESTORE_ROLLBACK_FAILED
                    SettingsBackup.RestoreResult.REQUEST_PENDING -> UiText.Settings.RESTORE_REQUEST_PENDING
                }
                Handler(Looper.getMainLooper()).post { Toast.makeText(app, message, Toast.LENGTH_LONG).show() }
            }
            sPendingReset?.let { result ->
                sPendingReset = null
                Handler(Looper.getMainLooper()).post {
                    val message = if (result.success) UiText.Settings.CLEAR_MODULE_DATA_COMPLETE
                        else UiText.Settings.clearModuleDataPartialFailed(result.failedTargets.size)
                    Toast.makeText(app, message, Toast.LENGTH_LONG).show()
                }
            }
            sAppContext = app
            ConfigManager.init(app)
            val isMainProcess = HookProcess.isMain(processName)
            val startupSettings = ConfigManager.snapshot()
            if (isMainProcess && startupSettings.isDetailedLoggingEnabled) {
                val runtimeEnvironmentResult = runCatching {
                    AboutInfoManager.runtimeEnvironmentJsonForSettings(app)
                }
                DetailedLogSession.start(
                    processName = processName,
                    runtimeEnvironment = runtimeEnvironmentResult.getOrElse { error ->
                        "unavailable (${error.javaClass.name}: ${error.message.orEmpty()})"
                    },
                )
                runtimeEnvironmentResult.exceptionOrNull()?.let { error ->
                    XposedCompat.logW(
                        "[MainHook] runtimeEnvironment collection FAILED: " +
                            "${error.javaClass.name}: ${error.message.orEmpty()}",
                    )
                }
            }
            XposedCompat.log("[MainHook] > ConfigManager initialized, app=${app.packageName}")
            if (isMainProcess) {
                ModuleForegroundActivityTracker.register(app)
                if (startupSettings.isDetailedLoggingEnabled) {
                    runStartupTask("log Titan startup") {
                        logTitanStartupIfNeeded(app, cl)
                    }
                }
            } else {
                XposedCompat.log("[MainHook] > Skip auto sign in non-main process: $processName")
            }
        }

        val appContext = sAppContext
        if (appContext == null) {
            XposedCompat.log("[MainHook] > Symbol hooks skipped: appContext=false")
            return
        }

        val symbolLoadResult = try {
            loadCachedSymbolsOrUnsupported(appContext, cl)
        } catch (t: Throwable) {
            XposedCompat.log("[MainHook] > Symbol cache load FAILED, pending scan: ${t.message}")
            XposedCompat.log(t)
            SymbolLoadResult(
                symbols = HookSymbols.unsupported(),
                pendingScan = true,
            )
        }
        val symbols = symbolLoadResult.symbols
        if (!symbolLoadResult.pendingScan) {
            ConfigManager.applyScanAvailability(
                appContext,
                HookSymbolResolver.featureStatusMap(symbols),
                refreshRuntime = true,
            )
        }
        val isMainProcess = HookProcess.isMain(processName)
        val settingsSnapshot = ConfigManager.snapshot()

        if (
            firstApplicationReady &&
            isMainProcess &&
            settingsSnapshot.isAutoSignInEnabled
        ) {
            runStartupTask("schedule auto sign in") {
                scheduleAutoSignIn(app)
            }
        }
        if (isMainProcess && ConfigManager.snapshot().isDetailedLoggingEnabled) {
            SettingsDiagnostics.formatPerformanceStatusLines(settingsSnapshot).forEach { line ->
                XposedCompat.log("[MainHook] > $line")
            }
        }
        if (isMainProcess && shouldMaintainCustomPostModelScoreStats(settingsSnapshot)) {
            runStartupTask("trim model score stats") {
                CustomPostModelScoreStats.trimToPostLimitAsync(
                    settingsSnapshot.postModelScoreStatsPostLimit,
                )
            }
            runStartupTask("apply auto percentile thresholds") {
                CustomPostModelScoreStats.applyAutoPercentileThresholdsAsync()
            }
        }
        if (markPostAttachStaticHooksInstalled()) {
            if (isMainProcess) {
                HookInstaller.install(
                    FeatureCatalog.postAttachImmediatePlan(
                        processName = processName,
                        symbols = symbols,
                        settings = settingsSnapshot,
                    ),
                    cl,
                )
                DeferredHookScheduler.schedule(
                    app = app,
                    plan = FeatureCatalog.postAttachDeferredPlan(
                        processName = processName,
                        symbols = symbols,
                        settings = settingsSnapshot,
                    ),
                    cl = cl,
                )
            } else {
                HookInstaller.install(
                    FeatureCatalog.postAttachPlan(
                        processName = processName,
                        symbols = symbols,
                        settings = settingsSnapshot,
                    ),
                    cl,
                )
            }
        }

        if (!markSymbolHooksInstalled()) {
            XposedCompat.log("[MainHook] > Symbol hooks skipped: alreadyInstalled=$sSymbolHooksInstalled")
            return
        }

        val currentSettings = ConfigManager.snapshot()
        if (!isMainProcess) {
            HookInstaller.install(
                FeatureCatalog.symbolPlan(
                    processName = processName,
                    symbols = symbols,
                    settings = currentSettings,
                ),
                cl,
            )
            XposedCompat.log("[MainHook] > Skip remaining symbol-dependent hooks in non-main process: $processName")
            return
        }

        val immediateSymbolPlan = FeatureCatalog.symbolImmediatePlan(
            processName = processName,
            symbols = symbols,
            settings = currentSettings,
        )
        val deferredSymbolPlan = FeatureCatalog.symbolDeferredPlan(
            processName = processName,
            symbols = symbols,
            settings = currentSettings,
        )

        XposedCompat.log("[MainHook] > Installing symbol-dependent hooks...")
        val needsInitialScanDialog = symbolLoadResult.pendingScan || symbols.source == "unsupported"
        if (needsInitialScanDialog) {
            XposedCompat.log("[MainHook] > Symbols unavailable, installing initial scan dialog hook")
            SettingsScanController.ensureInitialScanDialogHook(cl)
        } else if (FirstInstallWarningState.isPending(appContext)) {
            XposedCompat.log("[MainHook] > Installing first-install warning listener")
            FirstInstallWarningInstaller.ensureListening()
        }
        try {
            AboutInfoManager.fetchAtStartupIfNeeded(appContext)

            XposedCompat.log("[MainHook] > Symbols loaded: source=${symbols.source}, settings=${symbols[SettingsContract.settingsClass]}, home=${symbols[HomeTabsContract.homeTabClass]}")
            HookInstaller.install(immediateSymbolPlan, cl)
            DeferredHookScheduler.schedule(app, deferredSymbolPlan, cl)
            runStartupTask("log symbol diagnostics") {
                if (symbolLoadResult.pendingScan) {
                    XposedCompat.log("[MainHook] > Scan availability skipped: no cached symbols yet")
                }
                if (ConfigManager.snapshot().isDetailedLoggingEnabled) {
                    HookSymbolResolver.formatFeatureStatusLines(symbols).forEach { line ->
                        XposedCompat.log("[MainHook] > $line")
                    }
                    HookSymbolResolver.formatHookPointStatusLines(symbols).forEach { line ->
                        XposedCompat.log("[MainHook] > $line")
                    }
                } else {
                    symbols.scanErrors.forEach { error -> XposedCompat.logW("[MainHook] scan error: $error") }
                }
            }

        } catch (t: Throwable) {
            synchronized(this@FeatureLifecycle) { sSymbolHooksInstalled = false }
            if (needsInitialScanDialog) {
                XposedCompat.log("[MainHook] > Reinstall initial scan dialog hook after symbol init failure")
                SettingsScanController.ensureInitialScanDialogHook(cl)
            }
            XposedCompat.log("[MainHook] > symbol hook init FAILED: ${t.message}")
            XposedCompat.log(t)
        }
    }

    private fun loadCachedSymbolsOrUnsupported(context: Context, cl: ClassLoader): SymbolLoadResult {
        val cached = HookSymbolResolver.loadCachedIfUsable(
            context = context,
            cl = cl,
            verifyFull = false,
        )
        if (cached != null) return SymbolLoadResult(cached, pendingScan = false)

        return SymbolLoadResult(
            symbols = HookSymbols.unsupported(),
            pendingScan = true,
        )
    }

    private fun markAttachHookInstalled(): Boolean {
        synchronized(this) {
            if (sAttachHookInstalled) return false
            sAttachHookInstalled = true
            return true
        }
    }

    private fun markStaticHooksInstalled(): Boolean {
        synchronized(this) {
            if (sStaticHooksInstalled) return false
            sStaticHooksInstalled = true
            return true
        }
    }

    private fun markPostAttachStaticHooksInstalled(): Boolean {
        synchronized(this) {
            if (sPostAttachStaticHooksInstalled) return false
            sPostAttachStaticHooksInstalled = true
            return true
        }
    }

    private fun markSymbolHooksInstalled(): Boolean {
        synchronized(this) {
            if (sSymbolHooksInstalled) return false
            sSymbolHooksInstalled = true
            return true
        }
    }

    private fun logTitanStartupIfNeeded(context: Context, cl: ClassLoader) {
        synchronized(this) {
            if (sTitanStartupLogged) return
            sTitanStartupLogged = true
        }
        TitanRuntimeState.logStartup(context, cl)
    }

    private fun shouldMaintainCustomPostModelScoreStats(settings: SettingsSnapshot): Boolean {
        return settings.isCustomPostFilterEnabled && settings.isPostModelScoreFilterEnabled
    }

    private fun runStartupTask(name: String, block: () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            XposedCompat.log("[MainHook] startup task FAILED: $name, ${t.message}")
            XposedCompat.log(t)
        }
    }

    private fun scheduleAutoSignIn(app: Application) {
        val handler = Handler(Looper.getMainLooper())
        val scheduled = handler.postDelayed({
            runStartupTask("auto sign in") {
                AutoSignInManager.tryAutoSignIn(app)
            }
        }, 5000L)
        if (!scheduled) {
            XposedCompat.logW("[MainHook] auto sign in schedule failed")
        }
    }

    private fun isTargetProcess(name: String): Boolean {
        return HookProcess.isTargetTiebaProcess(name)
    }

    private fun shouldHandleProcess(name: String): Boolean {
        return FeatureCatalog.shouldHandleProcess(name)
    }

    private fun shouldInstallAttachHook(name: String): Boolean {
        // The catalog selects processes that need published settings and restored targets.
        return FeatureCatalog.shouldInstallAttachHook(name)
    }

}
