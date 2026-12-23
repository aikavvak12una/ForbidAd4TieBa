package com.forbidad4tieba.hook.ui.settings.forms

import android.app.AlertDialog
import android.content.Context
import android.content.SharedPreferences
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.forbidad4tieba.hook.config.ImageMediaPreferences
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.model.HookFeatureStatus
import com.forbidad4tieba.hook.ui.SwitchItem
import com.forbidad4tieba.hook.ui.UiStyle
import com.forbidad4tieba.hook.ui.UiText
import com.forbidad4tieba.hook.ui.applySettingsRowDescriptionStyle
import com.forbidad4tieba.hook.ui.createDialogScrollContainer
import com.forbidad4tieba.hook.ui.createSwitchRow
import com.forbidad4tieba.hook.ui.dialogThemeFor
import com.forbidad4tieba.hook.ui.setSettingsTitle
import com.forbidad4tieba.hook.ui.settings.SettingsFormSupport.descriptionWithScanSupport
import com.forbidad4tieba.hook.ui.settings.SettingsFormSupport.labelWithScanSupport
import com.forbidad4tieba.hook.ui.settings.SettingsFormSupport.resolveSwitchSupport
import com.forbidad4tieba.hook.ui.settingsDialogContentTopPadding
import com.forbidad4tieba.hook.ui.settingsDialogPadding
import com.forbidad4tieba.hook.ui.showSettingsDialog

internal object ImageMediaForm {
    fun showImageMediaDialog(
        context: Context,
        prefs: SharedPreferences,
        items: List<SwitchItem>,
        featureStatusMap: Map<String, HookFeatureStatus>,
    ) {
        try {
            val density = context.resources.displayMetrics.density
            val padding = settingsDialogPadding(density)
            val tokens = UiStyle.tokens(context)
            val root = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(padding, settingsDialogContentTopPadding(padding), padding, 0)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            }

            root.addView(TextView(context).apply {
                text = UiText.Settings.IMAGE_MEDIA_SCOPE_NOTE
                applySettingsRowDescriptionStyle(tokens, density, rightPaddingDp = 0f, bottomPaddingDp = 0f)
                setPadding(0, 0, 0, (8 * density).toInt())
            })

            val rows = items.map { it to resolveSwitchSupport(it, featureStatusMap) }
            val safeKey = ImageMediaPreferences.KEY_SAFE_UPLOAD_STRIP_METADATA
            val paused = prefs.getBoolean(safeKey, false) && rows.any { (item, support) ->
                item.prefKey == safeKey && !support.supported
            }
            for ((item, support) in rows) {
                val pauseOriginal = paused && item.prefKey == ImageMediaPreferences.KEY_PREFER_ORIGINAL_UPLOAD
                val row = createSwitchRow(
                    context = context,
                    prefs = prefs,
                    label = labelWithScanSupport(item.label, support),
                    description = descriptionWithScanSupport(item.description, support),
                    prefKey = item.prefKey,
                    padding = padding,
                    enabled = support.supported && !pauseOriginal,
                    defaultValue = if (support.supported) item.defaultValue else false,
                    statusWarning = when {
                        paused && item.prefKey == safeKey -> UiText.Settings.SAFE_UPLOAD_UNAVAILABLE
                        pauseOriginal && support.supported -> UiText.Settings.ORIGINAL_UPLOAD_PAUSED
                        else -> support.statusWarning
                    },
                )
                root.addView(row)
            }

            val dialog = AlertDialog.Builder(context, dialogThemeFor(context))
                .setSettingsTitle(context, UiText.Settings.IMAGE_MEDIA_DIALOG_TITLE)
                .setView(createDialogScrollContainer(context, root))
                .setPositiveButton(UiText.Settings.DONE, null)
                .apply {
                    if (paused) setNeutralButton(UiText.Settings.SAFE_UPLOAD_TURN_OFF) { _, _ ->
                        prefs.edit().putBoolean(safeKey, false).apply()
                    }
                }
                .create()
            dialog.showSettingsDialog(density)
        } catch (t: Throwable) {
            XposedCompat.logW("[SettingsMenuHook] showImageMediaDialog failed: ${t.message}")
        }
    }
}
