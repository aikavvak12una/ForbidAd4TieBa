package com.forbidad4tieba.hook.ui

import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.AbsListView
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import com.forbidad4tieba.hook.core.XposedCompat
import kotlin.math.max

internal const val SETTINGS_DIALOG_PADDING_DP = 20f
internal const val SETTINGS_DIALOG_TITLE_SP = 22f
internal const val SETTINGS_SECTION_TITLE_SP = 13.5f
internal const val SETTINGS_ROW_TITLE_SP = 14.5f
internal const val SETTINGS_ROW_DESC_SP = 11.5f
internal const val SETTINGS_BRAND_TAG_SP = 11.5f
internal const val SETTINGS_INPUT_TEXT_SP = 14.5f
internal const val SETTINGS_VALUE_TEXT_SP = 13f
internal const val SETTINGS_ROW_VERTICAL_PADDING_RATIO = 0.46f
internal const val SETTINGS_DIALOG_TITLE_BOTTOM_PADDING_RATIO = 0.30f
internal const val SETTINGS_DIALOG_CONTENT_TOP_PADDING_RATIO = 0.50f
internal const val SETTINGS_ROOT_CONTENT_VERTICAL_PADDING_RATIO = 0.40f
internal const val SETTINGS_ROOT_GROUP_GAP_DP = 8f
internal const val SETTINGS_ROOT_SECTION_TOP_PADDING_RATIO = 0.55f
internal const val SETTINGS_ROOT_SECTION_BOTTOM_PADDING_RATIO = 0.24f
internal const val SETTINGS_SUBMENU_SECTION_TOP_PADDING_RATIO = 0.15f
internal const val SETTINGS_SUBMENU_SECTION_BOTTOM_PADDING_RATIO = 0.06f
internal const val SETTINGS_DIVIDER_VERTICAL_MARGIN_RATIO = 0.25f
internal const val SETTINGS_DESC_TOP_PADDING_DP = 3f
internal const val SETTINGS_DESC_RIGHT_PADDING_DP = 14f

private const val SETTINGS_BRAND_TAG_VIEW_TAG = "settings_brand_tag"
private const val SETTINGS_SCROLL_FADE_DP = 48f

internal fun settingsDialogPadding(density: Float): Int {
    return (SETTINGS_DIALOG_PADDING_DP * density).toInt()
}

internal fun settingsRowVerticalPadding(density: Float): Int {
    return (settingsDialogPadding(density) * SETTINGS_ROW_VERTICAL_PADDING_RATIO).toInt()
}

internal fun settingsDialogTitleBottomPadding(padding: Int): Int {
    return (padding * SETTINGS_DIALOG_TITLE_BOTTOM_PADDING_RATIO).toInt()
}

internal fun settingsDialogContentTopPadding(padding: Int): Int {
    return (padding * SETTINGS_DIALOG_CONTENT_TOP_PADDING_RATIO).toInt()
}

internal fun settingsRootContentVerticalPadding(padding: Int): Int {
    return (padding * SETTINGS_ROOT_CONTENT_VERTICAL_PADDING_RATIO).toInt()
}

internal fun TextView.applySettingsDialogTitleStyle(
    tokens: UiStyle.Tokens,
    density: Float,
) {
    textSize = SETTINGS_DIALOG_TITLE_SP
    letterSpacing = 0.02f
    setTextColor(tokens.textPrimary)
    typeface = Typeface.DEFAULT_BOLD
    gravity = Gravity.START or Gravity.CENTER_VERTICAL
    includeFontPadding = false
    setLineSpacing(1.5f * density, 1f)
}

internal fun TextView.applySettingsBrandTagStyle(
    tokens: UiStyle.Tokens,
    density: Float,
) {
    textSize = SETTINGS_BRAND_TAG_SP
    letterSpacing = 0.06f
    typeface = Typeface.MONOSPACE
    setTextColor(tokens.textMuted)
    includeFontPadding = false
    setPadding(0, (2 * density).toInt(), 0, 0)
}

internal fun TextView.applySettingsSectionTitleStyle(
    tokens: UiStyle.Tokens,
    density: Float,
) {
    textSize = SETTINGS_SECTION_TITLE_SP
    letterSpacing = 0.04f
    setTextColor(tokens.accent)
    typeface = Typeface.DEFAULT_BOLD
    includeFontPadding = false
    setLineSpacing(1f * density, 1f)
}

