package com.forbidad4tieba.hook.ui.about

import android.content.Context
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.ui.RemoteCustomDialogInstaller
import java.util.ArrayDeque

internal sealed class RemotePrompt {
    data class CustomDialog(val dialog: RemoteCustomDialog) : RemotePrompt()
    data class UpdateNotice(val notice: ResolvedUpdateNotice) : RemotePrompt()
}

internal object RemoteCustomDialogs {
    private const val KEY_REMOTE_CUSTOM_DIALOG_ACK_PREFIX = "remote_custom_dialog_ack:"
    private val promptLock = Any()
    private val pendingPrompts = ArrayDeque<RemotePrompt>()
    private val seenCustomDialogKeys = LinkedHashSet<String>()
    private val seenAutoUpdateVersionCodes = LinkedHashSet<Int>()

    fun hasPending(): Boolean {
        return synchronized(promptLock) {
            pendingPrompts.isNotEmpty()
        }
    }

    fun poll(): RemotePrompt? {
        return synchronized(promptLock) {
            pendingPrompts.pollFirst()
        }
    }

    fun acknowledge(context: Context, dialog: RemoteCustomDialog) {
        ConfigManager.getModuleStatePrefs(context).edit()
            .putBoolean("$KEY_REMOTE_CUSTOM_DIALOG_ACK_PREFIX${dialog.ackKey}", true)
            .apply()
    }

    private fun isRemoteCustomDialogAcknowledged(
        context: Context,
        dialog: RemoteCustomDialog,
    ): Boolean {
        return ConfigManager.getModuleStatePrefs(context)
            .getBoolean("$KEY_REMOTE_CUSTOM_DIALOG_ACK_PREFIX${dialog.ackKey}", false)
    }

    fun enqueueCustomDialogs(context: Context, dialogs: List<RemoteCustomDialog>) {
        if (dialogs.isEmpty()) return
        var added = false
        synchronized(promptLock) {
            for (dialog in dialogs) {
                if (isRemoteCustomDialogAcknowledged(context, dialog)) continue
                if (!seenCustomDialogKeys.add(dialog.ackKey)) continue
                pendingPrompts.addLast(RemotePrompt.CustomDialog(dialog))
                added = true
            }
        }
        if (added) {
            RemoteCustomDialogInstaller.ensureListening()
        }
    }

    fun enqueueAutoUpdateNotice(context: Context, notice: ResolvedUpdateNotice) {
        if (!RemoteUpdatePolicy.shouldAutoPrompt(context, notice)) return
        val added = synchronized(promptLock) {
            if (!seenAutoUpdateVersionCodes.add(notice.latestVersionCode)) {
                false
            } else {
                pendingPrompts.addLast(RemotePrompt.UpdateNotice(notice))
                true
            }
        }
        if (added) {
            RemoteCustomDialogInstaller.ensureListening()
        }
    }
}
