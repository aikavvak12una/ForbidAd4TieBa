package com.forbidad4tieba.hook.ui.settings

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.widget.Toast
import com.forbidad4tieba.hook.FeatureCatalog
import com.forbidad4tieba.hook.HookProcess
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.config.ModuleUserDataCleaner
import com.forbidad4tieba.hook.config.backup.SettingsBackup
import com.forbidad4tieba.hook.config.backup.SettingsBackupDocument
import com.forbidad4tieba.hook.core.Constants
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.feature.ad.BlockCountStats
import com.forbidad4tieba.hook.feature.diagnostic.DetailedLogExportResult
import com.forbidad4tieba.hook.feature.diagnostic.DetailedLogExportStartResult
import com.forbidad4tieba.hook.feature.diagnostic.DetailedLogExporter
import com.forbidad4tieba.hook.ui.UiText
import kotlin.concurrent.thread
import kotlin.system.exitProcess

internal object SettingsEffects {
    private var settingsRestartInProgress = false

    fun saveDetailedLog(context: Context) {
        val startResult = DetailedLogExporter.start(context) { result ->
            when (result) {
                is DetailedLogExportResult.Success -> {
                    Toast.makeText(
                        context,
                        UiText.Settings.detailedLogSaved(result.fileName),
                        Toast.LENGTH_LONG,
                    ).show()
                }
                is DetailedLogExportResult.Failure -> {
                    XposedCompat.logW("[SettingsMenuHook] detailed log export failed: ${result.reason}")
                    Toast.makeText(
                        context,
                        UiText.Settings.DETAILED_LOG_SAVE_FAILED,
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
        val message = when (startResult) {
            DetailedLogExportStartResult.Started -> UiText.Settings.DETAILED_LOG_SAVE_STARTED
            DetailedLogExportStartResult.AlreadySaving -> {
                UiText.Settings.DETAILED_LOG_SAVE_ALREADY_RUNNING
            }
            DetailedLogExportStartResult.NoSession -> UiText.Settings.DETAILED_LOG_SAVE_NO_SESSION
            DetailedLogExportStartResult.Empty -> UiText.Settings.DETAILED_LOG_SAVE_EMPTY
            is DetailedLogExportStartResult.Failure -> {
                XposedCompat.logW(
                    "[SettingsMenuHook] detailed log export start failed: ${startResult.reason}",
                )
                UiText.Settings.DETAILED_LOG_SAVE_FAILED
            }
        }
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    fun clearModuleDataAndRestart(activity: Activity) {
        if (settingsRestartInProgress) return
        settingsRestartInProgress = true
        Toast.makeText(activity, UiText.Settings.CLEAR_MODULE_DATA_STARTED, Toast.LENGTH_SHORT).show()
        thread(name = "tbhook-clear-module-data", isDaemon = true) {
            try {
                val requested = ModuleUserDataCleaner.requestClearAllModuleData(activity)
                Handler(Looper.getMainLooper()).post {
                    settingsRestartInProgress = false
                    val message = if (requested) {
                        UiText.Settings.CLEAR_MODULE_DATA_RESTARTING
                    } else {
                        UiText.Settings.CLEAR_MODULE_DATA_REQUEST_FAILED
                    }
                    Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
                    if (requested) restartHostApp(activity)
                }
            } catch (t: Throwable) {
                XposedCompat.log("[SettingsMenuHook] clear module data failed: ${t.message}")
                XposedCompat.log(t)
                Handler(Looper.getMainLooper()).post {
                    settingsRestartInProgress = false
                    Toast.makeText(
                        activity,
                        UiText.Settings.scanException(t.message ?: UiText.Settings.UNKNOWN),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    fun saveSettingsAndRestart(context: Context) = restartWithSettings(context, null)

    fun restoreSettingsAndRestart(context: Context, document: SettingsBackupDocument) =
        restartWithSettings(context, document)

    private fun restartWithSettings(context: Context, restore: SettingsBackupDocument?) {
        if (settingsRestartInProgress) return
        val app = context.applicationContext ?: context
        val main = Handler(Looper.getMainLooper())
        settingsRestartInProgress = true
        thread(name = "tbhook-settings-restart", isDaemon = true) {
            val error = prepareSettingsRestart(app) ?: restore?.let { document ->
                try {
                    SettingsBackup.stage(app, document)
                    null
                } catch (failure: Exception) {
                    XposedCompat.logW("[SettingsBackup] stage failed: ${failure.javaClass.simpleName}")
                    UiText.Settings.RESTORE_FAILED
                }
            }
            main.post {
                settingsRestartInProgress = false
                if (error != null) {
                    Toast.makeText(context, error, Toast.LENGTH_LONG).show()
                    return@post
                }
                Toast.makeText(context, UiText.Settings.APP_RESTARTING, Toast.LENGTH_SHORT).show()
                if (!restartHostApp(context) && restore != null) {
                    runCatching { SettingsBackup.discardPending(app) }.onFailure { failure ->
                        XposedCompat.logW("[SettingsBackup] restore request cleanup failed: ${failure.javaClass.simpleName}")
                        Toast.makeText(context, UiText.Settings.RESTORE_REQUEST_PENDING, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private fun prepareSettingsRestart(context: Context): String? {
        try {
            check(ConfigManager.flushUserSettings()) { "user settings commit failed" }
            BlockCountStats.flush()
        } catch (failure: Exception) {
            XposedCompat.logW("[SettingsMenuHook] restart save failed: ${failure.message}")
            return UiText.Settings.SETTINGS_RESTART_SAVE_FAILED
        }
        try {
            stopSettingsRestartPeers(context)
        } catch (failure: Exception) {
            XposedCompat.logW("[SettingsMenuHook] restart settings processes failed: ${failure.message}")
            return UiText.Settings.APP_RESTART_FAILED
        }
        return null
    }

    internal fun stopSettingsRestartPeers(context: Context): Int {
        val manager = checkNotNull(context.getSystemService(ActivityManager::class.java))
        val ownerUid = context.applicationInfo.uid
        val mainPid = Process.myPid()
        var stopped = 0
        for (process in manager.runningAppProcesses.orEmpty()) {
            if (isSettingsRestartPeer(process.processName, process.uid, process.pid, ownerUid, mainPid)) {
                Process.killProcess(process.pid)
                stopped++
            }
        }
        return stopped
    }

    internal fun isSettingsRestartPeer(name: String, uid: Int, pid: Int, ownerUid: Int, mainPid: Int): Boolean =
        uid == ownerUid && pid > 0 && pid != mainPid && HookProcess.isTargetTiebaProcess(name) &&
            !HookProcess.isMain(name) && FeatureCatalog.shouldInstallAttachHook(name)

    fun restartHostApp(context: Context): Boolean {
        runCatching {
            stopSettingsRestartPeers(context.applicationContext ?: context)
        }.onFailure { failure ->
            XposedCompat.logW("[SettingsMenuHook] restart peer processes failed: ${failure.message}")
        }
        try {
            val restartIntent = Intent().apply {
                setClassName(Constants.TARGET_PACKAGE, StableTiebaHookPoints.MAIN_TAB_ACTIVITY_CLASS)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            }
            context.startActivity(restartIntent)
        } catch (t: Throwable) {
            XposedCompat.log("[SettingsMenuHook] restart launch failed: ${t.message}")
            XposedCompat.log(t)
            Toast.makeText(context, UiText.Settings.APP_RESTART_FAILED, Toast.LENGTH_LONG).show()
            return false
        }

        try { Process.killProcess(Process.myPid()) } catch (t: Throwable) { XposedCompat.logD("SettingsMenuHook: ${t.message}") }
        try { exitProcess(0) } catch (t: Throwable) { XposedCompat.logD("SettingsMenuHook: ${t.message}") }
        return false
    }
}