internal fun TextView.applySettingsRowTitleStyle(
    tokens: UiStyle.Tokens,
    density: Float,
    enabled: Boolean = true,
) {
    textSize = SETTINGS_ROW_TITLE_SP
    setTextColor(if (enabled) tokens.textPrimary else tokens.textMuted)
    typeface = Typeface.DEFAULT_BOLD
    includeFontPadding = false
    setLineSpacing(1.5f * density, 1f)
}

internal fun TextView.applySettingsRowDescriptionStyle(
    tokens: UiStyle.Tokens,
    density: Float,
    enabled: Boolean = true,
    rightPaddingDp: Float = SETTINGS_DESC_RIGHT_PADDING_DP,
    bottomPaddingDp: Float = 0f,
) {
    textSize = SETTINGS_ROW_DESC_SP
    setTextColor(if (enabled) tokens.textSecondary else tokens.textMuted)
    setPadding(
        0,
        (SETTINGS_DESC_TOP_PADDING_DP * density).toInt(),
        (rightPaddingDp * density).toInt(),
        (bottomPaddingDp * density).toInt(),
    )
    includeFontPadding = false
    setLineSpacing(1f * density, 1f)
}

internal fun TextView.applySettingsMessageStyle(
    tokens: UiStyle.Tokens,
    density: Float,
    primary: Boolean = true,
) {
    textSize = SETTINGS_ROW_TITLE_SP
    setTextColor(if (primary) tokens.textPrimary else tokens.textSecondary)
    includeFontPadding = false
    setLineSpacing(2f * density, 1f)
}

internal fun TextView.applySettingsCodeTextStyle(
    tokens: UiStyle.Tokens,
    density: Float,
    muted: Boolean = false,
) {
    textSize = SETTINGS_ROW_DESC_SP
    typeface = Typeface.MONOSPACE
    setTextColor(if (muted) tokens.textMuted else tokens.textPrimary)
    includeFontPadding = false
    setLineSpacing(1.5f * density, 1f)
}

internal fun createSettingsDialogTitleView(context: Context, title: String): View {
    val density = context.resources.displayMetrics.density
    val padding = settingsDialogPadding(density)
    val tokens = UiStyle.tokens(context)
    return LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(padding, padding, padding, settingsDialogTitleBottomPadding(padding))
        addView(TextView(context).apply {
            id = android.R.id.title
            text = title
            applySettingsDialogTitleStyle(tokens, density)
        })
        addView(TextView(context).apply {
            tag = SETTINGS_BRAND_TAG_VIEW_TAG
            text = UiText.Settings.BRAND_TAG
            applySettingsBrandTagStyle(tokens, density)
        }.also { UiStyle.animateBrandTagShimmer(it) })
    }
}

internal fun AlertDialog.Builder.setSettingsTitle(
    context: Context,
    title: String,
): AlertDialog.Builder {
    return setCustomTitle(createSettingsDialogTitleView(context, title))
}

internal fun Dialog.showSettingsDialog(density: Float, fullScreen: Boolean = false) {
    // Inflate the panels before styling so the first layout uses the final geometry.
    create()
    window?.let { window ->
        window.setWindowAnimations(0)
        if (fullScreen) {
            window.setBackgroundDrawableResource(android.R.color.transparent)
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        } else {
            applyUnifiedDialogCardStyle(window, density)
            clearSystemDialogCustomPanelPadding(window)
            applyStableDialogWindowLayout(window, density)
            applySettingsScrollHints(window.decorView, (SETTINGS_SCROLL_FADE_DP * density).toInt().coerceAtLeast(1))
        }
        window.decorView.alpha = 0f
    }
    show()
    if (fullScreen) window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    window?.decorView?.let { decor ->
        // Keep the first frame transparent until the existing OnShow setup has run.
        decor.post {
            if (isShowing) {
                decor.animate().cancel()
                decor.alpha = 0f
                decor.animate()
                    .alpha(1f)
                    .setStartDelay(0)
                    .setDuration(160)
                    .setInterpolator(DecelerateInterpolator(1.2f))
                    .start()
            }
        }
    }
}

private fun applySettingsScrollHints(view: View, fadeLength: Int) {
    if (view is ScrollView || view is AbsListView) {
        // The platform also uses a ScrollView for dialog actions; keep those clear.
        if (view.findViewById<View>(android.R.id.button1) != null ||
            view.findViewById<View>(android.R.id.button2) != null ||
            view.findViewById<View>(android.R.id.button3) != null
        ) return
        view.isVerticalFadingEdgeEnabled = true
        view.setFadingEdgeLength(fadeLength)
        if (view is AbsListView) view.cacheColorHint = Color.TRANSPARENT
    }
    if (view is ViewGroup) {
        for (index in 0 until view.childCount) {
            applySettingsScrollHints(view.getChildAt(index), fadeLength)
        }
    }
}

