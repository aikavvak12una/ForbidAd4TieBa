package com.forbidad4tieba.hook.ui

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.MotionEvent
import android.view.TouchDelegate
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.Button
import android.widget.TextView
import java.util.WeakHashMap

/**
 * Central style entry for settings UI colors, dialog backgrounds, progress bars, and lightweight
 * animations.
 *
 * These helpers run on UI event paths such as dialog display, clicks, and scan completion. Tokens are
 * recalculated from the current [Configuration] so theme changes across activities do not leave stale
 * state behind.
 */
internal object UiStyle {
    private const val CARD_CORNER_DP = 28f
    private const val CARD_INSET_DP = 14f
    internal const val MIN_TOUCH_TARGET_DP = 48f

    private val compositeTouchDelegates = WeakHashMap<ViewGroup, CompositeTouchDelegate>()

    internal class Tokens(
        val dialogInsetPx: Int,
        val cardCornerPx: Float,
        val night: Boolean,
        val surface: Int,
        val surfaceAlt: Int,
        val surfaceRaised: Int,
        val textPrimary: Int,
        val textSecondary: Int,
        val textMuted: Int,
        val divider: Int,
        val accent: Int,
        val accentSoft: Int,
        val accentTrackOn: Int,
        val accentTrackOff: Int,
        val accentThumbOff: Int,
        val danger: Int,
        val warning: Int,
        val success: Int,
        val inputFill: Int,
        val inputStroke: Int,
        val metricBgActive: Int,
        val metricBgIdle: Int,
        val metricStrokeActive: Int,
        val metricStrokeIdle: Int,
        val progressTrack: Int,
        val chartBg: Int,
        val chartAxis: Int,
        val chartGrid: Int,
        val chartBar: Int,
        val chartBarHighlight: Int,
    )

    internal fun tokens(context: Context): Tokens {
        val density = context.resources.displayMetrics.density
        return if (isNight(context)) darkTokens(density) else lightTokens(density)
    }

    private fun isNight(context: Context): Boolean {
        val mode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return mode == Configuration.UI_MODE_NIGHT_YES
    }

    private fun lightTokens(density: Float): Tokens = Tokens(
        dialogInsetPx = (CARD_INSET_DP * density).toInt(),
        cardCornerPx = CARD_CORNER_DP * density,
        night = false,
        surface = 0xFFFFFFFF.toInt(),
        surfaceAlt = 0xFFF4F6FA.toInt(),
        surfaceRaised = 0xFFFAFBFD.toInt(),
        textPrimary = 0xFF14171C.toInt(),
        textSecondary = 0xB3161A22.toInt(),
        textMuted = 0x73161A22,
        divider = 0x14000000,
        accent = 0xFF4C87F7.toInt(),
        accentSoft = 0xFFEAF2FF.toInt(),
        accentTrackOn = 0x704C87F7,
        accentTrackOff = 0x33000000,
        accentThumbOff = 0xFFFAFAFA.toInt(),
        danger = 0xFFD53F43.toInt(),
        warning = 0xFFE08A3C.toInt(),
        success = 0xFF2E9E6B.toInt(),
        inputFill = 0xFFF7F9FC.toInt(),
        inputStroke = 0x334C87F7,
        metricBgActive = 0xFFEAF2FF.toInt(),
        metricBgIdle = 0xFFF5F7FB.toInt(),
        metricStrokeActive = 0x664C87F7,
        metricStrokeIdle = 0x244C87F7,
        progressTrack = 0x18000000,
        chartBg = 0xFFF7F9FC.toInt(),
        chartAxis = 0xFFDCE3EC.toInt(),
        chartGrid = 0xFFE8EDF4.toInt(),
        chartBar = 0x554C87F7,
        chartBarHighlight = 0xCC4C87F7.toInt(),
    )

