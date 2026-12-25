// Copyright 2026, compose-miuix-ui contributors
// miuix/Kyant0 combined backdrop (Apache-2.0), adapted to native artwork and GPU layers.
// Source revisions, local changes and full notices: app/src/main/assets/open-source-licenses.txt.
package com.forbidad4tieba.hook.feature.ui.liquidglass

import androidx.annotation.RequiresApi
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.os.Build
import android.view.View
import android.view.ViewGroup
import com.forbidad4tieba.hook.config.BottomTabLiquidGlassConfig
import com.forbidad4tieba.hook.symbol.contract.BottomTabArtworkContract
import java.lang.ref.WeakReference
import kotlin.math.abs

/** A painted selection pill, or an independent lens over the page and inner tab backdrop. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class DropletPanel(
    context: Context,
    backdrop: LiquidGlassPanel,
    tabRow: ViewGroup,
    private var density: Float,
    private var night: Boolean,
    private val config: BottomTabLiquidGlassConfig = BottomTabLiquidGlassConfig.DEFAULT,
) : View(context) {
    private val panelRef = WeakReference(backdrop)
    private val rowRef = WeakReference(tabRow)
    private val renderer = if (config.liquidGlassEnabled) LiquidGlassRenderer(selectionLens = true) else null
    private val artworkPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val selectionClip = Path()
    private val screenToLens = Matrix()
    private val rowToScreen = Matrix()
    private var selectedTabIndex = -1
    private var artwork: List<BottomTabArtworkContract.Artwork> = emptyList()
    private var pressProgress = 0f
    private var zoom: List<ArtworkZoom> = emptyList()
    private var coveredContent: View? = null
    private var rowCenter = Float.NaN
    private var shown = false
    private var frame = 0L

    val isSupported: Boolean get() = renderer?.isAvailable != false
    val isLensActive: Boolean get() = config.liquidGlassEnabled && pressProgress > 0f

    init {
        setWillNotDraw(false)
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        updateSelectionTint()
        if (config.liquidGlassEnabled) backdrop.setDependent(this)
    }

    fun setTheme(value: Boolean) {
        if (night == value) return
        night = value
        updateSelectionTint()
        invalidate()
    }

    fun setSelectedTabIndex(index: Int) {
        if (selectedTabIndex == index) return
        selectedTabIndex = index
        if (index < 0) resetArtwork()
        updateCoveredContent()
        invalidate()
    }

    fun refresh() { invalidate() }

    fun updateDensity(value: Float) {
        if (density == value) return
        density = value
        invalidate()
    }

    fun setArtwork(value: List<BottomTabArtworkContract.Artwork>) {
        if (value.size == artwork.size && value.indices.all {
                value[it].content === artwork[it].content && value[it].label === artwork[it].label
            }) return
        resetArtwork()
        artwork = value
        zoom = if (renderer != null) value.map { ArtworkZoom(it.content) } else emptyList()
        updateCoveredContent()
        invalidate()
    }

    // The pill draws the selected content itself. Leaving the native copy underneath
    // blends its black/white anti-aliased edges into the blue a second time. Only mask
    // the centred artwork, never the hit target or badge siblings. View.draw(canvas)
    // still supplies its original coverage and the host retains its own alpha.
    private fun updateCoveredContent() {
        val tab = if (shown && selectedTabIndex >= 0) rowRef.get()?.getChildAt(selectedTabIndex) else null
        val content = artwork.getOrNull(selectedTabIndex)?.content
        val next = if (tab != null && tab.width > 0 && content?.parent === tab &&
            abs(rowCenter - tab.left - tab.translationX - tab.width / 2f) <= tab.width / 8f
        ) content else null
        if (next === coveredContent) return
        coveredContent?.let { if (it.transitionAlpha == 0f) it.transitionAlpha = 1f }
        coveredContent = next?.takeIf { it.transitionAlpha == 1f }
        coveredContent?.transitionAlpha = 0f
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        shown = isVisible
        updateCoveredContent()
    }

    // Both the native row and the lens draw the same transformed icon/label view. The tab
    // itself retains its hit box, and badges in sibling views keep their scale and colour.
    private class ArtworkZoom(val view: View) {
        private var originalX = 1f
        private var originalY = 1f
        private var applied = 1f

        fun applyScale(scale: Float) {
            if (applied == scale) return
            if (applied == 1f) {
                originalX = view.scaleX
                originalY = view.scaleY
            }
            view.scaleX = originalX * scale
            view.scaleY = originalY * scale
            applied = scale
        }
    }

    private fun resetArtwork() {
        for (item in zoom) item.applyScale(1f)
    }

    fun setInteraction(progress: Float, barScale: Float, rowX: Float) {
        rowCenter = rowX
        updateCoveredContent()
        if (progress > 0f) {
            val row = rowRef.get() ?: return
            for (index in zoom.indices) {
                val tab = row.getChildAt(index) ?: continue
                if (tab.width <= 0 || zoom[index].view.parent !== tab) continue
                val distance = (rowX - tab.left - tab.translationX) / tab.width - 0.5f
                zoom[index].applyScale(LiquidGlassStyle.artworkScale(distance, progress, barScale))
            }
        } else if (pressProgress > 0f) resetArtwork()
        if (pressProgress == progress) return
        pressProgress = progress
        invalidate()
    }

    override fun onDetachedFromWindow() {
        shown = false
        updateCoveredContent()
        resetArtwork()
        renderer?.release()
        super.onDetachedFromWindow()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) invalidate()
    }

    private val record: (Canvas, Float, Int, FloatArray) -> Unit = { canvas, padding, _, _ ->
        drawTabs(canvas, padding, withBackdrop = true)
    }

    private fun drawTabs(canvas: Canvas, padding: Float, withBackdrop: Boolean) {
        val panel = panelRef.get()
        val row = rowRef.get()
        if (panel != null && row != null) {
            val save = canvas.save()
            canvas.translate(padding, padding)
            // Undo the lens's visual expansion when sampling screen pixels. Scaling the entire
            // backdrop with the lens magnifies the host artwork and hides the clear outer edge.
            canvas.concat(screenToLens)
            if (withBackdrop) {
                panel.drawPageForDroplet(canvas)
                panel.drawTabBackdrop(canvas)
                panel.clipTabBackdrop(canvas)
            }
            rowToScreen.reset()
            row.transformMatrixToGlobal(rowToScreen)
            canvas.concat(rowToScreen)
            canvas.translate(-row.scrollX.toFloat(), -row.scrollY.toFloat())
            panel.capture {
                for (index in 0 until row.childCount) {
                    if (!withBackdrop && !isLensActive && renderer != null && index != selectedTabIndex) continue
                    val tab = row.getChildAt(index)
                    if (tab.visibility != VISIBLE || tab.width <= 0 || tab.height <= 0) continue
                    val content = artwork.getOrNull(index)?.content ?: continue
                    val child = if (tab.alpha < 1f && content !== tab) {
                        canvas.saveLayerAlpha(
                            tab.left - 2f, tab.top - 2f,
                            tab.left + tab.width + 2f, tab.top + tab.height + 2f,
                            (tab.alpha * 255f).toInt().coerceIn(0, 255),
                        )
                    } else canvas.save()
                    canvas.translate(tab.left.toFloat(), tab.top.toFloat())
                    canvas.concat(tab.matrix)
                    if (!canvas.quickReject(-4f, -4f, tab.width + 4f, tab.height + 4f)) {
                        if (content === tab) {
                            drawArtwork(canvas, tab, tinted = true)
                        } else if (tab is ViewGroup && content.parent === tab) {
                            if (tab.clipToPadding) canvas.clipRect(tab.paddingLeft, tab.paddingTop,
                                tab.width - tab.paddingRight, tab.height - tab.paddingBottom)
                            canvas.translate(-tab.scrollX.toFloat(), -tab.scrollY.toFloat())
                            // The reference colors its icon/text content. Host unread badges are
                            // separate siblings and must not enter that monochrome layer.
                            for (i in 0 until tab.childCount) {
                                val item = tab.getChildAt(i)
                                if (item.visibility != VISIBLE || item.alpha <= 0f || item.width <= 0 || item.height <= 0) continue
                                val layer = canvas.save()
                                canvas.translate(item.left.toFloat(), item.top.toFloat())
                                canvas.concat(item.matrix)
                                if (!canvas.quickReject(-2f, -2f, item.width + 2f, item.height + 2f) &&
                                    (!tab.clipChildren || canvas.clipRect(0, 0, item.width, item.height))
                                ) {
                                    drawArtwork(canvas, item, tinted = item === content)
                                }
                                canvas.restoreToCount(layer)
                            }
                        }
                    }
                    canvas.restoreToCount(child)
                }
            }
            canvas.restoreToCount(save)
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (width <= 0 || height <= 0 || selectedTabIndex < 0) return
        val glass = renderer
        screenToLens.reset()
        transformMatrixToGlobal(screenToLens)
        if (!screenToLens.invert(screenToLens)) return
        if (glass == null || !isLensActive) {
            drawSelection(canvas, drawTint = true)
            return
        }
        if (!canvas.isHardwareAccelerated) return
        val params = LiquidGlassStyle.params(width, height, density, night, config, droplet = true,
            press = pressProgress)
        // Keep the same accent under the partially transparent lens throughout the handoff.
        if (params.backdropAlpha < 1f) drawSelection(canvas, drawTint = false)
        // Translation changes which icon pixels enter the lens. Only this small composite is
        // rerecorded; a stationary page is not captured again during selection updates.
        glass.draw(canvas, width, height, params, ++frame, record)
    }

    private fun drawSelection(canvas: Canvas, drawTint: Boolean) {
        val radius = minOf(width, height) / 2f
        selectionClip.reset()
        selectionClip.addRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, Path.Direction.CW)
        val save = canvas.save()
        canvas.clipPath(selectionClip)
        if (drawTint) canvas.drawPaint(selectionPaint)
        drawTabs(canvas, 0f, withBackdrop = false)
        canvas.restoreToCount(save)
    }

    private fun updateSelectionTint() {
        // Keep the dark icon and label fills solid blue while preserving edge coverage.
        val color = LiquidGlassStyle.SELECTED_TAB_COLOR
        val coverage = if (night) 1f / 0.8f else 1f
        artworkPaint.colorFilter = ColorMatrixColorFilter(floatArrayOf(
            0f, 0f, 0f, 0f, Color.red(color).toFloat(),
            0f, 0f, 0f, 0f, Color.green(color).toFloat(),
            0f, 0f, 0f, 0f, Color.blue(color).toFloat(),
            0f, 0f, 0f, coverage, 0f,
        ))
        selectionPaint.color = if (renderer != null) LiquidGlassStyle.selectionTint(night, 0f)
            else (color and 0xFFFFFF) or (38 shl 24)
    }

    private fun drawArtwork(canvas: Canvas, view: View, tinted: Boolean) {
        val w = view.width.toFloat()
        val h = view.height.toFloat()
        val layer = when {
            tinted -> {
                artworkPaint.alpha = (view.alpha * 255f).toInt().coerceIn(0, 255)
                canvas.saveLayer(-2f, -2f, w + 2f, h + 2f, artworkPaint)
            }
            view.alpha < 1f -> canvas.saveLayerAlpha(-2f, -2f, w + 2f, h + 2f, (view.alpha * 255f).toInt().coerceIn(0, 255))
            else -> canvas.save()
        }
        view.draw(canvas)
        canvas.restoreToCount(layer)
    }
}
