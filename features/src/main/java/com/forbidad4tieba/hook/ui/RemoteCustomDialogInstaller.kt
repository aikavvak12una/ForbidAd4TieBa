package com.forbidad4tieba.hook.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.forbidad4tieba.hook.core.Constants
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.ui.about.RemoteCustomDialog
import com.forbidad4tieba.hook.ui.about.RemotePrompt
import com.forbidad4tieba.hook.ui.about.RemoteUpdatePolicy
import com.forbidad4tieba.hook.ui.about.ResolvedUpdateNotice

/**
 * Presents queued remote announcements and update dialogs on MainTabActivity via
 * ModuleForegroundActivityTracker (no Xposed Activity.onResume hook required).
 */
internal object RemoteCustomDialogInstaller {
    @Volatile private var listenerRegistered = false
    @Volatile private var dialogSessionActive = false

    private val resumeListener: (Activity) -> Unit = { activity ->
        tryStart(activity)
    }

    fun ensureListening() {
        if (tryStart(ModuleForegroundActivityTracker.currentActivity())) return
        if (dialogSessionActive || listenerRegistered) return
        synchronized(this) {
            if (dialogSessionActive || listenerRegistered) return
            listenerRegistered = true
        }
        ModuleForegroundActivityTracker.addResumeListener(resumeListener)
        tryStart(ModuleForegroundActivityTracker.currentActivity())
    }

    fun showUpdateDialogNow(activity: Activity, notice: ResolvedUpdateNotice) {
        if (activity.isFinishing || activity.isDestroyed) return
        ModuleDialogQueue.enqueue {
            if (activity.isFinishing || activity.isDestroyed) {
                ModuleDialogQueue.finishCurrent()
                return@enqueue
            }
            displayUpdateDialog(activity, notice) {
                ModuleDialogQueue.finishCurrent()
            }
        }
    }

    private fun tryStart(activity: Activity?): Boolean {
        if (
            activity == null ||
            activity.packageName != Constants.TARGET_PACKAGE ||
            activity.javaClass.name != StableTiebaHookPoints.MAIN_TAB_ACTIVITY_CLASS ||
            activity.isFinishing ||
            activity.isDestroyed ||
            !AboutInfoManager.hasPendingRemotePrompts()
        ) {
            return false
        }
        val shouldStart = synchronized(this) {
            if (dialogSessionActive) {
                false
            } else {
                dialogSessionActive = true
                true
            }
        }
        if (!shouldStart) return false
        unregisterListener()
        ModuleDialogQueue.enqueue {
            showNext(activity)
        }
        return true
    }

    private fun showNext(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) {
            finishSession()
            ModuleDialogQueue.finishCurrent()
            if (AboutInfoManager.hasPendingRemotePrompts()) ensureListening()
            return
        }
        val prompt = AboutInfoManager.pollPendingRemotePrompt()
        if (prompt == null) {
            finishSession()
            ModuleDialogQueue.finishCurrent()
            return
        }

        val onDismiss: () -> Unit = {
            if (AboutInfoManager.hasPendingRemotePrompts() && !activity.isFinishing && !activity.isDestroyed) {
                showNext(activity)
            } else {
                finishSession()
                ModuleDialogQueue.finishCurrent()
                if (AboutInfoManager.hasPendingRemotePrompts()) ensureListening()
            }
        }

