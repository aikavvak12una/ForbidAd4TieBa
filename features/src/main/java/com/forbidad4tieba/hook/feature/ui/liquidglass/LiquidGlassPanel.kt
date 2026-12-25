// Copyright 2026, compose-miuix-ui contributors
// miuix/Kyant0 layered backdrop (Apache-2.0), adapted to shared native page capture.
// Source revisions, local changes and full notices: app/src/main/assets/open-source-licenses.txt.
package com.forbidad4tieba.hook.feature.ui.liquidglass

import androidx.annotation.RequiresApi
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RenderNode
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import com.forbidad4tieba.hook.config.BottomTabLiquidGlassConfig
import com.forbidad4tieba.hook.core.XposedCompat
import java.lang.ref.WeakReference
import kotlin.math.min
import kotlin.math.roundToInt

/** One page capture feeds the outer bar and the independent, smaller tab backdrop inside its lens. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class LiquidGlassPanel(
    context: Context,
    backdrop: ViewGroup,
    private var density: Float,
    private var night: Boolean,
    private val config: BottomTabLiquidGlassConfig = BottomTabLiquidGlassConfig.DEFAULT,
) : View(context) {
    private val backdropRef = WeakReference(backdrop)
    private var dependent = WeakReference<DropletPanel>(null)
    private val renderer = LiquidGlassRenderer(config.liquidGlassEnabled)
    private var tabRenderer: LiquidGlassRenderer? = null
    private val source = RenderNode("LiquidGlassSharedPageBackdrop")
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val alphaPaint = Paint()
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPath = Path()
    private val shadowCasterPath = Path()
    private val actionsShadowPath = Path()
    private val actionsShadowCasterPath = Path()
    private var shadowMargin = computeShadowMargin(density)
    private var shadowDirty = true
    private var cachedOuterParams: LiquidGlassStyle.Material? = null
    private var cachedOuterMargin = 0
    private var cachedOuterW = -1
    private var cachedOuterH = -1
    private var cachedOuterDensity = Float.NaN
    private var cachedOuterNight = false
    private var cachedOuterInputW = -1
    private var cachedOuterActionsLeft = -1
    private var cachedOuterInteraction = Float.NaN
    private var cachedOuterInteractionX = Float.NaN
    private var cachedOuterGlow = Float.NaN
    private val pagePosition = IntArray(2)
    private val anchor = Matrix()
    private val screenToLocal = Matrix()
    private val point = FloatArray(2)
    private val samplingValues = FloatArray(9)
    private val previousSampling = FloatArray(9) { Float.NaN }
    private val tabClip = Path()
    private var requestedGeneration = 0L
    private var capturedGeneration = -1L
    private var captureGeometry = 0L
    private var materialRevision = 0L
    private var materialCaptureRevision = -1L
    private var tabRevision = 0L
    private var tabCaptureRevision = -1L
    private var tabOffsetX = Float.NaN
    private var tabInset = -1
    private var selectionHeight = 0
    private var selectionInset = 0
    private var captureX = 0
    private var captureY = 0
    private var captureWidth = 0
    private var captureHeight = 0
    private var captureMargin = 0
    private var inputWidth = 0
    private var actionsLeft = 0
    private var containerAlpha = 1f
    private var interaction = 0f
    private var interactionX = 0f
    private var glowProgress = 0f
    private var samplingX = 0f
    private var samplingY = 0f
    private var captureBroken = false
    private var ready = false

    val isSupported: Boolean get() = renderer.isAvailable && !captureBroken
    var isCapturing = false
        private set

    init {
        setWillNotDraw(false)
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        ready = true
    }

    fun setDependent(view: DropletPanel) { dependent = WeakReference(view) }

    fun setTabLensGeometry(height: Int, inset: Int) {
        if (selectionHeight == height && selectionInset == inset) return
        selectionHeight = height
        selectionInset = inset
        tabCaptureRevision = -1L
        invalidate()
    }

    fun updateDensity(value: Float) {
        if (density == value) return
        density = value
        shadowMargin = computeShadowMargin(value)
        shadowDirty = true
        source.discardDisplayList()
        capturedGeneration = -1L
        tabCaptureRevision = -1L
        materialCaptureRevision = -1L
        refreshBackdrop()
        invalidate()
    }

    fun onBackdropScroll() {
        if (!config.needsBackdrop) return
        // Keep dual-level blur continuous across scroll frames to avoid blur-radius popping.
        refreshBackdrop()
    }

    fun refreshBackdrop() {
        // Layout, scrolling and the pre-draw dirty check can all request the same next capture.
        if (!config.needsBackdrop || requestedGeneration != capturedGeneration) return
        requestedGeneration++
        invalidate()
        dependent.get()?.takeIf { it.isLensActive }?.invalidate()
    }

    fun setTheme(value: Boolean) {
        if (night == value) return
        night = value
        shadowDirty = true
        refreshBackdrop()
        invalidate()
    }

    fun setSeparatedSurfaces(leftWidth: Int, rightLeft: Int): Boolean {
        if (inputWidth == leftWidth && actionsLeft == rightLeft) return false
        require((leftWidth == 0 && rightLeft == 0) || (leftWidth > 0 && rightLeft > leftWidth))
        inputWidth = leftWidth
        actionsLeft = rightLeft
        shadowDirty = true
        invalidate()
        return true
    }

    fun setInteraction(progress: Float, centreX: Float, glow: Float = progress) {
        if (interaction == progress && interactionX == centreX && glowProgress == glow) return
        interaction = progress
        interactionX = centreX
        glowProgress = glow
        invalidate()
    }

    fun setContainerAlpha(value: Float): Boolean {
        val next = value.coerceIn(0f, 1f)
        if (containerAlpha == next) return false
        containerAlpha = next
        invalidate()
        return true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refreshBackdrop()
    }

    override fun onDetachedFromWindow() {
        source.discardDisplayList()
        shadowDirty = true
        renderer.release()
        tabRenderer?.release()
        capturedGeneration = -1L
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (ready && visibility == VISIBLE) refreshBackdrop()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) refreshBackdrop()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        shadowDirty = true
    }

    override fun onDraw(canvas: Canvas) {
        if (width <= 0 || height <= 0 || containerAlpha <= 0f || isCapturing) return
        val save = if (containerAlpha < 1f) {
            alphaPaint.alpha = (containerAlpha * 255f).roundToInt()
            canvas.saveLayer(-shadowMargin, -shadowMargin, width + shadowMargin, height + shadowMargin, alphaPaint)
        } else canvas.save()
        drawShadow(canvas)
        if (config.needsBackdrop) {
            val p = outerParameters()
            val margin = cachedOuterMargin
            if (canvas.isHardwareAccelerated && ensureBackdrop(margin) && updateSampling()) {
                renderer.standardColor = standardColorWindow()
                if (!renderer.draw(canvas, width, height, p, materialRevision, recordMaterial)) {
                    drawSurfaceTint(canvas)
                }
            } else drawSurfaceTint(canvas)
        } else drawSurfaceTint(canvas, outerParameters().tint)
        canvas.restoreToCount(save)
    }

    /** Caches shadow geometry and paint across scroll frames; Skia caches the blurred RRect mask. */
    private fun drawShadow(canvas: Canvas) {
        if (shadowDirty) {
            shadowDirty = false
            shadowPath.reset()
            shadowCasterPath.reset()
            actionsShadowPath.reset()
            actionsShadowCasterPath.reset()
            val glass = config.liquidGlassEnabled
            val split = inputWidth > 0 && actionsLeft < width
            val w = if (split) inputWidth.toFloat() else width.toFloat()
            val h = height.toFloat()
            val radius = min(w, h) / 2f
            shadowPath.addRoundRect(0f, 0f, w, h, radius, radius, Path.Direction.CW)
            val inset = if (glass) 4.5f * density else 1.5f
            if (w > inset * 2f && h > inset * 2f) {
                val casterRadius = (radius - inset).coerceAtLeast(0f)
                shadowCasterPath.addRoundRect(inset, inset, w - inset, h - inset, casterRadius, casterRadius, Path.Direction.CW)
            }
            if (split) {
                val rightW = (width - actionsLeft).toFloat()
                val rightRadius = min(rightW, h) / 2f
                actionsShadowPath.addRoundRect(actionsLeft.toFloat(), 0f, width.toFloat(), h,
                    rightRadius, rightRadius, Path.Direction.CW)
                if (rightW > inset * 2f && h > inset * 2f) {
                    val rightCasterRadius = (rightRadius - inset).coerceAtLeast(0f)
                    actionsShadowCasterPath.addRoundRect(
                        actionsLeft.toFloat() + inset, inset, width.toFloat() - inset, h - inset,
                        rightCasterRadius, rightCasterRadius, Path.Direction.CW,
                    )
                }
            }
            val radiusDp = if (glass) LiquidGlassStyle.GLASS_SHADOW_RADIUS_DP else LiquidGlassStyle.SHADOW_RADIUS_DP
            val offsetYDp = if (glass) LiquidGlassStyle.GLASS_SHADOW_OFFSET_Y_DP else LiquidGlassStyle.SHADOW_OFFSET_Y_DP
            val shadowColor = if (glass) {
                if (night) LiquidGlassStyle.DARK_GLASS_SHADOW_COLOR else LiquidGlassStyle.LIGHT_GLASS_SHADOW_COLOR
            } else {
                if (night) LiquidGlassStyle.DARK_SHADOW_COLOR else LiquidGlassStyle.LIGHT_SHADOW_COLOR
            }
            shadowPaint.setShadowLayer(
                radiusDp * density,
                0f,
                offsetYDp * density,
                shadowColor,
            )
        }
        val save = canvas.save()
        // Keep the translucent glass and the gap between reply capsules free of a solid underlay.
        // Inset the opaque shadow caster so HWUI AA mismatch on curved arcs cannot leak a 1px black fringe.
        canvas.clipOutPath(shadowPath)
        canvas.clipOutPath(actionsShadowPath)
        if (!shadowCasterPath.isEmpty) canvas.drawPath(shadowCasterPath, shadowPaint)
        if (!actionsShadowCasterPath.isEmpty) canvas.drawPath(actionsShadowCasterPath, shadowPaint)
        canvas.restoreToCount(save)
    }

    private fun computeShadowMargin(scale: Float): Float {
        val radiusDp = if (config.liquidGlassEnabled) LiquidGlassStyle.GLASS_SHADOW_RADIUS_DP else LiquidGlassStyle.SHADOW_RADIUS_DP
        val offsetYDp = if (config.liquidGlassEnabled) LiquidGlassStyle.GLASS_SHADOW_OFFSET_Y_DP else LiquidGlassStyle.SHADOW_OFFSET_Y_DP
        return (2 * radiusDp + offsetYDp) * scale
    }

    private fun outerParameters(): LiquidGlassStyle.Material {
        val cached = cachedOuterParams
        if (cached != null &&
            cachedOuterW == width &&
            cachedOuterH == height &&
            cachedOuterDensity == density &&
            cachedOuterNight == night &&
            cachedOuterInputW == inputWidth &&
            cachedOuterActionsLeft == actionsLeft &&
            cachedOuterInteraction == interaction &&
            cachedOuterInteractionX == interactionX &&
            cachedOuterGlow == glowProgress
        ) {
            return cached
        }
        val next = parameters(height)
        cachedOuterParams = next
        cachedOuterMargin = LiquidGlassStyle.margin(next)
        cachedOuterW = width
        cachedOuterH = height
        cachedOuterDensity = density
        cachedOuterNight = night
        cachedOuterInputW = inputWidth
        cachedOuterActionsLeft = actionsLeft
        cachedOuterInteraction = interaction
        cachedOuterInteractionX = interactionX
        cachedOuterGlow = glowProgress
        return next
    }

    private fun parameters(h: Int, hidden: Boolean = false) = LiquidGlassStyle.params(
        width, h, density, night, config, inputWidth, actionsLeft,
        press = interaction, touchX = interactionX, glow = glowProgress, drawHighlight = !hidden,
    )

    private fun standardColorWindow(): Boolean =
        (rootView.layoutParams as? WindowManager.LayoutParams)?.colorMode == ActivityInfo.COLOR_MODE_DEFAULT

    private val recordMaterial: (Canvas, Float, Int, FloatArray) -> Unit = { canvas, padding, factor, residual ->
        residual[0] = LiquidGlassGeom.samplingResidual(samplingX - pagePosition[0], factor)
        residual[1] = LiquidGlassGeom.samplingResidual(samplingY - pagePosition[1], factor)
        val save = canvas.save()
        canvas.translate(padding, padding)
        canvas.concat(screenToLocal)
        canvas.translate(residual[0], residual[1])
        canvas.translate((captureX - captureMargin).toFloat(), (captureY - captureMargin).toFloat())
        canvas.drawRenderNode(source)
        canvas.restoreToCount(save)
    }

    private fun updateSampling(): Boolean {
        screenToLocal.reset()
        transformMatrixToGlobal(screenToLocal)
        point[0] = 0f
        point[1] = 0f
        screenToLocal.mapPoints(point)
        samplingX = point[0]
        samplingY = point[1]
        if (!screenToLocal.invert(screenToLocal)) return false
        screenToLocal.getValues(samplingValues)
        if (materialCaptureRevision != captureGeometry || !samplingValues.contentEquals(previousSampling)) {
            samplingValues.copyInto(previousSampling)
            materialCaptureRevision = captureGeometry
            materialRevision++
        }
        return true
    }

    /** The capture is anchored to layout, so breathing/dragging samples this band without rereading the page. */
    private fun ensureBackdrop(margin: Int): Boolean {
        if (!isSupported || isCapturing) return false
        val page = backdropRef.get() ?: return false
        val owner = parent as? View ?: return false
        if (width <= 0 || height <= 0 || page.width <= 0 || page.height <= 0) return false
        anchor.reset()
        owner.transformMatrixToGlobal(anchor)
        anchor.preTranslate((left - owner.scrollX).toFloat(), top - owner.scrollY + translationY)
        point[0] = 0f
        point[1] = 0f
        anchor.mapPoints(point)
        val x = point[0].roundToInt()
        val y = point[1].roundToInt()
        val sameBounds = captureX == x && captureY == y && captureWidth == width && captureHeight == height && captureMargin == margin
        if (sameBounds && capturedGeneration == requestedGeneration && source.hasDisplayList()) return true
        val w = width + 2 * margin
        val h = height + 2 * margin
        try {
            source.setPosition(0, 0, w, h)
            val canvas = source.beginRecording(w, h)
            try {
                capture {
                    canvas.drawColor(if (night) 0xFF111111.toInt() else 0xFFF7F7F7.toInt())
                    val previousX = pagePosition[0]
                    val previousY = pagePosition[1]
                    page.getLocationOnScreen(pagePosition)
                    if (!sameBounds || pagePosition[0] != previousX || pagePosition[1] != previousY) captureGeometry++
                    canvas.translate((margin + pagePosition[0] - x - page.scrollX).toFloat(),
                        (margin + pagePosition[1] - y - page.scrollY).toFloat())
                    page.draw(canvas)
                }
            } finally { source.endRecording() }
        } catch (failure: Exception) {
            captureBroken = true
            source.discardDisplayList()
            XposedCompat.log("[LiquidGlass] page capture disabled: ${failure.message}")
            XposedCompat.log(failure)
            return false
        }
        capturedGeneration = requestedGeneration
        captureX = x
        captureY = y
        captureWidth = width
        captureHeight = height
        captureMargin = margin
        return true
    }

    private val recordTabMaterial: (Canvas, Float, Int, FloatArray) -> Unit = { canvas, padding, factor, residual ->
        residual[0] = LiquidGlassGeom.samplingResidual(captureX + tabOffsetX - pagePosition[0], factor)
        residual[1] = LiquidGlassGeom.samplingResidual((captureY + tabInset - pagePosition[1]).toFloat(), factor)
        val save = canvas.save()
        canvas.translate(padding - captureMargin - tabOffsetX, padding - captureMargin - tabInset)
        canvas.translate(residual[0], residual[1])
        canvas.drawRenderNode(source)
        canvas.restoreToCount(save)
    }

    /** Both page and inner material keep their window scale behind the expanding lens. */
    fun drawPageForDroplet(canvas: Canvas) {
        if (width <= 0 || height <= 0) return
        outerParameters()
        val margin = cachedOuterMargin
        canvas.drawColor(if (night) 0xFF111111.toInt() else 0xFFF7F7F7.toInt())
        if (!ensureBackdrop(margin)) return
        val raw = canvas.save()
        canvas.translate((captureX - captureMargin).toFloat(), (captureY - captureMargin).toFloat())
        canvas.drawRenderNode(source)
        canvas.restoreToCount(raw)
    }

    /** Cached inner-height material; press transforms never request another page capture. */
    fun drawTabBackdrop(canvas: Canvas) {
        if (width <= 0 || height <= 0 || !source.hasDisplayList()) return
        val inset = selectionInset
        val innerHeight = selectionHeight
        if (innerHeight <= 0) return
        val p = parameters(innerHeight, hidden = true)
        if (tabCaptureRevision != captureGeometry || tabOffsetX != translationX || tabInset != inset) {
            tabCaptureRevision = captureGeometry
            tabOffsetX = translationX
            tabInset = inset
            tabRevision++
        }
        val hiddenRenderer = tabRenderer ?: LiquidGlassRenderer(drawHighlight = false).also { tabRenderer = it }
        hiddenRenderer.standardColor = standardColorWindow()
        val hidden = canvas.save()
        canvas.translate(captureX + translationX, (captureY + inset).toFloat())
        hiddenRenderer.draw(canvas, width, innerHeight, p, tabRevision, recordTabMaterial)
        canvas.restoreToCount(hidden)
    }

    fun clipTabBackdrop(canvas: Canvas) {
        val inset = selectionInset
        val x = captureX + translationX
        val y = (captureY + inset).toFloat()
        val h = selectionHeight.toFloat()
        if (h <= 0f) return
        val radius = min(width.toFloat(), h) / 2f
        tabClip.reset()
        tabClip.addRoundRect(x, y, x + width, y + h, radius, radius, Path.Direction.CW)
        canvas.clipPath(tabClip)
    }

    /** Capture-induced host notifications cannot open another capture window. */
    fun capture(block: () -> Unit) {
        val previous = isCapturing
        isCapturing = true
        try { block() } finally { isCapturing = previous }
    }

    private fun drawSurfaceTint(canvas: Canvas, tint: Int = LiquidGlassStyle.surfaceTint(night, translucent = false)) {
        if (tint ushr 24 == 0) return
        paint.color = tint
        val split = inputWidth > 0 && actionsLeft < width
        val w = if (split) inputWidth.toFloat() else width.toFloat()
        val r = min(w, height.toFloat()) / 2f
        canvas.drawRoundRect(0f, 0f, w, height.toFloat(), r, r, paint)
        if (split) {
            val rr = min((width - actionsLeft).toFloat(), height.toFloat()) / 2f
            canvas.drawRoundRect(actionsLeft.toFloat(), 0f, width.toFloat(), height.toFloat(), rr, rr, paint)
        }
    }

}