    private fun darkTokens(density: Float): Tokens = Tokens(
        dialogInsetPx = (CARD_INSET_DP * density).toInt(),
        cardCornerPx = CARD_CORNER_DP * density,
        night = true,
        surface = 0xFF17181B.toInt(),
        surfaceAlt = 0xFF1D1F23.toInt(),
        surfaceRaised = 0xFF22252A.toInt(),
        textPrimary = 0xFFECEDF0.toInt(),
        textSecondary = 0xB8ECEDF0.toInt(),
        textMuted = 0x80ECEDF0.toInt(),
        divider = 0x1FFFFFFF,
        accent = 0xFF7FB0FF.toInt(),
        accentSoft = 0x332D5BB3,
        accentTrackOn = 0x807FB0FF.toInt(),
        accentTrackOff = 0x55FFFFFF,
        accentThumbOff = 0xFFD8DBE1.toInt(),
        danger = 0xFFFF6B6F.toInt(),
        warning = 0xFFF2B06B.toInt(),
        success = 0xFF4FC38B.toInt(),
        inputFill = 0xFF1D1F23.toInt(),
        inputStroke = 0x557FB0FF,
        metricBgActive = 0x332D5BB3,
        metricBgIdle = 0xFF1D1F23.toInt(),
        metricStrokeActive = 0x887FB0FF.toInt(),
        metricStrokeIdle = 0x447FB0FF,
        progressTrack = 0x22FFFFFF,
        chartBg = 0xFF1D1F23.toInt(),
        chartAxis = 0x44FFFFFF,
        chartGrid = 0x22FFFFFF,
        chartBar = 0x557FB0FF,
        chartBarHighlight = 0xCC7FB0FF.toInt(),
    )

    internal fun paintScanActionButton(button: Button, density: Float, textColor: Int) {
        button.textSize = 13.5f
        button.setAllCaps(false)
        button.setTextColor(textColor)
        val hPadding = (8 * density).toInt()
        val vPadding = (4 * density).toInt()
        button.setPadding(hPadding, vPadding, hPadding, vPadding)
        button.minWidth = 0
        button.minHeight = 0
        button.minimumWidth = 0
        button.minimumHeight = 0
        applyBorderlessRipple(button)
    }

    internal fun applyBorderlessRipple(view: View) {
        val outValue = TypedValue()
        val resolved = view.context.theme.resolveAttribute(
            android.R.attr.selectableItemBackgroundBorderless,
            outValue,
            true,
        )
        if (resolved && outValue.resourceId != 0) {
            view.setBackgroundResource(outValue.resourceId)
        } else {
            view.setBackgroundColor(0x00000000)
        }
    }

    internal fun TextView.applyTabularNumerals() {
        fontFeatureSettings = "tnum"
    }

    internal fun Paint.applyTabularNumerals() {
        fontFeatureSettings = "tnum"
    }

    internal fun expandTouchTarget(target: View, minTargetDp: Float = MIN_TOUCH_TARGET_DP) {
        val parent = target.parent as? ViewGroup ?: run {
            target.post {
                val attachedParent = target.parent as? ViewGroup ?: return@post
                registerExpandedTouchTarget(attachedParent, target, minTargetDp)
            }
            return
        }
        registerExpandedTouchTarget(parent, target, minTargetDp)
    }

