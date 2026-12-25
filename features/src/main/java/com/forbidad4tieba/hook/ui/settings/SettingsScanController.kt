package com.forbidad4tieba.hook.ui.settings

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.forbidad4tieba.hook.HookInstaller
import com.forbidad4tieba.hook.HookSymbolResolver
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.config.SettingsDiagnostics
import com.forbidad4tieba.hook.symbol.model.HookSymbols
import com.forbidad4tieba.hook.ui.AboutInfoManager
import com.forbidad4tieba.hook.ui.MaxHeightScrollView
import com.forbidad4tieba.hook.ui.SETTINGS_ROW_DESC_SP
import com.forbidad4tieba.hook.ui.SETTINGS_VALUE_TEXT_SP
import com.forbidad4tieba.hook.ui.NativeExitDiagnostics
import com.forbidad4tieba.hook.ui.ScanController
import com.forbidad4tieba.hook.ui.ScanMessages
import com.forbidad4tieba.hook.ui.InitialScanDialogInstaller
import com.forbidad4tieba.hook.ui.InitialScanStart
import com.forbidad4tieba.hook.ui.SettingsVersionInfoProvider
import com.forbidad4tieba.hook.ui.UiStyle
import com.forbidad4tieba.hook.ui.UiText
import com.forbidad4tieba.hook.ui.applySettingsBrandTagStyle
import com.forbidad4tieba.hook.ui.applySettingsCodeTextStyle
import com.forbidad4tieba.hook.ui.applySettingsDialogTitleStyle
import com.forbidad4tieba.hook.ui.applySettingsRowTitleStyle
import com.forbidad4tieba.hook.ui.showSettingsDialog
import com.forbidad4tieba.hook.ui.createDialogScrollContainer
import com.forbidad4tieba.hook.ui.createDivider
import com.forbidad4tieba.hook.ui.dialogThemeFor
import com.forbidad4tieba.hook.ui.setSettingsTitle
import com.forbidad4tieba.hook.ui.settings.SettingsEffects.clearModuleDataAndRestart
import com.forbidad4tieba.hook.ui.settings.SettingsEffects.restartHostApp
import com.forbidad4tieba.hook.ui.settingsDialogContentTopPadding
import com.forbidad4tieba.hook.ui.settingsDialogPadding
import com.forbidad4tieba.hook.ui.settingsRowVerticalPadding
import com.forbidad4tieba.hook.utils.ReflectionUtils
import java.util.Collections
import kotlin.concurrent.thread

internal object SettingsScanController {
    private const val SCAN_RUNNING_PULSE_INITIAL_DELAY_MS = 1000L

    private const val SCAN_RUNNING_PULSE_INTERVAL_MS = 1500L

    fun ensureInitialScanDialog(classLoader: ClassLoader) {
        InitialScanDialogInstaller.ensureInstalled { activity ->
            startSymbolScanWithDialog(activity, classLoader, initial = true)
        }
    }

