package com.forbidad4tieba.hook.ui

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import com.forbidad4tieba.hook.utils.ClearableInputRow

/** Presents search input; page ownership and cache/request decisions stay with the caller. */
internal object CollectionSearchDialog {
    fun show(
        activity: Activity,
        currentQuery: String,
        onSearch: (String) -> Unit,
        onClearQuery: () -> Unit,
        onRefresh: () -> Unit,
    ) {
        showInputDialog(
            activity = activity,
            title = UiText.CollectionSearch.DIALOG_TITLE,
            hint = UiText.CollectionSearch.DIALOG_HINT,
            clearSymbol = UiText.CollectionSearch.INPUT_CLEAR_SYMBOL,
            positiveLabel = UiText.CollectionSearch.DIALOG_ACTION_SEARCH,
            currentQuery = currentQuery,
            unfocusedUnderlineAlpha = 0.64f,
            neutralLabel = UiText.CollectionSearch.DIALOG_ACTION_SYNC,
            onNeutral = onRefresh,
            onSearch = onSearch,
            onClear = onClearQuery,
        )
    }

    fun showInputDialog(
        activity: Activity,
        title: String,
        hint: String,
        clearSymbol: String,
        positiveLabel: String,
        currentQuery: String,
        unfocusedUnderlineAlpha: Float = 0.72f,
        neutralLabel: String? = null,
        onNeutral: (() -> Unit)? = null,
        onSearch: (String) -> Unit,
        onClear: () -> Unit,
    ) {
        val density = activity.resources.displayMetrics.density
        val tokens = UiStyle.tokens(activity)
        val hPad = (24 * density).toInt()
        val vPad = (10 * density).toInt()
        val input = EditText(activity).apply {
            this.hint = hint
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
            setText(currentQuery)
            setSelection(text?.length ?: 0)
            setPadding(0, vPad, 0, vPad)
            textSize = 14.5f
            setTextColor(tokens.textPrimary)
            setHintTextColor(tokens.textMuted)
            background = null
        }
        val inputRow = ClearableInputRow.create(
            activity = activity,
            input = input,
            initialText = currentQuery,
            clearSymbol = clearSymbol,
            verticalPadding = vPad,
            onClear = onClear,
        )
        val underline = View(activity).apply {
            setBackgroundColor(tokens.accent)
            alpha = unfocusedUnderlineAlpha
        }
        input.onFocusChangeListener = View.OnFocusChangeListener { _, hasFocus ->
            underline.alpha = if (hasFocus) 1.0f else unfocusedUnderlineAlpha
        }
        val inputContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(hPad, (8 * density).toInt(), hPad, (4 * density).toInt())
            addView(
                inputRow,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
            addView(
                underline,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    (2.0f * density).toInt().coerceAtLeast(1),
                ).apply { topMargin = (2 * density).toInt() },
            )
        }

        val builder = AlertDialog.Builder(activity, dialogThemeFor(activity))
            .setTitle(title)
            .setView(inputContainer)
            .setPositiveButton(positiveLabel) { _, _ ->
                onSearch(input.text?.toString().orEmpty().trim())
            }
            .setNegativeButton(UiText.Settings.BUTTON_CANCEL, null)
        if (neutralLabel != null && onNeutral != null) {
            builder.setNeutralButton(neutralLabel) { _, _ -> onNeutral() }
        }
        val dialog = builder.create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.apply {
                isAllCaps = false
                setTextColor(tokens.accent)
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.apply {
                isAllCaps = false
                setTextColor(tokens.accent)
            }
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.apply {
                isAllCaps = false
                setTextColor(tokens.textSecondary)
            }
        }
        dialog.showSettingsDialog(density)
    }
}
