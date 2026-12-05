package com.forbidad4tieba.hook.ui.settings.forms

import android.app.AlertDialog
import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import com.forbidad4tieba.hook.config.LzlStyle
import com.forbidad4tieba.hook.config.LzlStylePreferences
import com.forbidad4tieba.hook.config.readOnlyValues
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.model.HookFeatureStatus
import com.forbidad4tieba.hook.ui.SwitchItem
import com.forbidad4tieba.hook.ui.UiStyle
import com.forbidad4tieba.hook.ui.UiText
import com.forbidad4tieba.hook.ui.applySettingsRowDescriptionStyle
import com.forbidad4tieba.hook.ui.applySettingsRowTitleStyle
import com.forbidad4tieba.hook.ui.createDialogScrollContainer
import com.forbidad4tieba.hook.ui.dialogThemeFor
import com.forbidad4tieba.hook.ui.setSettingsTitle
import com.forbidad4tieba.hook.ui.settings.SettingsFormSupport.labelWithScanSupport
import com.forbidad4tieba.hook.ui.settings.SettingsFormSupport.resolveSwitchSupport
import com.forbidad4tieba.hook.ui.settingsDialogContentTopPadding
import com.forbidad4tieba.hook.ui.settingsDialogPadding
import com.forbidad4tieba.hook.ui.settingsRowVerticalPadding
import com.forbidad4tieba.hook.ui.showSettingsDialog

internal object LzlStyleForm {
    fun show(context: Context, prefs: SharedPreferences, earliest: SwitchItem, featureStatusMap: Map<String, HookFeatureStatus>) {
        try {
            val density = context.resources.displayMetrics.density
            val padding = settingsDialogPadding(density)
            val tokens = UiStyle.tokens(context)
            val support = resolveSwitchSupport(earliest, featureStatusMap)
            val choices = listOf(
                LzlStyle.NEW to false,
                LzlStyle.OLD to false,
                LzlStyle.OLD to true,
            )
            val labels = listOf(UiText.Settings.LZL_STYLE_NEW, UiText.Settings.LZL_STYLE_OLD_DEFAULT,
                labelWithScanSupport(UiText.Settings.LZL_STYLE_OLD_EARLIEST, support))
            val group = RadioGroup(context).apply { orientation = RadioGroup.VERTICAL }
            val buttons = choices.mapIndexed { index, choice ->
                RadioButton(context).apply {
                    id = View.generateViewId()
                    text = labels[index]
                    isEnabled = !choice.second || support.supported
                    applySettingsRowTitleStyle(tokens, density, enabled = isEnabled)
                    buttonTintList = ColorStateList(
                        arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf(android.R.attr.state_checked), intArrayOf()),
                        intArrayOf(tokens.textMuted, tokens.accent, tokens.accentTrackOff),
                    )
                    val verticalPadding = settingsRowVerticalPadding(density)
                    setPadding(0, verticalPadding, 0, verticalPadding)
                    minimumHeight = (48 * density).toInt()
                }.also { group.addView(it, RadioGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
            }
            val style = LzlStylePreferences.readStyle(prefs.readOnlyValues())
            val selected = if (style == LzlStyle.NEW) 0 else if (LzlStylePreferences.DEFAULT_EARLIEST.read(prefs)) 2 else 1
            group.check(buttons[selected].id)
            group.setOnCheckedChangeListener { _, checkedId ->
                val index = buttons.indexOfFirst { it.id == checkedId && it.isEnabled }
                if (index < 0) return@setOnCheckedChangeListener
                val (chosenStyle, earliestSort) = choices[index]
                prefs.edit().putInt(LzlStylePreferences.KEY_STYLE, chosenStyle.storedValue)
                    .putBoolean(earliest.prefKey, earliestSort).apply()
            }
            val root = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(padding, settingsDialogContentTopPadding(padding), padding, 0)
                addView(group)
                support.note?.let { note -> addView(TextView(context).apply {
                    text = note
                    applySettingsRowDescriptionStyle(tokens, density, rightPaddingDp = 0f)
                }) }
            }
            val dialog = AlertDialog.Builder(context, dialogThemeFor(context))
                .setSettingsTitle(context, UiText.Settings.LZL_STYLE_TITLE)
                .setView(createDialogScrollContainer(context, root))
                .setPositiveButton(UiText.Settings.DONE, null)
                .create()
            dialog.showSettingsDialog(density)
        } catch (failure: Throwable) {
            XposedCompat.logW("[SettingsMenuHook] comment style dialog failed: ${failure.message}")
        }
    }
}
