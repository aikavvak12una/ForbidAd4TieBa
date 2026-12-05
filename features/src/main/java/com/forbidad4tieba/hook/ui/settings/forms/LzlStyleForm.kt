package com.forbidad4tieba.hook.ui.settings.forms

import android.app.AlertDialog
import android.content.Context
import android.content.SharedPreferences
import com.forbidad4tieba.hook.config.LzlStyle
import com.forbidad4tieba.hook.config.LzlStylePreferences
import com.forbidad4tieba.hook.config.readOnlyValues
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.ui.UiText
import com.forbidad4tieba.hook.ui.dialogThemeFor
import com.forbidad4tieba.hook.ui.setSettingsTitle
import com.forbidad4tieba.hook.ui.showSettingsDialog

internal object LzlStyleForm {
    fun show(context: Context, prefs: SharedPreferences) {
        try {
            val choices = LzlStyle.entries
            val selected = LzlStylePreferences.readStyle(prefs.readOnlyValues())
            val labels = choices.map { when (it) {
                LzlStyle.NEW -> UiText.Settings.LZL_STYLE_NEW
                LzlStyle.OLD -> UiText.Settings.LZL_STYLE_OLD
            } }.toTypedArray()
            val dialog = AlertDialog.Builder(context, dialogThemeFor(context))
                .setSettingsTitle(context, UiText.Settings.LZL_STYLE_TITLE)
                .setSingleChoiceItems(labels, choices.indexOf(selected)) { _, index ->
                    val value = choices[index].storedValue
                    if (LzlStylePreferences.STYLE.read(prefs) != value) {
                        prefs.edit().putInt(LzlStylePreferences.KEY_STYLE, value).apply()
                    }
                }
                .setPositiveButton(UiText.Settings.DONE, null)
                .create()
            dialog.showSettingsDialog(context.resources.displayMetrics.density)
        } catch (failure: Throwable) {
            XposedCompat.logW("[SettingsMenuHook] comment style dialog failed: ${failure.message}")
        }
    }
}
