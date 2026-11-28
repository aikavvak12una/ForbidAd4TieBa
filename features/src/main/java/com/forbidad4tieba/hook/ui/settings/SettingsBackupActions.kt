package com.forbidad4tieba.hook.ui.settings

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.forbidad4tieba.hook.config.backup.SettingsBackup
import com.forbidad4tieba.hook.config.backup.SettingsBackupDocument
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.ui.UiText
import com.forbidad4tieba.hook.ui.dialogThemeFor
import com.forbidad4tieba.hook.ui.setSettingsTitle
import com.forbidad4tieba.hook.ui.showSettingsDialog
import kotlin.concurrent.thread

internal object SettingsBackupActions {
    private var busy = false

    fun export(activity: Activity) {
        if (busy) return
        Toast.makeText(activity, UiText.Settings.BACKUP_SAVING, Toast.LENGTH_SHORT).show()
        runFileOperation(activity, UiText.Settings.BACKUP_SAVE_FAILED, {
            SettingsBackup.export(activity.application)
        }) { fileName ->
            Toast.makeText(activity, UiText.Settings.backupSaved(fileName), Toast.LENGTH_LONG).show()
        }
    }

    fun chooseFile(activity: Activity) {
        if (busy) return
        try {
            BackupDocumentPicker.launch(activity) { uri ->
                runFileOperation(activity, UiText.Settings.RESTORE_READ_FAILED, {
                    SettingsBackup.readSelection(activity.application, uri)
                }) { document -> confirmRestore(activity, document) }
            }
        } catch (failure: Throwable) {
            XposedCompat.logW("[SettingsBackup] picker failed: ${failure.javaClass.simpleName}")
            Toast.makeText(activity, UiText.Settings.RESTORE_PICKER_FAILED, Toast.LENGTH_LONG).show()
        }
    }

    private fun confirmRestore(activity: Activity, document: SettingsBackupDocument) {
        AlertDialog.Builder(activity, dialogThemeFor(activity))
            .setSettingsTitle(activity, UiText.Settings.RESTORE_ACTION)
            .setMessage(UiText.Settings.RESTORE_CONFIRM_MESSAGE)
            .setNegativeButton(UiText.Settings.BUTTON_CANCEL, null)
            .setPositiveButton(UiText.Settings.RESTORE_CONFIRM_ACTION) { _, _ ->
                SettingsEffects.restoreSettingsAndRestart(activity, document)
            }
            .create()
            .showSettingsDialog(activity.resources.displayMetrics.density)
    }

    private fun <T> runFileOperation(activity: Activity, error: String, work: () -> T, success: (T) -> Unit) {
        if (busy) return
        busy = true
        val main = Handler(Looper.getMainLooper())
        thread(name = "tbhook-settings-backup", isDaemon = true) {
            val result = runCatching(work)
            main.post {
                busy = false
                if (activity.isFinishing || activity.isDestroyed) return@post
                result.mapCatching(success).onFailure { failure ->
                    XposedCompat.logW("[SettingsBackup] file operation failed: ${failure.javaClass.simpleName}")
                    Toast.makeText(activity, error, Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}
