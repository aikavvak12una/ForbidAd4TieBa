package com.forbidad4tieba.hook.ui.settings.forms

import android.app.AlertDialog
import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.forbidad4tieba.hook.config.CommentFilterPreferences
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.ui.SettingsSwitchSupportResolver
import com.forbidad4tieba.hook.ui.SwitchItem
import com.forbidad4tieba.hook.ui.UiStyle
import com.forbidad4tieba.hook.ui.UiStyle.applyTabularNumerals
import com.forbidad4tieba.hook.ui.UiText
import com.forbidad4tieba.hook.ui.applySettingsRowDescriptionStyle
import com.forbidad4tieba.hook.ui.applySettingsRowTitleStyle
import com.forbidad4tieba.hook.ui.showSettingsDialog
import com.forbidad4tieba.hook.ui.createDialogScrollContainer
import com.forbidad4tieba.hook.ui.createDivider
import com.forbidad4tieba.hook.ui.createSwitchRow
import com.forbidad4tieba.hook.ui.dialogThemeFor
import com.forbidad4tieba.hook.ui.findSwitchView
import com.forbidad4tieba.hook.ui.setSettingsTitle
import com.forbidad4tieba.hook.ui.settings.SettingsSliderChangeListener
import com.forbidad4tieba.hook.ui.settingsDialogContentTopPadding
import com.forbidad4tieba.hook.ui.settingsDialogPadding

internal object CommentLevelFilterForm {
    fun showCommentLevelFilterDialog(context: Context, prefs: SharedPreferences, items: List<SwitchItem>) {
        try {
            val density = context.resources.displayMetrics.density
            val tokens = UiStyle.tokens(context)
            val padding = settingsDialogPadding(density)
            val root = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(padding, settingsDialogContentTopPadding(padding), padding, 0)
            }
            val levelOptions = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPaddingRelative(padding, 0, 0, 0)
            }
            val levelLabel = TextView(context).apply {
                applySettingsRowTitleStyle(tokens, density)
                applyTabularNumerals()
            }
            levelOptions.addView(levelLabel)
            levelOptions.addView(TextView(context).apply {
                text = UiText.Settings.COMMENT_MINIMUM_LEVEL_DESC
                applySettingsRowDescriptionStyle(tokens, density)
            })
            val slider = SeekBar(context).apply {
                min = CommentFilterPreferences.MIN_LEVEL
                max = CommentFilterPreferences.MAX_LEVEL
                progress = CommentFilterPreferences.MINIMUM_LEVEL.read(prefs)
                keyProgressIncrement = 1
                splitTrack = false
                val activeTint = ColorStateList(
                    arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
                    intArrayOf(tokens.textMuted, tokens.accent),
                )
                progressTintList = activeTint
                thumbTintList = activeTint
                progressBackgroundTintList = ColorStateList.valueOf(tokens.progressTrack)
                contentDescription = UiText.Settings.COMMENT_MINIMUM_LEVEL_LABEL
            }
            levelLabel.text = UiText.Settings.commentMinimumLevel(slider.progress)
            slider.setOnSeekBarChangeListener(SettingsSliderChangeListener(
                onValueChanged = { levelLabel.text = UiText.Settings.commentMinimumLevel(it) },
                onValueCommitted = { prefs.edit().putInt(CommentFilterPreferences.KEY_MINIMUM_LEVEL, it).apply() },
            ))
            levelOptions.addView(slider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (48 * density).toInt()))
            val levelControls = mutableListOf<View>(slider)
            var levelSwitch: CompoundButton? = null
            items.forEach { item ->
                val support = SettingsSwitchSupportResolver.resolve(item.prefKey, item.supported, emptyMap())
                val row = createSwitchRow(
                    context = context, prefs = prefs, label = item.label, description = item.description,
                    prefKey = item.prefKey, padding = padding, enabled = support.supported,
                    defaultValue = support.supported && item.defaultValue,
                    statusWarning = support.statusWarning,
                    actionIcon = item.actionIcon,
                    actionContentDescription = item.actionContentDescription,
                    onActionClick = item.onActionClick,
                )
                when (item.preference) {
                    CommentFilterPreferences.LEVEL_ENABLE -> {
                        levelSwitch = findSwitchView(row)
                        root.addView(row)
                        root.addView(levelOptions)
                    }
                    CommentFilterPreferences.KEEP_WITH_REPLIES, CommentFilterPreferences.SKIP_NESTED -> {
                        if (support.supported) levelControls.add(checkNotNull(findSwitchView(row)))
                        levelOptions.addView(row)
                    }
                    CommentFilterPreferences.CONTENT_KEYWORD_ENABLE -> {
                        root.addView(createDivider(context, padding))
                        root.addView(row)
                    }
                    else -> root.addView(row)
                }
            }
            fun updateLevelOptions(enabled: Boolean) {
                levelOptions.alpha = if (enabled) 1f else 0.5f
                levelControls.forEach { it.isEnabled = enabled }
            }
            val toggle = checkNotNull(levelSwitch)
            updateLevelOptions(toggle.isChecked)
            toggle.setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean(CommentFilterPreferences.KEY_LEVEL_ENABLE, checked).apply()
                updateLevelOptions(checked)
            }
            val dialog = AlertDialog.Builder(context, dialogThemeFor(context))
                .setSettingsTitle(context, UiText.Settings.COMMENT_FILTER_LABEL)
                .setView(createDialogScrollContainer(context, root))
                .setPositiveButton(UiText.Settings.DONE, null)
                .create()
            dialog.showSettingsDialog(density)
        } catch (failure: Throwable) {
            XposedCompat.logW("[SettingsMenuHook] comment filter form failed: ${failure.message}")
        }
    }
}