private fun applyUnifiedDialogCardStyle(window: Window, density: Float) {
    val tokens = UiStyle.tokens(window.context)
    window.decorView.elevation = 0f
    window.decorView.translationZ = 0f
    refreshSettingsDialogTitle(window, tokens, density)
    tintSettingsDialogActionButtons(window, tokens.accent)
    val cornerRadiusPx = UiStyle.dialogCornerRadius(tokens, density)
    val cardBackground = GradientDrawable().apply {
        setColor(tokens.surface)
        cornerRadius = cornerRadiusPx
    }
    val finalBackground = createAccountIdWatermarkedBackground(
        context = window.context,
        sourceBackground = cardBackground,
        density = density,
        cornerRadiusPx = cornerRadiusPx,
    )
    window.setBackgroundDrawable(NoIntrinsicInsetDrawable(finalBackground, tokens.dialogInsetPx))
}

private fun refreshSettingsDialogTitle(
    window: Window,
    tokens: UiStyle.Tokens,
    density: Float,
) {
    (window.decorView.findViewById<View>(android.R.id.title) as? TextView)
        ?.applySettingsDialogTitleStyle(tokens, density)
    findTaggedTextView(window.decorView, SETTINGS_BRAND_TAG_VIEW_TAG)
        ?.applySettingsBrandTagStyle(tokens, density)
}

private fun findTaggedTextView(view: View, tag: String): TextView? {
    if (view is TextView && view.tag == tag) return view
    val group = view as? ViewGroup ?: return null
    for (index in 0 until group.childCount) {
        findTaggedTextView(group.getChildAt(index), tag)?.let { return it }
    }
    return null
}

private fun clearSystemDialogCustomPanelPadding(window: Window) {
    val customPanel = window.decorView.findViewById<View>(android.R.id.custom) ?: return
    if (
        customPanel.paddingLeft != 0 ||
        customPanel.paddingTop != 0 ||
        customPanel.paddingRight != 0 ||
        customPanel.paddingBottom != 0
    ) {
        customPanel.setPadding(0, 0, 0, 0)
    }
}

private fun applyStableDialogWindowLayout(window: Window, density: Float) {
    val screenWidth = window.context.resources.displayMetrics.widthPixels
    val horizontalMargin = (12f * density).toInt().coerceAtLeast(1)
    val availableWidth = screenWidth - horizontalMargin * 2
    if (availableWidth <= 0) return

    val maxWidth = (560f * density).toInt().coerceAtLeast(1)
    val minWidth = (280f * density).toInt().coerceAtMost(availableWidth)
    val targetWidth = availableWidth
        .coerceAtMost(maxWidth)
        .coerceAtLeast(minWidth)

    val attrs = window.attributes
    attrs.gravity = Gravity.CENTER
    attrs.x = 0
    attrs.y = 0
    attrs.width = targetWidth
    attrs.height = ViewGroup.LayoutParams.WRAP_CONTENT
    window.attributes = attrs
}

private class NoIntrinsicInsetDrawable(
    contentDrawable: Drawable,
    inset: Int,
) : InsetDrawable(contentDrawable, inset) {
    override fun getIntrinsicWidth(): Int = -1

    override fun getIntrinsicHeight(): Int = -1
}

internal class MaxHeightScrollView(
    context: Context,
    private val maxHeightPx: Int,
) : ScrollView(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val parentMode = MeasureSpec.getMode(heightMeasureSpec)
        val parentSize = MeasureSpec.getSize(heightMeasureSpec)
        val cappedHeight = if (parentMode == MeasureSpec.UNSPECIFIED) {
            maxHeightPx
        } else {
            maxHeightPx.coerceAtMost(parentSize)
        }.coerceAtLeast(1)
        val cappedHeightSpec = MeasureSpec.makeMeasureSpec(cappedHeight, MeasureSpec.AT_MOST)
        super.onMeasure(widthMeasureSpec, cappedHeightSpec)
    }
}

private fun tintSettingsDialogActionButtons(window: Window, color: Int) {
    val decor = window.decorView
    intArrayOf(android.R.id.button1, android.R.id.button2, android.R.id.button3).forEach { id ->
        (decor.findViewById(id) as? Button)?.setTextColor(color)
    }
}