    private fun startSymbolScanWithDialog(activity: Activity, classLoader: ClassLoader?, initial: Boolean = false) {
        com.forbidad4tieba.hook.DeferredHookScheduler.flushIfPending("scan")
        val cl = classLoader ?: activity.classLoader
        if (cl == null) {
            Toast.makeText(activity, UiText.Settings.CLASSLOADER_UNAVAILABLE, Toast.LENGTH_SHORT).show()
            return
        }

        val tokens = UiStyle.tokens(activity)
        val density = activity.resources.displayMetrics.density
        val padding = settingsDialogPadding(density)
        val ui = Handler(Looper.getMainLooper())
        var finished = false
        var progressSteps = 0
        val requestedProgress = java.util.concurrent.atomic.AtomicReference(0f)
        val progressPosted = java.util.concurrent.atomic.AtomicBoolean()
        var displayedProgress = 0f
        val scanLogLines = Collections.synchronizedList(mutableListOf<String>())
        var scanExceptionLine: String? = null
        var scanPulseRunnable: Runnable? = null

        fun appendScanLog(line: String) {
            scanLogLines.add(line)
        }

        fun snapshotScanLog(): String {
            return synchronized(scanLogLines) {
                scanLogLines.joinToString("\n")
            }
        }

        fun scanLogContains(prefix: String): Boolean {
            return synchronized(scanLogLines) {
                scanLogLines.any { it.startsWith(prefix) }
            }
        }

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }
        val scanContentMaxHeight = (activity.resources.displayMetrics.heightPixels * 0.62f)
            .toInt()
            .coerceAtLeast((220 * density).toInt())
        val scanContent = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }

        // Title area.
        val titleContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, (16 * density).toInt())
        }
        titleContainer.addView(TextView(activity).apply {
            text = UiText.Settings.DIALOG_SCAN_TITLE
            applySettingsDialogTitleStyle(tokens, density)
        })
        titleContainer.addView(TextView(activity).apply {
            text = UiText.Settings.BRAND_TAG
            applySettingsBrandTagStyle(tokens, density)
        }.also { UiStyle.animateBrandTagShimmer(it) })
        root.addView(titleContainer)

        val scanScroll = MaxHeightScrollView(activity, scanContentMaxHeight).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            clipToPadding = false
            addView(
                scanContent,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            )
        }
        root.addView(
            scanScroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        )

        // Progress bar.
        val progressBar = UiStyle.ThinProgressBar(activity, tokens).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (5 * density).toInt(),
            )
        }
        scanContent.addView(progressBar)

        // A burst of scan messages needs just one animation update per frame.
        val renderProgress = Runnable {
            progressPosted.set(false)
            val target = requestedProgress.get()
            if (!finished && root.isAttachedToWindow && target > displayedProgress + 0.0005f) {
                displayedProgress = target
                progressBar.setProgress(target, animated = true)
            }
        }
        fun setScanProgress(target: Float) {
            if (target <= requestedProgress.get()) return
            requestedProgress.set(target)
            if (progressPosted.compareAndSet(false, true)) root.postOnAnimation(renderProgress)
        }

        fun stopScanPulse() {
            scanPulseRunnable?.let { ui.removeCallbacks(it) }
            scanPulseRunnable = null
            progressBar.animate().cancel()
            progressBar.alpha = 1f
        }

        fun startScanPulse() {
            if (scanPulseRunnable != null) return
            scanPulseRunnable = object : Runnable {
                override fun run() {
                    if (finished) return
                    val drift = when {
                        displayedProgress < 0.18f -> 0.018f
                        displayedProgress < 0.60f -> 0.010f
                        else -> 0.004f
                    }
                    val nextProgress = (displayedProgress + drift).coerceAtMost(0.88f)
                    if (nextProgress > displayedProgress + 0.0005f) {
                        displayedProgress = nextProgress
                        progressBar.setProgress(nextProgress, animated = true)
                    }
                    UiStyle.animateProgressRunningPulse(progressBar)
                    ui.postDelayed(this, SCAN_RUNNING_PULSE_INTERVAL_MS)
                }
            }
            ui.postDelayed(scanPulseRunnable!!, SCAN_RUNNING_PULSE_INITIAL_DELAY_MS)
        }

        // Status text.
        val statusView = TextView(activity).apply {
            text = UiText.Settings.SCAN_PREPARING
            textSize = SETTINGS_VALUE_TEXT_SP
            setTextColor(tokens.textSecondary)
            includeFontPadding = false
            setLineSpacing(1f * density, 1f)
            setPadding(0, (12 * density).toInt(), 0, 0)
        }
        scanContent.addView(statusView)

        // Result card is hidden until scanning finishes.
        val resultCard = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = UiStyle.createResultCardBackground(tokens, density)
            setPadding((14 * density).toInt(), (12 * density).toInt(), (14 * density).toInt(), (12 * density).toInt())
            visibility = View.GONE
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.topMargin = (16 * density).toInt()
            layoutParams = lp
        }
        val resultStatusView = TextView(activity).apply {
            applySettingsRowTitleStyle(tokens, density)
        }
        val resultVersionView = TextView(activity).apply {
            applySettingsCodeTextStyle(tokens, density, muted = true)
            setPadding(0, (4 * density).toInt(), 0, 0)
        }
        resultCard.addView(resultStatusView)
        resultCard.addView(resultVersionView)
        scanContent.addView(resultCard)

        // Restart button.
        val restartBtn = Button(activity).apply {
            text = UiText.Settings.BUTTON_RESTART
            UiStyle.paintScanActionButton(this, density, tokens.accent)
            UiStyle.setButtonEnabledState(this, false)
        }
        val copyLogBtn = Button(activity).apply {
            text = UiText.Settings.BUTTON_COPY_SCAN_LOG
            UiStyle.paintScanActionButton(this, density, tokens.accent)
            UiStyle.setButtonEnabledState(this, false)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                rightMargin = (8 * density).toInt()
            }
        }
        val buttonRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, (16 * density).toInt(), 0, 0)
            visibility = View.GONE
        }
        buttonRow.addView(copyLogBtn)
        buttonRow.addView(restartBtn)
        UiStyle.expandTouchTarget(copyLogBtn)
        UiStyle.expandTouchTarget(restartBtn)
        root.addView(buttonRow)

        val dialog = AlertDialog.Builder(activity, dialogThemeFor(activity))
            .setView(root)
            .create()
        dialog.setCancelable(false)
        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                if (finished) {
                    dialog.dismiss()
                    true
                } else {
                    true // Consume Back while scanning.
                }
            } else false
        }
        var pendingStart: InitialScanStart? = null
        dialog.setOnDismissListener {
            pendingStart?.cancel()
            root.removeCallbacks(renderProgress)
            stopScanPulse()
        }
        dialog.showSettingsDialog(density)

        restartBtn.setOnClickListener {
            if (!finished) return@setOnClickListener
            restartHostApp(activity)
        }
        copyLogBtn.setOnClickListener {
            if (!finished) return@setOnClickListener
            copyLogBtn.isEnabled = false
            thread(name = "tbhook-scan-log", isDaemon = true) {
                val text = snapshotScanLog() + "\n" + NativeExitDiagnostics.latest(activity.applicationContext)
                ui.post {
                    if (!dialog.isShowing || activity.isFinishing || activity.isDestroyed) return@post
                    copyLogBtn.isEnabled = true
                    val message = try {
                        val clipboard = checkNotNull(activity.getSystemService(ClipboardManager::class.java))
                        clipboard.setPrimaryClip(ClipData.newPlainText("tbhook_symbol_scan", text))
                        UiText.Settings.SCAN_LOG_COPIED
                    } catch (_: RuntimeException) {
                        UiText.Settings.SCAN_LOG_COPY_FAILED
                    }
                    Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
                }
            }
        }

        // Map scan log hints to a rough progress ratio.
        fun advanceProgress(hint: String) {
            progressSteps++
            val ratio = when {
                hint.contains("fingerprint") -> 0.05f
                hint.contains("scan begin") -> 0.15f
                hint.contains("plainUrl") -> 0.55f
                hint.contains("pbEarlyAd") -> 0.65f
                hint.contains("collection") -> 0.75f
                hint.contains("history") -> 0.80f
                hint.contains("scan done") -> 0.95f
                hint.contains("cache updated") -> 0.98f
                hint.contains("durationMs") -> 1.0f
                else -> (0.15f + progressSteps * 0.008f).coerceAtMost(0.92f)
            }
            setScanProgress(ratio)
        }

        fun updateStatus(text: String) {
            ui.post { statusView.text = text }
        }

        updateStatus(UiText.Settings.SCAN_PREPARING)
        displayedProgress = 0.02f
        progressBar.setProgress(0.02f, animated = false)
        startScanPulse()

        val worker = thread(start = false, name = "tbhook-symbol-scan", isDaemon = true) {
            var scanSymbols: HookSymbols? = null
            try {
                if (initial) {
                    try {
                        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                    } catch (failure: SecurityException) {
                        appendScanLog("Background priority unavailable: " + failure.javaClass.simpleName)
                    }
                }
                updateStatus(UiText.Settings.SCAN_RUNNING)
                scanSymbols = ScanController.rescan(activity, cl) { line ->
                    appendScanLog(line)
                    advanceProgress(line)
                }
            } catch (t: Throwable) {
                scanExceptionLine = ScanController.recordFailure(t).also(::appendScanLog)
            } finally {
                if (!scanLogContains("Feature[")) {
                    HookSymbolResolver.formatFeatureStatusLines(scanSymbols).forEach(::appendScanLog)
                }
                if (!scanLogContains("HookPoint[")) {
                    HookSymbolResolver.formatHookPointStatusLines(scanSymbols).forEach(::appendScanLog)
                }
                SettingsDiagnostics.formatPerformanceStatusLines(ConfigManager.snapshot()).forEach(::appendScanLog)
                HookInstaller.snapshot().forEach { appendScanLog(it.formatLine()) }
                val runtimeEnvironmentJson = runCatching {
                    AboutInfoManager.runtimeEnvironmentJsonForSettings(activity)
                }.getOrElse { t ->
                    UiText.Settings.scanException(t.message ?: UiText.Settings.UNKNOWN)
                }
                appendScanLog("${UiText.Settings.RUNTIME_ENVIRONMENT}:\n$runtimeEnvironmentJson")
                val failedLines = HookSymbolResolver.formatUnavailableHookPointStatusLines(scanSymbols)
                val hasScanErrors = HookSymbolResolver.hasScanErrors(scanSymbols, failedLines)
                ui.post {
                    finished = true
                    if (!dialog.isShowing || activity.isFinishing || activity.isDestroyed) return@post
                    stopScanPulse()
                    displayedProgress = 1f
                    progressBar.setProgress(1f)
                    UiStyle.animateProgressComplete(progressBar)
                    dialog.setCancelable(true)
                    buttonRow.visibility = View.VISIBLE
                    UiStyle.setButtonEnabledState(restartBtn, true)
                    UiStyle.setButtonEnabledState(copyLogBtn, true)
                    UiStyle.animateButtonEnable(restartBtn)
                    UiStyle.animateButtonEnable(copyLogBtn)

                    val versionInfo = SettingsVersionInfoProvider.build(activity, scanSymbols)

                    val versionWarning = ScanMessages.versionWarning(scanSymbols)
                    val resultWarning = versionWarning ?: if (hasScanErrors) {
                        ScanMessages.featureWarning()
                    } else {
                        null
                    }

                    val summaryText = when {
                        !hasScanErrors -> UiText.Settings.SCAN_COMPLETED
                        scanSymbols?.source == "scan" || scanSymbols?.source == "partial" -> UiText.Settings.SCAN_PARTIALLY_COMPLETED
                        else -> UiText.Settings.SCAN_FAILED
                    }
                    val summaryColor = when {
                        !hasScanErrors && versionWarning == null -> tokens.success
                        !hasScanErrors -> tokens.warning
                        else -> tokens.danger
                    }

                    // Result card replaces the inline status row after completion.
                    statusView.visibility = View.GONE

                    resultStatusView.text = UiText.Settings.scanResult(summaryText)
                    resultStatusView.setTextColor(summaryColor)
                    resultVersionView.text = UiText.Settings.scanVersionSummary(
                        tiebaBuildType = versionInfo.tiebaBuildType,
                        tiebaVersion = versionInfo.tiebaVersion,
                        moduleBuildType = versionInfo.moduleBuildType,
                        moduleVersion = versionInfo.moduleVersion,
                    )

                    val runtimeEnvironmentView = TextView(activity).apply {
                        text = UiText.Settings.scanEnvironment(runtimeEnvironmentJson)
                        applySettingsCodeTextStyle(tokens, density, muted = true)
                        setPadding(0, (6 * density).toInt(), 0, 0)
                        setTextIsSelectable(true)
                    }
                    resultCard.addView(runtimeEnvironmentView)

                    if (resultWarning != null) {
                        val warningView = TextView(activity).apply {
                            text = resultWarning
                            textSize = SETTINGS_ROW_DESC_SP
                            setTextColor(summaryColor)
                            includeFontPadding = false
                            setLineSpacing(1f * density, 1f)
                            setPadding(0, (6 * density).toInt(), 0, 0)
                        }
                        resultCard.addView(warningView)
                    }

                    val exceptionLine = scanExceptionLine
                    if (exceptionLine != null) {
                        val exceptionView = TextView(activity).apply {
                            text = exceptionLine
                            applySettingsCodeTextStyle(tokens, density)
                            setTextColor(tokens.danger)
                            setPadding(0, (6 * density).toInt(), 0, 0)
                        }
                        resultCard.addView(exceptionView)
                    }

                    // Show failed or missing hook points.
                    if (failedLines.isNotEmpty()) {
                        val failedView = TextView(activity).apply {
                            text = failedLines.joinToString("\n")
                            applySettingsCodeTextStyle(tokens, density)
                            setTextColor(tokens.danger)
                            setPadding(0, (6 * density).toInt(), 0, 0)
                        }
                        resultCard.addView(failedView)
                    }

                    resultCard.visibility = View.VISIBLE
                    UiStyle.animateResultReveal(resultCard)
                }
            }
        }
        if (!initial) {
            worker.start()
            return
        }

        // Defer the resource-intensive indexing until the dialog itself can handle input.
        pendingStart = InitialScanStart.afterFirstFrame(root) {
            pendingStart = null
            if (dialog.isShowing && !activity.isFinishing && !activity.isDestroyed) worker.start()
        }
    }

    fun showSymbolScanActionDialog(context: Context, classLoader: ClassLoader?) {
        val activity = ReflectionUtils.findActivityFromContext(context)
        if (activity == null) {
            Toast.makeText(context, UiText.Settings.CONTEXT_UNAVAILABLE, Toast.LENGTH_SHORT).show()
            com.forbidad4tieba.hook.DeferredHookScheduler.flushIfPending("scan")
            ScanController.manualRescanAsync(context, classLoader ?: context.classLoader)
            return
        }

        val tokens = UiStyle.tokens(activity)
        val density = activity.resources.displayMetrics.density
        val actions: List<Pair<String, () -> Unit>> = listOf(
            UiText.Settings.SCAN_ACTION_RESCAN_ONLY to {
                startSymbolScanWithDialog(activity, classLoader)
            },
            UiText.Settings.SCAN_ACTION_CLEAR_DATA_RESTART to { clearModuleDataAndRestart(activity) },
            UiText.Settings.BACKUP_ACTION to { SettingsBackupActions.export(activity) },
            UiText.Settings.RESTORE_ACTION to { SettingsBackupActions.chooseFile(activity) },
        )
        val padding = settingsDialogPadding(density)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, settingsDialogContentTopPadding(padding), padding, 0)
        }
        lateinit var dialog: AlertDialog
        actions.forEachIndexed { index, (label, action) ->
            if (index > 0) {
                root.addView(createDivider(activity, padding))
            }
            root.addView(
                TextView(activity).apply {
                    text = label
                    applySettingsRowTitleStyle(tokens, density)
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    isClickable = true
                    isFocusable = true
                    minimumHeight = (UiStyle.MIN_TOUCH_TARGET_DP * density).toInt()
                    UiStyle.applyBorderlessRipple(this)
                    setPadding(0, settingsRowVerticalPadding(density), 0, settingsRowVerticalPadding(density))
                    setOnClickListener {
                        UiStyle.animateActionPress(this)
                        dialog.dismiss()
                        action()
                    }
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        dialog = AlertDialog.Builder(activity, dialogThemeFor(activity))
            .setSettingsTitle(activity, UiText.Settings.DIALOG_SCAN_ACTION_TITLE)
            .setView(createDialogScrollContainer(activity, root))
            .setNegativeButton(UiText.Settings.BUTTON_CANCEL, null)
            .create()
        dialog.showSettingsDialog(density)
    }
}
