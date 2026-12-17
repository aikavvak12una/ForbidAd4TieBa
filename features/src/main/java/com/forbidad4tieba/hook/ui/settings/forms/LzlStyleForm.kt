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
import android.widget.SeekBar
import android.widget.TextView
import com.forbidad4tieba.hook.config.LzlStyle
import com.forbidad4tieba.hook.config.LzlStylePreferences
import com.forbidad4tieba.hook.config.readOnlyValues
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.HookFeatureStatus
import com.forbidad4tieba.hook.ui.SwitchItem
import com.forbidad4tieba.hook.ui.UiStyle
import com.forbidad4tieba.hook.ui.UiStyle.applyTabularNumerals
import com.forbidad4tieba.hook.ui.UiText
import com.forbidad4tieba.hook.ui.applySettingsRowDescriptionStyle
import com.forbidad4tieba.hook.ui.applySettingsRowTitleStyle
import com.forbidad4tieba.hook.ui.createDialogScrollContainer
import com.forbidad4tieba.hook.ui.createDivider
import com.forbidad4tieba.hook.ui.dialogThemeFor
import com.forbidad4tieba.hook.ui.setSettingsTitle
import com.forbidad4tieba.hook.ui.settings.SettingsFormSupport.labelWithScanSupport
import com.forbidad4tieba.hook.ui.settings.SettingsFormSupport.resolveSwitchSupport
import com.forbidad4tieba.hook.ui.settings.SettingsSliderChangeListener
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
            val fontScaleSupported = featureStatusMap.isEmpty() ||
                (featureStatusMap[HookFeatureKey.LZL_FONT_SCALE]?.isSupported() == true)
            val choices = listOf(
                LzlStyle.NEW to false,
                LzlStyle.OLD to false,
                LzlStyle.OLD to true,
            )
            val labels = listOf(
                UiText.Settings.LZL_STYLE_NEW,
                UiText.Settings.LZL_STYLE_OLD_DEFAULT,
                labelWithScanSupport(UiText.Settings.LZL_STYLE_OLD_EARLIEST, support),
            )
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
            val values = prefs.readOnlyValues()
            val style = LzlStylePreferences.readStyle(values)
            val selected = if (style == LzlStyle.NEW) 0 else if (LzlStylePreferences.DEFAULT_EARLIEST.read(prefs)) 2 else 1
            group.check(buttons[selected].id)
            group.setOnCheckedChangeListener { _, checkedId ->
                val index = buttons.indexOfFirst { it.id == checkedId && it.isEnabled }
                if (index < 0) return@setOnCheckedChangeListener
                val (chosenStyle, earliestSort) = choices[index]
                prefs.edit().putInt(LzlStylePreferences.KEY_STYLE, chosenStyle.storedValue)
                    .putBoolean(earliest.prefKey, earliestSort).apply()
            }

            val currentPercent = LzlStylePreferences.readFontScalePercent(values)
            val stepCount = (LzlStylePreferences.MAX_FONT_SCALE_PERCENT - LzlStylePreferences.MIN_FONT_SCALE_PERCENT) /
                LzlStylePreferences.FONT_SCALE_STEP
            fun stepToPercent(step: Int): Int =
                LzlStylePreferences.MIN_FONT_SCALE_PERCENT + step * LzlStylePreferences.FONT_SCALE_STEP

            val fontScaleLabel = TextView(context).apply {
                applySettingsRowTitleStyle(tokens, density, enabled = fontScaleSupported)
                applyTabularNumerals()
                text = UiText.Settings.lzlFontScaleTitle(currentPercent)
                setPadding(0, settingsRowVerticalPadding(density), 0, 0)
            }
            val fontScaleDesc = TextView(context).apply {
                text = UiText.Settings.LZL_FONT_SCALE_DESC
                applySettingsRowDescriptionStyle(tokens, density, rightPaddingDp = 0f)
            }
            val fontScaleSlider = SeekBar(context).apply {
                max = stepCount
                progress = ((currentPercent - LzlStylePreferences.MIN_FONT_SCALE_PERCENT) /
                    LzlStylePreferences.FONT_SCALE_STEP).coerceIn(0, stepCount)
                keyProgressIncrement = 1
                splitTrack = false
                isEnabled = fontScaleSupported
                val tint = if (fontScaleSupported) tokens.accent else tokens.textMuted
                progressTintList = ColorStateList.valueOf(tint)
                thumbTintList = ColorStateList.valueOf(tint)
                progressBackgroundTintList = ColorStateList.valueOf(tokens.progressTrack)
                contentDescription = UiText.Settings.LZL_FONT_SCALE_LABEL
                setOnSeekBarChangeListener(SettingsSliderChangeListener(
                    onValueChanged = { step ->
                        fontScaleLabel.text = UiText.Settings.lzlFontScaleTitle(stepToPercent(step))
                    },
                    onValueCommitted = { step ->
                        prefs.edit().putInt(LzlStylePreferences.KEY_FONT_SCALE_PERCENT, stepToPercent(step)).apply()
                    },
                ))
            }

            val root = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(padding, settingsDialogContentTopPadding(padding), padding, 0)
                addView(group)
                support.note?.let { note ->
                    addView(TextView(context).apply {
                        text = note
                        applySettingsRowDescriptionStyle(tokens, density, rightPaddingDp = 0f)
                    })
                }
                addView(createDivider(context, 0))
                addView(fontScaleLabel)
                addView(fontScaleDesc)
                addView(fontScaleSlider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (48 * density).toInt()))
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
