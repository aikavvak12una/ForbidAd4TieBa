package com.forbidad4tieba.hook.config.backup

import android.content.ContentResolver
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.AtomicFile
import com.forbidad4tieba.hook.HookSymbolResolver
import com.forbidad4tieba.hook.config.BackupPreferences
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.config.ModuleDataFiles
import com.forbidad4tieba.hook.config.UserSettingsReader
import com.forbidad4tieba.hook.contracts.ModuleDataPaths
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.feature.ad.BlockCountStats
import java.io.File

internal object SettingsBackup {
    const val MIME_TYPE = "application/json"

    enum class RestoreResult { APPLIED, FAILED, ROLLBACK_FAILED, REQUEST_PENDING }

    fun snapshot(context: Context): SettingsBackupDocument = SettingsBackupDocument(
        BackupPreferences.collect(UserSettingsReader.read(ConfigManager.getPrefs(context))), null,
    )

    fun readSelection(context: Context, uri: Uri): SettingsBackupDocument {
        require(uri.scheme == ContentResolver.SCHEME_CONTENT) { "Not a content URI" }
        val input = context.contentResolver.openInputStream(uri) ?: error("Backup cannot be opened")
        return input.use(SettingsBackupDocument::read)
    }

    @Synchronized
    fun stage(context: Context, document: SettingsBackupDocument) {
        val reset = ModuleDataFiles.resolve(context.noBackupFilesDir, ModuleDataPaths.RESET_REQUEST_FILE)
        check(!hasCommittedFile(reset)) { "Module reset already pending" }
        val request = requestFile(context)
        check(!hasCommittedFile(request.baseFile)) { "Settings restore already pending" }
        val payload = document.encode().toByteArray(Charsets.UTF_8)
        SettingsBackupDocument.checkSize(payload.size)
        val output = request.startWrite()
        try {
            output.write(payload)
            request.finishWrite(output)
        } catch (failure: Exception) {
            request.failWrite(output)
            throw failure
        }
        if (!request.baseFile.isFile || request.baseFile.length() != payload.size.toLong()) {
            discardPending(context)
            error("Settings restore request not persisted")
        }
    }

    @Synchronized
    fun discardPending(context: Context) {
        val request = requestFile(context)
        request.delete()
        check(!hasCommittedFile(request.baseFile)) { "Settings restore request could not be consumed" }
    }

    @Synchronized
    fun applyPendingBeforeBootstrap(context: Context): RestoreResult? = try {
        val request = requestFile(context)
        if (!hasCommittedFile(request.baseFile)) {
            null
        } else {
            val result = try {
                apply(context, request.openRead().use(SettingsBackupDocument::read))
            } catch (failure: Exception) {
                XposedCompat.logW("[SettingsBackup] invalid restore request: ${failure.javaClass.simpleName}")
                RestoreResult.FAILED
            }
            try {
                discardPending(context)
                result
            } catch (failure: Exception) {
                XposedCompat.logW("[SettingsBackup] request cleanup failed: ${failure.javaClass.simpleName}")
                RestoreResult.REQUEST_PENDING
            }
        }
    } catch (failure: Exception) {
        XposedCompat.logW("[SettingsBackup] restore request failed: ${failure.javaClass.simpleName}")
        RestoreResult.FAILED
    }

    private fun apply(context: Context, document: SettingsBackupDocument): RestoreResult {
        val edits = listOfNotNull(
            ConfigManager.prepareBackupRestore(context, document.settings),
            document.blockCounts?.let { BlockCountStats.prepareBackupRestore(context, it) },
        )
        return commitRestore(edits) { HookSymbolResolver.invalidateCache(context) }
    }

    internal fun commitRestore(
        edits: List<Pair<SharedPreferences.Editor, SharedPreferences.Editor>>,
        invalidateCache: () -> Boolean,
    ): RestoreResult {
        val attempted = ArrayList<SharedPreferences.Editor>(edits.size)
        return try {
            for ((replacement, previous) in edits) {
                attempted.add(previous)
                check(replacement.commit()) { "Restore commit failed" }
            }
            check(invalidateCache()) { "Symbol cache could not be invalidated" }
            RestoreResult.APPLIED
        } catch (failure: Exception) {
            var rolledBack = true
            for (previous in attempted.asReversed()) {
                if (!runCatching { previous.commit() }.getOrDefault(false)) rolledBack = false
            }
            XposedCompat.logW("[SettingsBackup] restore failed: ${failure.javaClass.simpleName}, rolledBack=$rolledBack")
            if (rolledBack) RestoreResult.FAILED else RestoreResult.ROLLBACK_FAILED
        }
    }

    private fun requestFile(context: Context) = AtomicFile(
        ModuleDataFiles.resolve(context.noBackupFilesDir, ModuleDataPaths.RESTORE_REQUEST_FILE),
    )

    private fun hasCommittedFile(file: File): Boolean = file.exists() || File(file.parentFile, file.name + ".bak").exists()
}