internal fun dialogThemeFor(context: Context): Int {
    return if (UiStyle.tokens(context).night) {
        android.R.style.Theme_DeviceDefault_Dialog_Alert
    } else {
        android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
    }
}

private fun createAccountIdWatermarkedBackground(
    context: Context,
    sourceBackground: Drawable,
    density: Float,
    cornerRadiusPx: Float,
): Drawable {
    val accountId = TiebaAccountIdentity.currentAccountId(context) ?: return sourceBackground
    if (
        sourceBackground is SettingsAccountIdWatermarkDrawable &&
        sourceBackground.watermarkText == accountId
    ) {
        return sourceBackground
    }
    val baseBackground = (sourceBackground as? SettingsAccountIdWatermarkDrawable)?.baseDrawable
        ?: sourceBackground
    return SettingsAccountIdWatermarkDrawable(
        baseDrawable = baseBackground,
        watermarkText = accountId,
        density = density,
        cornerRadiusPx = cornerRadiusPx,
    )
}

private class SettingsAccountIdWatermarkDrawable(
    val baseDrawable: Drawable?,
    val watermarkText: String,
    density: Float,
    private val cornerRadiusPx: Float,
) : Drawable() {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        textAlign = Paint.Align.CENTER
        textSize = 9f * density
        typeface = Typeface.MONOSPACE
    }
    private val fillFontMetrics = fillPaint.fontMetrics
    private val textCenterOffsetY = (fillFontMetrics.ascent + fillFontMetrics.descent) * 0.5f
    private val textHeightPx = (fillFontMetrics.descent - fillFontMetrics.ascent).coerceAtLeast(1f)
    private val horizontalGapPx = 64f * density
    private val minHorizontalStepPx = 126f * density
    private val verticalStepPx = 80f * density
    private val clipPath = Path()
    private val rectF = RectF()
    private var drawableAlpha = 255
    private var drawableColorFilter: ColorFilter? = null

    override fun draw(canvas: Canvas) {
        val rect = bounds
        if (rect.width() <= 0 || rect.height() <= 0) return

        baseDrawable?.let { base ->
            base.setBounds(rect)
            base.alpha = drawableAlpha
            base.colorFilter = drawableColorFilter
            base.draw(canvas)
        }

        val text = watermarkText.takeIf { it.isNotBlank() } ?: return
        val textWidth = fillPaint.measureText(text).coerceAtLeast(1f)
        val horizontalStep = max(textWidth + horizontalGapPx, minHorizontalStepPx)
        val diagonalSpan = rect.width() + rect.height().toFloat()
        val leftLimit = rect.left - diagonalSpan
        val rightLimit = rect.right + diagonalSpan
        val topLimit = rect.top - diagonalSpan
        val bottomLimit = rect.bottom + diagonalSpan

        fillPaint.color = Color.argb(scaleAlpha(108), 210, 210, 210)

        val save = canvas.save()
        rectF.set(rect)
        clipPath.reset()
        clipPath.addRoundRect(rectF, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW)
        canvas.clipPath(clipPath)
        canvas.rotate(-26f, rect.exactCenterX(), rect.exactCenterY())
        var rowIndex = 0
        var y = topLimit
        while (y <= bottomLimit) {
            var columnIndex = 0
            var x = leftLimit + if (rowIndex % 2 == 0) 0f else horizontalStep * 0.5f
            while (x <= rightLimit) {
                fillPaint.shader = watermarkTextGradient(
                    x = x,
                    baselineY = y,
                    textWidth = textWidth,
                    rowIndex = rowIndex,
                    columnIndex = columnIndex,
                )
                canvas.drawText(text, x, y, fillPaint)
                columnIndex += 1
                x += horizontalStep
            }
            rowIndex += 1
            y += verticalStepPx
        }
        fillPaint.shader = null
        canvas.restoreToCount(save)
    }

    override fun setAlpha(alpha: Int) {
        drawableAlpha = alpha.coerceIn(0, 255)
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        drawableColorFilter = colorFilter
        invalidateSelf()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getIntrinsicWidth(): Int = -1

    override fun getIntrinsicHeight(): Int = -1

    private fun scaleAlpha(alpha: Int): Int {
        return (alpha * drawableAlpha / 255f).toInt().coerceIn(0, 255)
    }

    private fun watermarkTextGradient(
        x: Float,
        baselineY: Float,
        textWidth: Float,
        rowIndex: Int,
        columnIndex: Int,
    ): LinearGradient {
        val variant = watermarkVariant(rowIndex, columnIndex)
        val alpha = scaleAlpha(96 + variant % 32)
        val darkGray = 42 + (variant ushr 5) % 58
        val lightGray = 188 + (variant ushr 11) % 56
        val startColor = Color.argb(alpha, darkGray, darkGray, darkGray)
        val endColor = Color.argb(alpha, lightGray, lightGray, lightGray)
        val halfWidth = textWidth * 0.5f
        val halfHeight = textHeightPx * 0.5f
        val centerY = baselineY + textCenterOffsetY
        val direction = variant % 6
        val startX: Float
        val startY: Float
        val endX: Float
        val endY: Float
        when (direction) {
            0 -> {
                startX = x - halfWidth
                startY = centerY
                endX = x + halfWidth
                endY = centerY
            }
            1 -> {
                startX = x + halfWidth
                startY = centerY
                endX = x - halfWidth
                endY = centerY
            }
            2 -> {
                startX = x - halfWidth
                startY = centerY - halfHeight
                endX = x + halfWidth
                endY = centerY + halfHeight
            }
            3 -> {
                startX = x + halfWidth
                startY = centerY - halfHeight
                endX = x - halfWidth
                endY = centerY + halfHeight
            }
            4 -> {
                startX = x
                startY = centerY - halfHeight
                endX = x
                endY = centerY + halfHeight
            }
            else -> {
                startX = x - halfWidth
                startY = centerY + halfHeight
                endX = x + halfWidth
                endY = centerY - halfHeight
            }
        }
        return LinearGradient(startX, startY, endX, endY, startColor, endColor, Shader.TileMode.CLAMP)
    }

    private fun watermarkVariant(rowIndex: Int, columnIndex: Int): Int {
        var value = watermarkText.hashCode()
        value = value * 31 + rowIndex * 73856093
        value = value * 31 + columnIndex * 19349663
        return value and Int.MAX_VALUE
    }
}

