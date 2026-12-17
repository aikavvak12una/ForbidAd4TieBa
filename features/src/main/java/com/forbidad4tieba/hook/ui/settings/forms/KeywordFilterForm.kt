package com.forbidad4tieba.hook.ui.settings.forms

import android.app.AlertDialog
import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.ToggleButton
import com.forbidad4tieba.hook.config.CommentFilterPreferences
import com.forbidad4tieba.hook.config.KeywordEntry
import com.forbidad4tieba.hook.config.KeywordRegex
import com.forbidad4tieba.hook.config.KeywordRuleError
import com.forbidad4tieba.hook.config.KeywordRulePreferences
import com.forbidad4tieba.hook.config.PostFilterPreferences
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.ui.SETTINGS_ROW_DESC_SP
import com.forbidad4tieba.hook.ui.SETTINGS_ROW_TITLE_SP
import com.forbidad4tieba.hook.ui.SETTINGS_SECTION_TITLE_SP
import com.forbidad4tieba.hook.ui.UiStyle
import com.forbidad4tieba.hook.ui.UiStyle.applyTabularNumerals
import com.forbidad4tieba.hook.ui.UiText.Settings as Text
import com.forbidad4tieba.hook.ui.dialogThemeFor
import com.forbidad4tieba.hook.ui.setSettingsTitle
import com.forbidad4tieba.hook.ui.settings.SettingsInputViews.doAfterTextChanged
import com.forbidad4tieba.hook.ui.settings.SettingsInputViews.prepareSettingsDialogWindowForInput
import com.forbidad4tieba.hook.ui.settings.SettingsInputViews.styleMultilineInput
import com.forbidad4tieba.hook.ui.settingsDialogContentTopPadding
import com.forbidad4tieba.hook.ui.settingsDialogPadding
import com.forbidad4tieba.hook.ui.showSettingsDialog

internal object KeywordFilterForm {
    private const val RULE_CORNER_DP = 6

    fun showCustomPostFilterKeywordDialog(context: Context, prefs: SharedPreferences) = showKeywordDialog(
        context, prefs, PostFilterPreferences.forumRules,
        Text.CUSTOM_POST_FILTER_KEYWORD_DIALOG_TITLE, Text.CUSTOM_POST_FILTER_KEYWORD_GUIDE,
    )

    fun showCustomPostFilterContentKeywordDialog(context: Context, prefs: SharedPreferences) = showKeywordDialog(
        context, prefs, PostFilterPreferences.contentRules,
        Text.CUSTOM_POST_FILTER_CONTENT_KEYWORD_DIALOG_TITLE, Text.CUSTOM_POST_FILTER_CONTENT_KEYWORD_GUIDE,
    )

    fun showCommentFilterKeywordDialog(context: Context, prefs: SharedPreferences) = showKeywordDialog(
        context, prefs, CommentFilterPreferences.contentRules,
        Text.COMMENT_KEYWORD_FILTER_DIALOG_TITLE, Text.COMMENT_KEYWORD_FILTER_GUIDE,
    )