    private fun registerExpandedTouchTarget(
        parent: ViewGroup,
        target: View,
        minTargetDp: Float,
    ) {
        val delegate = compositeTouchDelegates.getOrPut(parent) {
            CompositeTouchDelegate(parent).also { parent.touchDelegate = it }
        }
        val minTargetPx = (minTargetDp * target.resources.displayMetrics.density).toInt().coerceAtLeast(1)
        val updateBounds = Runnable { delegate.updateTarget(target, minTargetPx) }
        target.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            updateBounds.run()
        }
        parent.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            updateBounds.run()
        }
        target.post(updateBounds)
    }

    internal fun setButtonEnabledState(button: Button, enabled: Boolean) {
        button.isEnabled = enabled
        button.alpha = if (enabled) 1f else 0.4f
    }

    internal fun animateResultReveal(view: View) {
        view.alpha = 0f
        view.scaleX = 0.94f
        view.scaleY = 0.94f
        view.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(260)
            .setInterpolator(OvershootInterpolator(1.4f))
            .start()
    }

    internal fun animateIconTap(view: View) {
        view.animate()
            .rotationBy(360f)
            .setDuration(520)
            .setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f))
            .start()
    }

    /**
     * Pop-in animation when a button becomes enabled.
     */
    internal fun animateButtonEnable(button: View) {
        button.scaleX = 0.88f
        button.scaleY = 0.88f
        button.alpha = 0f
        button.animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(300)
            .setInterpolator(OvershootInterpolator(2.0f))
            .start()
    }

    /**
     * Brightness pulse when a progress bar completes.
     */
    internal fun animateProgressComplete(progressView: View) {
        progressView.animate()
            .alpha(0.5f)
            .setDuration(150)
            .withEndAction {
                progressView.animate()
                    .alpha(1f)
                    .setDuration(150)
                    .withEndAction {
                        progressView.animate()
                            .alpha(0.7f)
                            .setDuration(120)
                            .withEndAction {
                                progressView.animate()
                                    .alpha(1f)
                                    .setDuration(120)
                                    .start()
                            }
                            .start()
                    }
                    .start()
            }
            .start()
    }

    internal fun animateProgressRunningPulse(progressView: View) {
        progressView.animate()
            .alpha(0.78f)
            .setDuration(280)
            .withEndAction {
                progressView.animate()
                    .alpha(1f)
                    .setDuration(420)
                    .start()
            }
            .start()
    }

    /**
     * One-shot fade-in for the title brand tag.
     */
    internal fun animateBrandTagShimmer(view: View) {
        view.alpha = 0f
        view.animate()
            .alpha(1f)
            .setStartDelay(300)
            .setDuration(400)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    /**
     * Press feedback for small action icons.
     */
    internal fun animateActionPress(view: View) {
        view.animate().cancel()
        view.scaleX = 0.82f
        view.scaleY = 0.82f
        view.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(180)
            .setInterpolator(OvershootInterpolator(3.0f))
            .start()
    }

    /**
     * Rotation animation for expand/collapse arrows.
     */
    internal fun animateExpandArrow(view: View, expanding: Boolean) {
        val target = if (expanding) 180f else 0f
        view.animate()
            .rotation(target)
            .setDuration(200)
            .setInterpolator(DecelerateInterpolator(1.5f))
            .start()
    }

    /**
     * Expands a card from a compressed transparent state.
     */
    internal fun animateCardExpand(view: View) {
        view.visibility = View.VISIBLE
        view.alpha = 0f
        view.scaleY = 0.92f
        view.pivotY = 0f
        view.animate()
            .alpha(1f)
            .scaleY(1f)
            .setDuration(220)
            .setInterpolator(DecelerateInterpolator(1.4f))
            .start()
    }

    /**
     * Collapses a card and hides it after the fade-out.
     */
    internal fun animateCardCollapse(view: View) {
        view.pivotY = 0f
        view.animate()
            .alpha(0f)
            .scaleY(0.92f)
            .setDuration(160)
            .setInterpolator(DecelerateInterpolator(1.4f))
            .withEndAction {
                view.visibility = View.GONE
                view.scaleY = 1f
                view.alpha = 1f
            }
            .start()
    }

    internal fun createModelScoreInputBackground(tokens: Tokens, density: Float): Drawable {
        return UnderlineDrawable(density, tokens.accent)
    }

    internal fun createPlainInputUnderlineBackground(tokens: Tokens, density: Float): Drawable {
        return UnderlineDrawable(density, tokens.inputStroke)
    }

    internal fun dialogCornerRadius(tokens: Tokens, density: Float): Float {
        return maxOf(tokens.cardCornerPx, CARD_CORNER_DP * density)
    }

    internal fun createMetricCellBackground(
        tokens: Tokens,
        density: Float,
        active: Boolean,
    ): Drawable {
        return GradientDrawable().apply {
            setColor(if (active) tokens.metricBgActive else tokens.metricBgIdle)
            cornerRadius = 9f * density
            setStroke(
                (1 * density).toInt().coerceAtLeast(1),
                if (active) tokens.metricStrokeActive else tokens.metricStrokeIdle,
            )
        }
    }

    internal fun createStatsCardBackground(tokens: Tokens, density: Float): Drawable {
        return GradientDrawable().apply {
            setColor(tokens.surfaceAlt)
            cornerRadius = 10f * density
            setStroke((1 * density).toInt().coerceAtLeast(1), tokens.divider)
        }
    }

    internal fun createResultCardBackground(tokens: Tokens, density: Float): Drawable {
        return GradientDrawable().apply {
            setColor(tokens.surfaceAlt)
            cornerRadius = 12f * density
            setStroke((1 * density).toInt().coerceAtLeast(1), tokens.divider)
        }
    }

    internal fun dp(context: Context, value: Float): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            context.resources.displayMetrics,
        ).toInt()
    }

    internal class ThinProgressBar(
        context: Context,
        private val tokens: Tokens,
    ) : View(context) {
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tokens.progressTrack
            style = Paint.Style.FILL
        }
        private val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tokens.accent
            style = Paint.Style.FILL
        }
        private val rect = RectF()
        private var ratio = 0f
        private var animator: ValueAnimator? = null

        fun setProgress(target: Float, animated: Boolean = true) {
            val clamped = target.coerceIn(0f, 1f)
            if (clamped <= ratio + 0.0005f) {
                if (clamped > ratio) {
                    ratio = clamped
                    invalidate()
                }
                return
            }
            animator?.cancel()
            if (!animated) {
                ratio = clamped
                invalidate()
                return
            }
            animator = ValueAnimator.ofFloat(ratio, clamped).apply {
                duration = 220
                interpolator = DecelerateInterpolator()
                addUpdateListener { v ->
                    ratio = v.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val r = h / 2f
            rect.set(0f, 0f, w, h)
            canvas.drawRoundRect(rect, r, r, bgPaint)
            val fgRight = w * ratio
            if (fgRight > 0f) {
                rect.set(0f, 0f, fgRight, h)
                canvas.drawRoundRect(rect, r, r, fgPaint)
            }
        }
    }

    private class UnderlineDrawable(
        private val density: Float,
        private val color: Int,
    ) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = this@UnderlineDrawable.color
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.SQUARE
        }

        override fun draw(canvas: Canvas) {
            val stroke = (1.5f * density).coerceAtLeast(1f)
            paint.strokeWidth = stroke
            val y = bounds.bottom - stroke / 2f
            canvas.drawLine(bounds.left.toFloat(), y, bounds.right.toFloat(), y, paint)
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
            invalidateSelf()
        }

        @Suppress("DEPRECATION")
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
            paint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
    }

    private class CompositeTouchDelegate(
        private val parent: ViewGroup,
    ) : TouchDelegate(Rect(), parent) {
        private class Entry(
            val target: View,
            val expandedBounds: Rect,
            val delegate: TouchDelegate,
        )

        private val entries = LinkedHashMap<View, Entry>()
        private val scratchRect = Rect()
        private var activeEntry: Entry? = null

        fun updateTarget(target: View, minTargetPx: Int) {
            if (target.width <= 0 || target.height <= 0 || parent.width <= 0 || parent.height <= 0) {
                return
            }
            val bounds = Rect(0, 0, target.width, target.height)
            try {
                parent.offsetDescendantRectToMyCoords(target, bounds)
            } catch (_: IllegalArgumentException) {
                entries.remove(target)
                return
            }
            val extraWidth = (minTargetPx - bounds.width()).coerceAtLeast(0)
            val extraHeight = (minTargetPx - bounds.height()).coerceAtLeast(0)
            bounds.inset(-(extraWidth + 1) / 2, -(extraHeight + 1) / 2)
            bounds.left = bounds.left.coerceAtLeast(0)
            bounds.top = bounds.top.coerceAtLeast(0)
            bounds.right = bounds.right.coerceAtMost(parent.width)
            bounds.bottom = bounds.bottom.coerceAtMost(parent.height)
            entries[target] = Entry(target, bounds, TouchDelegate(bounds, target))
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            val touchX = event.x.toInt()
            val touchY = event.y.toInt()
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    activeEntry = null
                    if (hitsClickableSiblingDirectly(touchX, touchY)) {
                        return false
                    }
                    val winner = selectNearestEntry(touchX, touchY) ?: return false
                    activeEntry = winner
                    return winner.delegate.onTouchEvent(event)
                }
                MotionEvent.ACTION_MOVE -> {
                    return activeEntry?.delegate?.onTouchEvent(event) ?: false
                }
                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> {
                    val current = activeEntry
                    activeEntry = null
                    return current?.delegate?.onTouchEvent(event) ?: false
                }
                else -> return false
            }
        }

        private fun hitsClickableSiblingDirectly(touchX: Int, touchY: Int): Boolean {
            for (childIndex in 0 until parent.childCount) {
                val child = parent.getChildAt(childIndex)
                if (!child.isShown || !child.isEnabled) continue
                if (!child.isClickable && !child.isLongClickable && !child.isFocusable) continue
                child.getHitRect(scratchRect)
                if (scratchRect.contains(touchX, touchY)) {
                    return true
                }
            }
            return false
        }

        private fun selectNearestEntry(touchX: Int, touchY: Int): Entry? {
            var bestEntry: Entry? = null
            var bestDistanceSq = Long.MAX_VALUE
            for (entry in entries.values) {
                val target = entry.target
                if (!target.isShown || !target.isEnabled) continue
                if (!entry.expandedBounds.contains(touchX, touchY)) continue
                val deltaX = (touchX - entry.expandedBounds.centerX()).toLong()
                val deltaY = (touchY - entry.expandedBounds.centerY()).toLong()
                val distanceSq = deltaX * deltaX + deltaY * deltaY
                if (distanceSq < bestDistanceSq) {
                    bestDistanceSq = distanceSq
                    bestEntry = entry
                }
            }
            return bestEntry
        }
    }
}
