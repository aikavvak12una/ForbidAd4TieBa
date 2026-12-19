package com.forbidad4tieba.hook.feature.ui

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.widget.Toast
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.config.NativeOfflineReaderPreferences
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets
import com.forbidad4tieba.hook.symbol.model.TiebaProfileNavigation
import com.forbidad4tieba.hook.ui.ModuleForegroundActivityTracker
import com.forbidad4tieba.hook.ui.UiText.NativeOfflineTrial as Text
import java.lang.ref.WeakReference
import java.util.concurrent.ScheduledExecutorService

/** Library actions share the capture worker so deletion cannot overtake admitted saves. */
internal class NativeOfflineArchiveActions(
    private val main: Handler,
    private val io: ScheduledExecutorService,
    private val repository: (Context) -> NativeOfflineArchiveRepository,
    private val archiveAccount: (Context) -> String?,
    private val hostTargets: () -> NativeOfflineTrialTargets?,
    private val profileNavigation: () -> TiebaProfileNavigation?,
    private val cancelForDeletion: (String, String?) -> Unit,
) {
    private companion object { const val TAG = "NativeOfflineTrial" }
    private data class Identity(val accountId: String)

    data class SavedThreadItem(
        val accountId: String,
        val threadId: String,
        val title: String,
        val forumName: String,
        val hostStamp: String,
        val canExport: Boolean,
        val defaultSortType: Int,
        val savedAt: Long,
        val updatedAt: Long,
        val replyCount: Int,
        val subfloorCount: Int,
        val mediaCount: Int,
        val originalCount: Int,
        val mediaBytes: Long,
        val portableCoverage: NativeOfflinePortableArchive.Coverage,
        val occupiedBytes: Long = mediaBytes,
    ) {
        val canonical: Boolean get() = hostStamp == NativeOfflinePortableArchive.STORAGE_KEY
    }

    data class SavedLibrary(val items: List<SavedThreadItem>, val occupiedBytes: Long)

    fun listSavedLibrary(activity: Activity, onLoaded: (SavedLibrary) -> Unit) = withArchiveIdentity(activity) { identity ->
        val context = activity.applicationContext
        val activityRef = WeakReference(activity)
        io.execute {
            val result = runCatching {
                val repository = repository(context)
                val items = NativeOfflineArchiveRepository.selectLibrary(repository.listThreads(identity.accountId)).map { item ->
                    SavedThreadItem(
                        accountId = identity.accountId,
                        threadId = item.threadId,
                        title = item.title,
                        forumName = item.forumName,
                        hostStamp = item.hostStamp,
                        canExport = item.hostStamp == NativeOfflinePortableArchive.STORAGE_KEY && item.portableCoverage.canExport,
                        defaultSortType = item.defaultSortType,
                        savedAt = item.savedAt,
                        updatedAt = item.updatedAt,
                        replyCount = item.replyCount,
                        subfloorCount = item.subfloorCount,
                        mediaCount = item.mediaCount,
                        originalCount = item.originalCount,
                        mediaBytes = item.mediaBytes,
                        portableCoverage = item.portableCoverage,
                        occupiedBytes = item.mediaBytes + item.avatarBytes + item.contentBytes,
                    )
                }
                SavedLibrary(items, repository.occupiedBytes())
            }
            main.post {
                val source = activityRef.get()?.takeIf { !it.isDestroyed && !it.isFinishing } ?: return@post
                if (archiveAccount(context) != identity.accountId) return@post
                result.fold(
                    onSuccess = onLoaded,
                    onFailure = { report(source, Text.ACTION_FAILED, it) },
                )
            }
        }
    }

    fun openOriginal(activity: Activity, item: SavedThreadItem) = withIdentity(activity) { restored, identity ->
        if (identity.accountId != item.accountId) {
            toast(activity, Text.OPEN_ACCOUNT_CHANGED)
            return@withIdentity
        }
        runCatching {
            val intent = restored.newIntent(activity, item.threadId)
            restored.prime(intent)
            activity.startActivity(intent)
        }.onFailure { report(activity, Text.OPEN_FAILED, it) }
    }

    /** Explicit backup actions share the ordered archive worker; unselected archives remain unopened. */
    fun exportBackup(activity: Activity, uri: Uri, settings: Boolean, posts: Boolean, completed: (Result<Unit>) -> Unit) {
        val context = activity.applicationContext
        val account = archiveAccount(context)
        if (posts && account == null) {
            completed(Result.failure(IllegalStateException("Account unavailable")))
            return
        }
        io.execute {
            val result = runCatching {
                val document = if (settings) com.forbidad4tieba.hook.config.backup.SettingsBackup.snapshot(context).encode() else null
                val repository = if (posts) repository(context) else null
                val selected = repository?.let { NativeOfflineArchiveRepository.selectLibrary(it.listThreads(requireNotNull(account))) }.orEmpty()
                check(selected.all { it.portableCoverage.canExport }) { "Incomplete portable backup" }
                check(archiveAccount(context) == account) { "Backup account changed" }
                checkNotNull(context.contentResolver.openOutputStream(uri)).use { output ->
                    NativeOfflineArchiveBackup.write(output, document, selected.map { it.threadId }, account) { id ->
                        check(archiveAccount(context) == account) { "Backup account changed" }
                        val item = selected.single { it.threadId == id }
                        checkNotNull(requireNotNull(repository).readPortableThread(requireNotNull(account), id, item.hostStamp))
                    }
                }
            }
            main.post { completed(result) }
        }
    }

    fun restoreBackupPosts(activity: Activity, selection: NativeOfflineArchiveBackup.Selection, completed: (Result<Unit>) -> Unit) {
        val context = activity.applicationContext
        val account = archiveAccount(context)
        if (account == null) {
            selection.close()
            completed(Result.failure(IllegalStateException("Account unavailable")))
            return
        }
        io.execute {
            val result = runCatching {
                selection.use {
                    it.validatePosts()
                    it.restorePosts(repository(context), account) { archiveAccount(context) == account }
                }
            }
            main.post { completed(result) }
        }
    }

    fun export(activity: Activity, item: SavedThreadItem, uri: Uri) = withArchiveIdentity(activity) { identity ->
        if (item.accountId != identity.accountId) {
            toast(activity, Text.EXPORT_IDENTITY_CHANGED)
            return@withArchiveIdentity
        }
        if (!item.canExport) {
            toast(activity, Text.EXPORT_FAILED)
            return@withArchiveIdentity
        }
        val context = activity.applicationContext
        val activityRef = WeakReference(activity)
        io.execute {
            val result = runCatching {
                check(archiveAccount(context) == item.accountId) { "Export account changed" }
                NativeOfflineThreadExporter.write(
                    repository = repository(context),
                    accountId = item.accountId,
                    threadId = item.threadId,
                    hostStamp = item.hostStamp,
                    emoticons = NativeOfflineArchiveEmoticons.forHost(context),
                ) {
                    check(archiveAccount(context) == item.accountId) { "Export account changed" }
                    checkNotNull(context.contentResolver.openOutputStream(uri)) { "Unable to open export destination" }
                }
            }
            main.post {
                val source = activityRef.get()?.takeIf { !it.isDestroyed && !it.isFinishing } ?: return@post
                if (archiveAccount(context) != identity.accountId) return@post
                result.fold(
                    onSuccess = { toast(source, Text.EXPORT_SUCCEEDED) },
                    onFailure = { report(source, Text.EXPORT_FAILED, it) },
                )
            }
        }
    }

    fun openPortable(activity: Activity, item: SavedThreadItem) = withArchiveIdentity(activity) { identity ->
        if (item.accountId != identity.accountId) {
            toast(activity, Text.OPEN_ACCOUNT_CHANGED)
            return@withArchiveIdentity
        }
        val context = activity.applicationContext
        val activityRef = WeakReference(activity)
        val isCurrent = { archiveAccount(context) == item.accountId }
        io.execute {
            if (!isCurrent()) return@execute
            val loaded = runCatching {
                val saved = checkNotNull(repository(context).readPortableReaderArchive(item.accountId, item.threadId, item.hostStamp))
                val document = NativeOfflineThreadExporter.portableReader(
                    item.accountId, saved, NativeOfflineArchiveEmoticons.forHost(context), NativeOfflineForumLevelIcons(context)::resolve,
                )
                val font = runCatching {
                    NativeOfflineReaderPreferences.readFontScalePercent(ConfigManager.getPrefs(context))
                }.onFailure { failure ->
                    XposedCompat.logW("[$TAG] reading preferences unavailable: ${failure.javaClass.simpleName}")
                }.getOrDefault(NativeOfflineReaderPreferences.DEFAULT_FONT_SCALE_PERCENT)
                document to font
            }
            main.post {
                val document = loaded.getOrNull()?.first
                val source = activityRef.get()?.takeIf { ModuleForegroundActivityTracker.currentActivity() === it }
                if (source == null || !isCurrent()) {
                    document?.close()
                    return@post
                }
                runCatching {
                    val (document, font) = loaded.getOrThrow()
                    NativeOfflinePortableReader.show(source, document, isCurrent, io, profileNavigation(), font,
                        saveFont = { percent ->
                            check(NativeOfflineReaderPreferences.writeFontScalePercent(ConfigManager.getPrefs(context), percent)) {
                                "Unable to save reader font preference"
                            }
                        }) {
                        toast(source, Text.PORTABLE_FAILED)
                    }
                }.onFailure { document?.close(); report(source, Text.PORTABLE_FAILED, it) }
            }
        }
    }

    fun import(activity: Activity, uri: Uri) = withArchiveIdentity(activity) { identity ->
        val context = activity.applicationContext
        val activityRef = WeakReference(activity)
        val isCurrent = { archiveAccount(context) == identity.accountId }
        io.execute {
            val result = runCatching {
                check(isCurrent())
                checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                    NativeOfflineArchiveTransfer.import(repository(context), identity.accountId, input, context.cacheDir, isCurrent)
                }
            }
            main.post {
                val source = activityRef.get()?.takeIf { !it.isFinishing && !it.isDestroyed } ?: return@post
                if (!isCurrent()) return@post
                result.fold(
                    onSuccess = { toast(source, Text.IMPORT_SUCCEEDED) },
                    onFailure = { report(source, Text.IMPORT_FAILED, it) },
                )
            }
        }
    }

    fun deleteThread(activity: Activity, item: SavedThreadItem, onDeleted: () -> Unit = {}) = withArchiveIdentity(activity) { identity ->
        if (item.accountId != identity.accountId) {
            toast(activity, Text.DELETE_ACCOUNT_CHANGED)
            return@withArchiveIdentity
        }
        val context = activity.applicationContext
        cancelForDeletion(item.accountId, item.threadId)
        io.execute {
            if (archiveAccount(context) != item.accountId) {
                main.post { toast(context, Text.DELETE_ACCOUNT_CHANGED) }
                return@execute
            }
            runCatching { repository(context).deleteThread(item.accountId, item.threadId) }.fold(
                onSuccess = { deleted ->
                    main.post {
                        toast(context, if (deleted) Text.DELETED_SINGLE else Text.NO_COPY)
                        if (!activity.isFinishing && !activity.isDestroyed) onDeleted()
                    }
                },
                onFailure = { failure -> main.post { report(context, Text.DELETE_FAILED, failure) } },
            )
        }
    }

    fun delete(activity: Activity) = withArchiveIdentity(activity) { identity ->
        val context = activity.applicationContext
        cancelForDeletion(identity.accountId, null)
        io.execute {
            if (archiveAccount(context) != identity.accountId) {
                main.post { toast(context, Text.DELETE_ACCOUNT_CHANGED) }
                return@execute
            }
            runCatching { repository(context).deleteAll(identity.accountId) }.fold(
                onSuccess = { main.post { toast(context, Text.DELETED) } },
                onFailure = { failure -> main.post { report(context, Text.DELETE_FAILED, failure) } },
            )
        }
    }

    private inline fun withIdentity(activity: Activity, action: (NativeOfflineTrialTargets, Identity) -> Unit) {
        val restored = hostTargets() ?: run {
            toast(activity, Text.NOT_AVAILABLE)
            return
        }
        withArchiveIdentity(activity) { action(restored, it) }
    }

    private inline fun withArchiveIdentity(activity: Activity, action: (Identity) -> Unit) {
        runCatching {
            val account = archiveAccount(activity)
            if (account == null) {
                toast(activity, Text.ACCOUNT_REQUIRED)
                return
            }
            action(Identity(account))
        }.onFailure { report(activity, Text.ACTION_FAILED, it) }
    }

    private fun report(context: Context, message: String, failure: Throwable) {
        XposedCompat.logW("[$TAG] ${failure.javaClass.simpleName}")
        toast(context, message)
    }

    private fun toast(context: Context, text: String) {
        Toast.makeText(context.applicationContext, text, Toast.LENGTH_LONG).show()
    }
}
