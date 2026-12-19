package com.forbidad4tieba.hook.ui.settings

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import com.forbidad4tieba.hook.config.backup.SettingsBackup
import com.forbidad4tieba.hook.config.backup.SettingsBackupDocument
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.feature.ui.NativeOfflineArchiveBackup
import com.forbidad4tieba.hook.feature.ui.NativeOfflineTrial
import com.forbidad4tieba.hook.ui.UiText
import com.forbidad4tieba.hook.ui.UiStyle
import com.forbidad4tieba.hook.ui.applySettingsRowDescriptionStyle
import com.forbidad4tieba.hook.ui.dialogThemeFor
import com.forbidad4tieba.hook.ui.setSettingsTitle
import com.forbidad4tieba.hook.ui.showSettingsDialog
import kotlin.concurrent.thread

internal object SettingsBackupActions {
    private var busy = false

    fun export(activity: Activity) {
        if (busy) return
        selectionDialog(
            activity, UiText.Settings.BACKUP_ACTION,
            listOf(UiText.Settings.BACKUP_SETTINGS, UiText.Settings.BACKUP_POSTS), listOf(true, false),
            { (settings, posts) -> UiText.Settings.backupPrivacyNotice(settings, posts) }, UiText.Settings.BACKUP_EXPORT,
        ) { (settings, posts) ->
            if (settings) {
                // ACTION_CREATE_DOCUMENT can create an empty file before we get its URI.
                val context = activity.applicationContext
                runFileOperation(activity, UiText.Settings.BACKUP_SAVE_FAILED, {
                    SettingsBackup.snapshot(context).encodeBytes()
                }) { payload -> chooseExportFile(activity, payload, posts) }
            } else {
                chooseExportFile(activity, null, posts)
            }
        }
    }

    private fun chooseExportFile(activity: Activity, settings: ByteArray?, posts: Boolean) {
        try {
            BackupDocumentPicker.create(activity, NativeOfflineArchiveBackup.defaultFileName()) { uri ->
                if (busy) return@create
                busy = true
                Toast.makeText(activity, UiText.Settings.BACKUP_SAVING, Toast.LENGTH_SHORT).show()
                NativeOfflineTrial.archiveActions.exportBackup(activity, uri, settings, posts) { result ->
                    busy = false
                    if (activity.isFinishing || activity.isDestroyed) return@exportBackup
                    result.fold(
                        onSuccess = { Toast.makeText(activity, UiText.Settings.BACKUP_SAVED, Toast.LENGTH_LONG).show() },
                        onFailure = { report(activity, UiText.Settings.BACKUP_SAVE_FAILED, it) },
                    )
                }
            }
        } catch (failure: Throwable) {
            report(activity, UiText.Settings.BACKUP_SAVE_FAILED, failure)
        }
    }

    fun chooseFile(activity: Activity) {
        if (busy) return
        try {
            BackupDocumentPicker.launch(activity) { uri ->
                runFileOperation(activity, UiText.Settings.RESTORE_READ_FAILED, {
                    checkNotNull(activity.contentResolver.openInputStream(uri)).buffered().use { input ->
                        input.mark(4)
                        val signature = ByteArray(4)
                        val count = input.read(signature)
                        input.reset()
                        if (count == 4 && signature.contentEquals(byteArrayOf(80, 75, 3, 4))) {
                            val archive = NativeOfflineArchiveBackup.read(input, activity.cacheDir)
                            try {
                                val document = archive.settings?.let(SettingsBackupDocument::decode)
                                archive.validatePosts()
                                Loaded(document, archive)
                            } catch (failure: Throwable) { archive.close(); throw failure }
                        } else Loaded(SettingsBackupDocument.read(input), null)
                    }
                }) { loaded ->
                    if (loaded.archive == null) confirmRestore(activity, requireNotNull(loaded.document))
                    else confirmArchiveRestore(activity, loaded)
                }
            }
        } catch (failure: Throwable) {
            XposedCompat.logW("[SettingsBackup] picker failed: ${failure.javaClass.simpleName}")
            Toast.makeText(activity, UiText.Settings.RESTORE_PICKER_FAILED, Toast.LENGTH_LONG).show()
        }
    }