internal fun createDialogScrollContainer(context: Context, content: View): ScrollView {
    return ScrollView(context).apply {
        isFillViewport = false
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        clipToPadding = false
        addView(
            content,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        )
    }
}

internal fun Button.updateButtonEnabledState(enabled: Boolean) {
    UiStyle.setButtonEnabledState(this, enabled)
}

internal fun findSwitchView(root: View): Switch? {
    if (root is Switch) return root
    if (root !is ViewGroup) return null
    for (index in 0 until root.childCount) {
        val found = findSwitchView(root.getChildAt(index))
        if (found != null) return found
    }
    return null
}

internal fun createSwitchRow(
    context: Context,
    prefs: SharedPreferences,
    label: String,
    description: String?,
    prefKey: String?,
    padding: Int,
    enabled: Boolean = true,
    defaultValue: Boolean = false,
    actionIcon: String? = null,
    actionContentDescription: String? = null,
    actionEnabled: Boolean = enabled,
    onActionClick: (() -> Unit)? = null,
    statusWarning: String? = null,
): View {
    val tokens = UiStyle.tokens(context)
    val density = context.resources.displayMetrics.density
    val row = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = (UiStyle.MIN_TOUCH_TARGET_DP * density).toInt()
        setPadding(
            0,
            (padding * SETTINGS_ROW_VERTICAL_PADDING_RATIO).toInt(),
            0,
            (padding * SETTINGS_ROW_VERTICAL_PADDING_RATIO).toInt(),
        )
    }

    val textContainer = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
    }

    val tvLabel = TextView(context).apply {
        text = label
        applySettingsRowTitleStyle(tokens, density, enabled = enabled)
    }
    textContainer.addView(tvLabel)

    if (description != null) {
        val tvDesc = TextView(context).apply {
            text = description
            applySettingsRowDescriptionStyle(tokens, density, enabled = enabled)
        }
        textContainer.addView(tvDesc)
    }

    if (!statusWarning.isNullOrBlank()) {
        val tvWarning = TextView(context).apply {
            text = statusWarning
            textSize = SETTINGS_ROW_DESC_SP
            setTextColor(tokens.warning)
            setPadding(
                0,
                (SETTINGS_DESC_TOP_PADDING_DP * density).toInt(),
                (SETTINGS_DESC_RIGHT_PADDING_DP * density).toInt(),
                0,
            )
            includeFontPadding = false
            setLineSpacing(1f * density, 1f)
        }
        textContainer.addView(tvWarning)
    }

    row.addView(textContainer, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f))

    if (actionIcon != null && onActionClick != null) {
        val actionWidthPx = (36 * density).toInt()
        val actionHeightPx = (40 * density).toInt()
        val actionBtn = TextView(context).apply {
            text = actionIcon
            textSize = 17f
            setTextColor(if (actionEnabled) tokens.accent else tokens.textMuted)
            gravity = Gravity.CENTER
            contentDescription = actionContentDescription
            isEnabled = actionEnabled
            isClickable = actionEnabled
            isFocusable = actionEnabled
            minWidth = actionWidthPx
            minHeight = actionHeightPx
            minimumWidth = actionWidthPx
            minimumHeight = actionHeightPx
            layoutParams = LinearLayout.LayoutParams(actionWidthPx, actionHeightPx).apply {
                marginEnd = (6 * density).toInt()
            }
            if (actionEnabled) {
                UiStyle.applyBorderlessRipple(this)
            }
            setOnClickListener {
                if (actionEnabled) {
                    UiStyle.animateActionPress(this)
                    onActionClick()
                }
            }
        }
        row.addView(actionBtn)
        if (actionEnabled) {
            UiStyle.expandTouchTarget(actionBtn)
        }
    }

    @Suppress("DEPRECATION")
    val sw = Switch(context).apply {
        isChecked = if (enabled && prefKey != null) {
            resolveSwitchChecked(prefs, prefKey, defaultValue)
        } else {
            defaultValue
        }
        isEnabled = enabled

        val states = arrayOf(
            intArrayOf(android.R.attr.state_checked),
            intArrayOf(-android.R.attr.state_checked)
        )
        thumbTintList = ColorStateList(
            states,
            intArrayOf(
                tokens.accent,
                tokens.accentThumbOff,
            )
        )
        trackTintList = ColorStateList(
            states,
            intArrayOf(
                tokens.accentTrackOn,
                tokens.accentTrackOff,
            )
        )

        setOnCheckedChangeListener { _, isChecked ->
            if (enabled) {
                if (prefKey != null) {
                    val editor = prefs.edit().putBoolean(prefKey, isChecked)
                    editor.apply()
                }
            }
        }
    }
    row.addView(sw)

    return row
}