        when (prompt) {
            is RemotePrompt.CustomDialog -> displayCustomDialog(activity, prompt.dialog, onDismiss)
            is RemotePrompt.UpdateNotice -> displayUpdateDialog(activity, prompt.notice, onDismiss)
        }
    }

    private fun displayCustomDialog(
        activity: Activity,
        dialogConfig: RemoteCustomDialog,
        onFinished: () -> Unit,
    ) {
        try {
            val tokens = UiStyle.tokens(activity)
            val density = activity.resources.displayMetrics.density
            val padding = settingsDialogPadding(density)
            val messageView = TextView(activity).apply {
                text = dialogConfig.message
                applySettingsMessageStyle(tokens, density)
                setPadding(padding, settingsDialogContentTopPadding(padding), padding, padding)
            }
            val scroll = ScrollView(activity).apply {
                addView(
                    messageView,
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }

            val builder = AlertDialog.Builder(activity, dialogThemeFor(activity))
                .setSettingsTitle(activity, dialogConfig.title)
                .setView(scroll)
                .setPositiveButton(UiText.Settings.BUTTON_OK, null)
                .setNegativeButton(UiText.Settings.REMOTE_DIALOG_NEVER_SHOW_AGAIN) { _, _ ->
                    AboutInfoManager.markRemoteCustomDialogAcknowledged(activity, dialogConfig)
                }

            dialogConfig.urlButton?.let { button ->
                builder.setNeutralButton(button.text) { _, _ ->
                    openUrl(activity, button.url)
                }
            }

            val dialog = builder.create()
            dialog.setCancelable(false)
            dialog.setCanceledOnTouchOutside(false)
            dialog.setOnDismissListener { onFinished() }
            dialog.showSettingsDialog(density)
        } catch (t: Throwable) {
            XposedCompat.logW("[RemoteCustomDialogInstaller] show custom dialog failed: ${t.message}")
            onFinished()
        }
    }

    private fun displayUpdateDialog(
        activity: Activity,
        notice: ResolvedUpdateNotice,
        onFinished: () -> Unit,
    ) {
        try {
            val tokens = UiStyle.tokens(activity)
            val density = activity.resources.displayMetrics.density
            val padding = settingsDialogPadding(density)
            val maxHeightPx = (activity.resources.displayMetrics.heightPixels * 0.55f)
                .toInt()
                .coerceAtLeast((200 * density).toInt())

            val content = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(padding, settingsDialogContentTopPadding(padding), padding, padding)
            }

            content.addView(TextView(activity).apply {
                text = UiText.Settings.updateVersionSummary(
                    currentVersionName = notice.currentVersionName,
                    currentVersionCode = notice.currentVersionCode,
                    latestVersionName = notice.latestVersionName,
                    latestVersionCode = notice.latestVersionCode,
                    skippedVersionCount = notice.skippedVersionCount,
                )
                applySettingsRowTitleStyle(tokens, density)
                setPadding(0, 0, 0, (10 * density).toInt())
            })

            if (notice.releases.isEmpty()) {
                content.addView(TextView(activity).apply {
                    text = UiText.Settings.UPDATE_NO_NOTES_HINT
                    applySettingsMessageStyle(tokens, density)
                })
            } else {
                notice.releases.forEachIndexed { index, release ->
                    if (index > 0) {
                        content.addView(createDivider(activity, padding))
                    }
                    content.addView(TextView(activity).apply {
                        text = UiText.Settings.updateReleaseHeading(
                            versionName = release.versionName,
                            versionCode = release.versionCode,
                            date = release.date,
                        )
                        applySettingsSectionTitleStyle(tokens, density)
                        setPadding(0, if (index == 0) 0 else (6 * density).toInt(), 0, (4 * density).toInt())
                    })
                    if (release.notes.isNotEmpty()) {
                        val notesText = release.notes.joinToString("\n") { "• $it" }
                        content.addView(TextView(activity).apply {
                            text = notesText
                            applySettingsMessageStyle(tokens, density)
                            setPadding(0, 0, 0, (6 * density).toInt())
                        })
                    }
                }
                if (notice.hasOlderOmittedVersions) {
                    content.addView(TextView(activity).apply {
                        text = UiText.Settings.UPDATE_OLDER_RELEASES_HINT
                        applySettingsRowDescriptionStyle(tokens, density)
                        setPadding(0, (6 * density).toInt(), 0, 0)
                    })
                }
            }

            val scroll = MaxHeightScrollView(activity, maxHeightPx).apply {
                isFillViewport = false
                overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
                clipToPadding = false
                addView(
                    content,
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }

            val dialog = AlertDialog.Builder(activity, dialogThemeFor(activity))
                .setSettingsTitle(activity, UiText.Settings.UPDATE_DIALOG_TITLE)
                .setView(scroll)
                .setPositiveButton(UiText.Settings.UPDATE_BUTTON_DOWNLOAD) { _, _ ->
                    openUrl(activity, notice.downloadUrl)
                }
                .setNegativeButton(UiText.Settings.BUTTON_OK) { _, _ ->
                    RemoteUpdatePolicy.markSnoozed24h(activity, notice.latestVersionCode)
                }
                .setNeutralButton(UiText.Settings.UPDATE_BUTTON_IGNORE_VERSION) { _, _ ->
                    RemoteUpdatePolicy.markIgnored(activity, notice.latestVersionCode)
                }
                .create()
            dialog.setCancelable(true)
            dialog.setCanceledOnTouchOutside(true)
            dialog.setOnCancelListener {
                RemoteUpdatePolicy.markSnoozed24h(activity, notice.latestVersionCode)
            }
            dialog.setOnDismissListener { onFinished() }
            dialog.showSettingsDialog(density)
        } catch (t: Throwable) {
            XposedCompat.logW("[RemoteCustomDialogInstaller] show update dialog failed: ${t.message}")
            onFinished()
        }
    }

    private fun openUrl(activity: Activity, url: String) {
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (t: Throwable) {
            XposedCompat.logW("[RemoteCustomDialogInstaller] open url failed: ${t.message}")
        }
    }

    private fun finishSession() {
        synchronized(this) {
            dialogSessionActive = false
        }
    }

    private fun unregisterListener() {
        val shouldRemove = synchronized(this) {
            if (!listenerRegistered) {
                false
            } else {
                listenerRegistered = false
                true
            }
        }
        if (shouldRemove) {
            ModuleForegroundActivityTracker.removeResumeListener(resumeListener)
        }
    }
}