    private class Loaded(val document: SettingsBackupDocument?, val archive: NativeOfflineArchiveBackup.Selection?) : java.io.Closeable {
        override fun close() { archive?.close() }
    }

    private fun confirmArchiveRestore(activity: Activity, loaded: Loaded) {
        val archive = requireNotNull(loaded.archive)
        val labels = buildList {
            if (loaded.document != null) add(UiText.Settings.BACKUP_SETTINGS)
            if (archive.threadCount > 0) add(UiText.Settings.restorePosts(archive.threadCount))
        }
        var transferred = false
        val dialog = selectionDialog(activity, UiText.Settings.RESTORE_ACTION, labels, labels.map { true },
            { UiText.Settings.RESTORE_ARCHIVE_NOTICE }, UiText.Settings.RESTORE_SELECTED) { choices ->
            val settings = loaded.document?.takeIf { choices[0] }
            val posts = archive.threadCount > 0 && choices[if (loaded.document == null) 0 else 1]
            transferred = true
            if (posts) {
                busy = true
                NativeOfflineTrial.archiveActions.restoreBackupPosts(activity, archive) { result ->
                    busy = false
                    if (activity.isFinishing || activity.isDestroyed) return@restoreBackupPosts
                    result.fold(
                        onSuccess = {
                            if (settings != null) SettingsEffects.restoreSettingsAndRestart(activity, settings)
                            else Toast.makeText(activity, UiText.NativeOfflineTrial.IMPORT_SUCCEEDED, Toast.LENGTH_LONG).show()
                        },
                        onFailure = { report(activity, UiText.Settings.RESTORE_POSTS_FAILED, it) },
                    )
                }
            } else {
                loaded.close()
                settings?.let { SettingsEffects.restoreSettingsAndRestart(activity, it) }
            }
        }
        dialog.setOnDismissListener { if (!transferred) loaded.close() }
    }

    private fun selectionDialog(
        activity: Activity, title: String, labels: List<String>, checked: List<Boolean>,
        notice: (List<Boolean>) -> String, action: String, selected: (List<Boolean>) -> Unit,
    ): AlertDialog {
        val density = activity.resources.displayMetrics.density
        val tokens = UiStyle.tokens(activity)
        val boxes = labels.mapIndexed { index, label -> CheckBox(activity).apply {
            text = label
            textSize = 15f
            setTextColor(tokens.textPrimary)
            buttonTintList = android.content.res.ColorStateList.valueOf(tokens.accent)
            isChecked = checked[index]
            minHeight = (48 * density).toInt()
        } }
        val description = TextView(activity).apply {
            applySettingsRowDescriptionStyle(tokens, density)
            text = notice(checked)
        }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * density).toInt(), 0, (24 * density).toInt(), (8 * density).toInt())
            boxes.forEach { addView(it) }
            addView(description)
        }
        val dialog = AlertDialog.Builder(activity, dialogThemeFor(activity))
            .setSettingsTitle(activity, title).setView(content)
            .setNegativeButton(UiText.Settings.BUTTON_CANCEL, null)
            .setPositiveButton(action, null).create()
        dialog.showSettingsDialog(density)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).apply {
            isEnabled = boxes.any { it.isChecked }
            setOnClickListener {
                if (boxes.any { it.isChecked }) {
                    selected(boxes.map { it.isChecked })
                    dialog.dismiss()
                }
            }
        }
        boxes.forEach { box ->
            box.setOnCheckedChangeListener { _, _ ->
                val choices = boxes.map { it.isChecked }
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = choices.any { it }
                description.text = notice(choices)
            }
        }
        return dialog
    }

    private fun report(activity: Activity, error: String, failure: Throwable) {
        XposedCompat.logW("[SettingsBackup] file operation failed: ${failure.javaClass.simpleName}")
        val message = if (failure is SettingsBackupDocument.TooLargeException) UiText.Settings.BACKUP_SETTINGS_TOO_LARGE else error
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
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
                if (activity.isFinishing || activity.isDestroyed) {
                    (result.getOrNull() as? java.io.Closeable)?.close()
                    return@post
                }
                result.mapCatching(success).onFailure { report(activity, error, it) }
            }
        }
    }
}