private fun resolveSwitchChecked(
    prefs: SharedPreferences,
    prefKey: String,
    defaultValue: Boolean,
): Boolean {
    if (!prefs.contains(prefKey)) {
        return defaultValue
    }
    return prefs.getBoolean(prefKey, false)
}

internal fun createAboutItem(
    context: Context,
    density: Float,
    padding: Int,
    title: String,
    content: String,
    url: String? = null,
    onClick: (() -> Unit)? = null,
): View {
    val tokens = UiStyle.tokens(context)
    return LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        if (onClick != null || url != null) {
            minimumHeight = (UiStyle.MIN_TOUCH_TARGET_DP * density).toInt()
        }
        setPadding(0, (padding * 0.4f).toInt(), 0, (padding * 0.4f).toInt())
        if (onClick != null) {
            isClickable = true
            UiStyle.applyBorderlessRipple(this)
            setOnClickListener { onClick() }
        }

        addView(TextView(context).apply {
            text = title
            applySettingsRowTitleStyle(tokens, density)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
        })

        addView(TextView(context).apply {
            text = content
            textSize = 13f
            setTextColor(if (url != null) tokens.accent else tokens.textSecondary)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            includeFontPadding = false
            setPadding(0, (3 * density).toInt(), 0, 0)

            if (url != null) {
                setOnClickListener {
                    try {
                        val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                    } catch (t: Throwable) {
                        XposedCompat.logW("[SettingsMenuHook] open about link failed: url=$url, msg=${t.message}")
                    }
                }
            }
        })
    }
}

internal fun createDivider(context: Context, padding: Int): View {
    val tokens = UiStyle.tokens(context)
    val density = context.resources.displayMetrics.density
    val divider = View(context)
    divider.setBackgroundColor(tokens.divider)
    val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (0.8f * density).toInt().coerceAtLeast(1))
    lp.setMargins(
        0,
        (padding * SETTINGS_DIVIDER_VERTICAL_MARGIN_RATIO).toInt(),
        0,
        (padding * SETTINGS_DIVIDER_VERTICAL_MARGIN_RATIO).toInt(),
    )
    divider.layoutParams = lp
    return divider
}
