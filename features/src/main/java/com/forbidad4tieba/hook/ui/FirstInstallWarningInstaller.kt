package com.forbidad4tieba.hook.ui

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import com.forbidad4tieba.hook.config.FirstInstallWarningState
import com.forbidad4tieba.hook.core.Constants
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.ui.UiStyle.applyTabularNumerals

/**
 * Presents the one-time first-install disclaimer dialog on MainTabActivity via
 * ModuleForegroundActivityTracker (no Xposed Activity.onResume hook required).
 */
internal object FirstInstallWarningInstaller {
    private const val CONFIRM_DELAY_SECONDS = 10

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

    private fun tryStart(activity: Activity?): Boolean {
        if (
            activity == null ||
            activity.packageName != Constants.TARGET_PACKAGE ||
            activity.javaClass.name != StableTiebaHookPoints.MAIN_TAB_ACTIVITY_CLASS ||
            activity.isFinishing ||
            activity.isDestroyed
        ) {
            return false
        }
        if (!FirstInstallWarningState.isPending(activity)) {
            unregisterListener()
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
            if (
                activity.isFinishing ||
                activity.isDestroyed ||
                !FirstInstallWarningState.isPending(activity)
            ) {
                finishSession(relistenIfPending = FirstInstallWarningState.isPending(activity))
                ModuleDialogQueue.finishCurrent()
                return@enqueue
            }
            displayWarningDialog(activity) {
                finishSession(relistenIfPending = FirstInstallWarningState.isPending(activity))
                ModuleDialogQueue.finishCurrent()
            }
        }
        return true
    }

    private fun displayWarningDialog(
        activity: Activity,
        onFinished: () -> Unit,
    ) {
        try {
            val tokens = UiStyle.tokens(activity)
            val density = activity.resources.displayMetrics.density
            val padding = settingsDialogPadding(density)
            val messageView = TextView(activity).apply {
                text = UiText.Settings.FIRST_INSTALL_WARNING_MESSAGE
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

            val handler = Handler(Looper.getMainLooper())
            var countdownRunnable: Runnable? = null
            val dialog = AlertDialog.Builder(activity, dialogThemeFor(activity))
                .setSettingsTitle(activity, UiText.Settings.FIRST_INSTALL_WARNING_TITLE)
                .setView(scroll)
                .setPositiveButton(
                    UiText.Settings.firstInstallWarningConfirmWaiting(CONFIRM_DELAY_SECONDS),
                    null,
                )
                .create()
            dialog.setCancelable(false)
            dialog.setCanceledOnTouchOutside(false)

            dialog.setOnShowListener {
                val confirmButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                confirmButton.setTextColor(tokens.danger)
                confirmButton.applyTabularNumerals()
                var secondsLeft = CONFIRM_DELAY_SECONDS
                confirmButton.updateButtonEnabledState(false)

                countdownRunnable = object : Runnable {
                    override fun run() {
                        secondsLeft -= 1
                        if (secondsLeft <= 0) {
                            confirmButton.text = UiText.Settings.BUTTON_OK
                            confirmButton.updateButtonEnabledState(true)
                        } else {
                            confirmButton.text =
                                UiText.Settings.firstInstallWarningConfirmWaiting(secondsLeft)
                            handler.postDelayed(this, 1000L)
                        }
                    }
                }
                handler.postDelayed(countdownRunnable!!, 1000L)

                confirmButton.setOnClickListener {
                    confirmButton.updateButtonEnabledState(false)
                    kotlin.concurrent.thread(name = "tbhook-warning-save", isDaemon = true) {
                        val saved = try {
                            FirstInstallWarningState.markAcknowledged(activity)
                        } catch (failure: Exception) {
                            XposedCompat.logW("[FirstInstallWarning] save failed: " + failure.javaClass.simpleName)
                            false
                        }
                        handler.post {
                            if (!dialog.isShowing || activity.isFinishing || activity.isDestroyed) return@post
                            if (saved) dialog.dismiss() else {
                                confirmButton.updateButtonEnabledState(true)
                                android.widget.Toast.makeText(activity, UiText.Settings.WARNING_SAVE_FAILED,
                                    android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            }
            dialog.setOnDismissListener {
                countdownRunnable?.let { handler.removeCallbacks(it) }
                onFinished()
            }
            dialog.showSettingsDialog(density)
        } catch (t: Throwable) {
            XposedCompat.logW("[FirstInstallWarning] show dialog failed: ${t.message}")
            onFinished()
        }
    }

    private fun finishSession(relistenIfPending: Boolean) {
        synchronized(this) {
            dialogSessionActive = false
        }
        if (relistenIfPending) {
            ensureListening()
        }
    }

    private fun unregisterListener() {
        val shouldRemove = synchronized(this) {
            if (!listenerRegistered) false else {
                listenerRegistered = false
                true
            }
        }
        if (shouldRemove) {
            ModuleForegroundActivityTracker.removeResumeListener(resumeListener)
        }
    }
}