    private fun showKeywordDialog(
        context: Context,
        prefs: SharedPreferences,
        rules: KeywordRulePreferences,
        title: String,
        guide: String,
    ) {
        try {
            val tokens = UiStyle.tokens(context)
            val density = context.resources.displayMetrics.density
            fun dp(value: Int) = (value * density).toInt()
            fun label(size: Float, color: Int) = TextView(context).apply {
                textSize = size
                setTextColor(color)
                includeFontPadding = false
                setLineSpacing(dp(3).toFloat(), 1f)
            }
            val input = EditText(context).apply {
                styleMultilineInput(tokens, density)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                    InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                maxLines = 3
                setPadding(dp(10), dp(8), dp(10), dp(8))
            }
            val regex = ToggleButton(context).apply {
                fun colors(on: Int, off: Int) = ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(on, off),
                )
                textOn = Text.KEYWORD_REGEX
                textOff = Text.KEYWORD_REGEX
                isChecked = false
                textSize = SETTINGS_SECTION_TITLE_SP
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(colors(tokens.accent, tokens.textSecondary))
                stateListAnimator = null
                backgroundTintList = null
                val fill = GradientDrawable().apply {
                    cornerRadius = dp(RULE_CORNER_DP).toFloat()
                    setColor(colors(tokens.accentSoft, tokens.surfaceAlt))
                }
                val ripple = RippleDrawable(ColorStateList.valueOf(tokens.divider), fill, null)
                background = InsetDrawable(ripple, 0, dp(8), 0, dp(8))
                setPadding(dp(10), dp(12), dp(10), dp(12))
                minWidth = 0
                minimumWidth = dp(52)
                minHeight = dp(48)
            }
            val addButton = Button(context).apply {
                UiStyle.paintScanActionButton(this, density, tokens.accent)
                text = Text.CUSTOM_POST_FILTER_USER_ADD
                typeface = Typeface.DEFAULT_BOLD
                minimumWidth = dp(48)
                minimumHeight = dp(48)
                UiStyle.setButtonEnabledState(this, false)
            }
            val inputRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(6)
                })
                addView(regex)
                addView(addButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6) })
            }
            val help = label(SETTINGS_ROW_DESC_SP, tokens.textSecondary).apply {
                setPadding(0, dp(6), 0, 0)
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            }
            val summary = label(SETTINGS_SECTION_TITLE_SP, tokens.textPrimary).apply {
                typeface = Typeface.DEFAULT_BOLD
                applyTabularNumerals()
                setPadding(0, dp(12), 0, dp(4))
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            }
            val list = ListView(context).apply {
                divider = ColorDrawable(tokens.divider)
                dividerHeight = dp(1)
                itemsCanFocus = true
            }
            var entries = rules.entries(prefs)
            var showingIssue = false
            fun showHelp(issue: KeywordRuleError? = null) {
                showingIssue = issue != null
                help.setTextColor(if (issue == null) tokens.textSecondary else tokens.danger)
                help.text = when (issue) {
                    null -> if (regex.isChecked) Text.KEYWORD_REGEX_FORMAT else Text.KEYWORD_FORMAT
                    KeywordRuleError.EMPTY -> Text.KEYWORD_EMPTY
                    KeywordRuleError.DUPLICATE -> Text.KEYWORD_DUPLICATE
                    KeywordRuleError.SYNTAX -> Text.KEYWORD_REGEX_INVALID
                    KeywordRuleError.EMPTY_MATCH -> Text.KEYWORD_REGEX_EMPTY
                    KeywordRuleError.COMPLEXITY -> Text.keywordRegexComplexity(KeywordRegex.MAX_LENGTH)
                    KeywordRuleError.LIMIT -> Text.keywordRegexLimit(KeywordRegex.MAX_COUNT)
                }
            }
            fun refreshSummary() {
                summary.text = if (entries.isEmpty()) Text.KEYWORD_NO_RULES
                    else Text.keywordCount(entries.size, entries.count { it.regex })
                list.visibility = if (entries.isEmpty()) View.GONE else View.VISIBLE
            }
            val adapter = object : BaseAdapter() {
                override fun getCount() = entries.size
                override fun getItem(position: Int) = entries[position]
                override fun getItemId(position: Int) = position.toLong()
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                    val row = convertView as? RuleRow ?: RuleRow(context, tokens, density)
                    val entry = getItem(position)
                    row.bind(entry) {
                        rules.remove(prefs, entry)
                        entries = rules.entries(prefs)
                        notifyDataSetChanged()
                        refreshSummary()
                        showHelp()
                    }
                    return row
                }
            }
            list.adapter = adapter
            fun updateMode() {
                input.hint = if (regex.isChecked) Text.KEYWORD_REGEX_HINT else Text.KEYWORD_HINT
                showHelp()
            }
            regex.setOnCheckedChangeListener { _, _ -> updateMode() }
            input.doAfterTextChanged { value ->
                val canAdd = value.isNotBlank()
                if (addButton.isEnabled != canAdd) UiStyle.setButtonEnabledState(addButton, canAdd)
                if (showingIssue) showHelp()
            }
            addButton.setOnClickListener {
                val issue = rules.add(prefs, input.text.toString(), regex.isChecked)
                if (issue != null) {
                    showHelp(issue)
                    return@setOnClickListener
                }
                input.text.clear()
                entries = rules.entries(prefs)
                adapter.notifyDataSetChanged()
                refreshSummary()
                list.setSelection(entries.indexOfLast { it.regex == regex.isChecked })
            }
            updateMode()
            refreshSummary()
            val container = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                val padding = settingsDialogPadding(density)
                setPadding(padding, settingsDialogContentTopPadding(padding), padding, 0)
                addView(label(SETTINGS_SECTION_TITLE_SP, tokens.textSecondary).apply {
                    text = guide
                    setPadding(0, 0, 0, dp(8))
                })
                addView(inputRow)
                addView(help)
                addView(summary)
                addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            val dialog = AlertDialog.Builder(context, dialogThemeFor(context))
                .setSettingsTitle(context, title)
                .setView(container)
                .setPositiveButton(Text.DONE, null)
                .create()
            dialog.showSettingsDialog(density)
            dialog.window?.let(::prepareSettingsDialogWindowForInput)
        } catch (failure: Throwable) {
            XposedCompat.logW("[SettingsMenuHook] keyword filter form failed: ${failure.message}")
        }
    }

    private class RuleRow(context: Context, private val tokens: UiStyle.Tokens, density: Float) : LinearLayout(context) {
        private val kind = TextView(context)
        private val value = TextView(context)
        private val remove = Button(context)

        init {
            fun dp(value: Int) = (value * density).toInt()
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            kind.textSize = SETTINGS_ROW_DESC_SP
            kind.gravity = Gravity.CENTER
            kind.setPadding(dp(7), dp(4), dp(7), dp(4))
            kind.minWidth = kind.paint.measureText(Text.KEYWORD_LITERAL).toInt() + kind.paddingLeft + kind.paddingRight
            kind.background = GradientDrawable().apply {
                cornerRadius = dp(RULE_CORNER_DP).toFloat()
            }
            value.textSize = SETTINGS_ROW_TITLE_SP
            value.setTextColor(tokens.textPrimary)
            value.setPadding(dp(10), dp(10), 0, dp(10))
            UiStyle.paintScanActionButton(remove, density, tokens.danger)
            remove.text = Text.CUSTOM_POST_FILTER_USER_REMOVE
            remove.minimumWidth = dp(48)
            remove.minimumHeight = dp(48)
            addView(kind)
            addView(value, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(remove)
        }

        fun bind(entry: KeywordEntry, onRemove: () -> Unit) {
            kind.text = if (entry.regex) Text.KEYWORD_REGEX else Text.KEYWORD_LITERAL
            kind.setTextColor(if (entry.regex) tokens.accent else tokens.textSecondary)
            (kind.background as GradientDrawable).setColor(if (entry.regex) tokens.accentSoft else tokens.surfaceAlt)
            value.text = entry.text
            remove.contentDescription = Text.keywordRemove(kind.text.toString(), entry.text)
            remove.setOnClickListener { onRemove() }
        }
    }
}
