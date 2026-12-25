// Copyright 2026, compose-miuix-ui contributors
// SPDX-License-Identifier: Apache-2.0
// Native View adapter for the reference shaders; see app/src/main/assets/open-source-licenses.txt.
package com.forbidad4tieba.hook.feature.ui.liquidglass

import androidx.annotation.RequiresApi
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import com.forbidad4tieba.hook.core.XposedCompat
import kotlin.math.min

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class LiquidGlassRenderer(
    liquidEffects: Boolean = true,
    selectionLens: Boolean = false,
    drawHighlight: Boolean = true,
) {
    private val surfacePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    // The reference brush dithers translucent shader output; omitting it washes out the depth lens.
    private val lightPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val glowDodgePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        .apply { blendMode = BlendMode.COLOR_DODGE }
    private val glowScreenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        .apply { blendMode = BlendMode.SCREEN }
    private val clip = LiquidGlassClip()
    private val passes = arrayOfNulls<Pass>(2)
    private val blendedBackdrop = RenderNode("LiquidGlassBlendedBackdrop")
    private val bloomNode = RenderNode("LiquidGlassBloom")
    private var bloomWidth = -1
    private var bloomHeight = -1
    private var bloomInputWidth = -1
    private var bloomActionsLeft = -1
    private var bloomDensity = Float.NaN
    private var bloomAlpha = Float.NaN
    private var bloomRim: LiquidGlassStyle.Rim? = null
    private var dropletLighting: DropletLighting? = null
    private var bloomOutset = -1
    private var blendX = Float.NaN
    private var blendY = Float.NaN
    private var lensKey: LensKey? = null
    private var lensSource: RenderNode? = null
    private var lensFilter: RenderEffect? = null
    private var lens: RuntimeShader? = null
    private var dispersionLens: RuntimeShader? = null
    private var bloom: Bloom? = null
    private var glow: RuntimeShader? = null
    private var blurRadius = Float.NaN
    private var blurLevels = LiquidGlassBlur.Levels(0, 0, 0f)
    var standardColor = true
    var isAvailable = true
        private set

    init {
        try {
            if (liquidEffects) {
                if (selectionLens) {
                    dispersionLens = RuntimeShader(LiquidGlassShaders.DISPERSION_LENS)
                    if (drawHighlight) dropletLighting = DropletLighting()
                } else {
                    lens = RuntimeShader(LiquidGlassShaders.LENS)
                    glow = RuntimeShader(LiquidGlassShaders.GLOW)
                    if (drawHighlight) {
                        bloom = Bloom()
                        // The bar rim is independent of page pixels. Cache its raster across scroll frames.
                        bloomNode.setUseCompositingLayer(true, null)
                    }
                }
            }
        } catch (failure: RuntimeException) {
            disable(failure)
        }
    }

    fun draw(
        canvas: Canvas,
        width: Int,
        height: Int,
        material: LiquidGlassStyle.Material,
        sourceRevision: Long,
        record: (Canvas, Float, Int, FloatArray) -> Unit,
    ): Boolean {
        if (!isAvailable || !canvas.isHardwareAccelerated || width <= 0 || height <= 0) return false
        try {
            if (blurRadius != material.blurRadius) {
                blurRadius = material.blurRadius
                blurLevels = LiquidGlassBlur.levels(blurRadius)
            }
            val levels = blurLevels
            val basePass = passes[0] ?: Pass().also { passes[0] = it }
            basePass.prepare(width, height, levels.low, material, sourceRevision, record)
            val backdrop = if (levels.low != levels.high) {
                val highPass = passes[1] ?: Pass().also { passes[1] = it }
                highPass.prepare(width, height, levels.high, material, sourceRevision, record)
                basePass.source.setRenderEffect(basePass.filter)
                highPass.source.setRenderEffect(highPass.filter)
                val dx = (highPass.originX - basePass.originX) / basePass.scale
                val dy = (highPass.originY - basePass.originY) / basePass.scale
                highPass.source.alpha = levels.mix
                val resized = blendedBackdrop.setPosition(0, 0, basePass.width, basePass.height)
                if (resized || dx != blendX || dy != blendY || !blendedBackdrop.hasDisplayList()) {
                    val relScale = highPass.scale.toFloat() / basePass.scale.toFloat()
                    val blendCanvas = blendedBackdrop.beginRecording(basePass.width, basePass.height)
                    try {
                        blendCanvas.drawRenderNode(basePass.source)
                        blendCanvas.translate(dx, dy)
                        blendCanvas.scale(relScale, relScale)
                        blendCanvas.drawRenderNode(highPass.source)
                    } finally {
                        blendedBackdrop.endRecording()
                    }
                    blendX = dx
                    blendY = dy
                }
                blendedBackdrop
            } else {
                basePass.source
            }
            prepareLens(backdrop, basePass, width, height, material)
            if (material.droplet) backdrop.alpha = material.backdropAlpha
            val save = canvas.save()
            canvas.clipPath(clip.forSize(width, height, material.inputWidth, material.actionsLeft))
            val layer = canvas.save()
            canvas.translate(basePass.originX, basePass.originY)
            canvas.scale(basePass.scale.toFloat(), basePass.scale.toFloat())
            canvas.drawRenderNode(backdrop)
            canvas.restoreToCount(layer)
            if (material.tint ushr 24 != 0) {
                surfacePaint.color = material.tint
                canvas.drawPaint(surfacePaint)
            }
            if (material.pressedTint ushr 24 != 0) {
                surfacePaint.color = material.pressedTint
                canvas.drawPaint(surfacePaint)
            }
            if (material.glowProgress > 0f) drawGlow(canvas, width, height, material)
            if (material.droplet && material.highlightAlpha > 0f) {
                dropletLighting?.draw(canvas, width, height, material)
            }
            canvas.restoreToCount(save)
            // Draw the translucent rim after restoring the clip so its one-pixel
            // shoulder extends past the antialiased edge without a dark outline.
            if (!material.droplet && material.highlightAlpha > 0f) drawBloom(canvas, width, height, material)
            return true
        } catch (failure: RuntimeException) {
            disable(failure)
            return false
        }
    }

    private fun prepareLens(
        backdropNode: RenderNode,
        basePass: Pass,
        w: Int,
        h: Int,
        p: LiquidGlassStyle.Material,
    ) {
        val filter = if (backdropNode === basePass.source) basePass.filter else null
        val scale = basePass.scale
        val offsetX = basePass.originX / scale
        val offsetY = basePass.originY / scale
        if (lensSource !== backdropNode || lensFilter !== filter || lensKey?.matches(w, h, offsetX, offsetY, scale, p) != true) {
            if (p.edgeWidth <= 0f || p.refractionAmount <= 0f) {
                backdropNode.setRenderEffect(filter)
            } else {
                val useDispersion = p.dispersion > 0f
                val shader = (if (useDispersion) dispersionLens else lens) ?: return
                shader.setFloatUniform("size", w.toFloat() / scale, h.toFloat() / scale)
                shader.setFloatUniform("offset", offsetX, offsetY)
                shader.setFloatUniform("edgeWidth", p.edgeWidth / scale)
                if (useDispersion) {
                    shader.setFloatUniform("refractionAmount", -p.refractionAmount / scale)
                    shader.setFloatUniform("chromaticAberration", p.dispersion)
                } else {
                    shader.setFloatUniform("edgeShading", p.edgeShading)
                    shader.setFloatUniform("isNight", if (p.night) 1f else 0f)
                    shader.setFloatUniform("splitRange", p.inputWidth.toFloat() / scale, p.actionsLeft.toFloat() / scale)
                    shader.setFloatUniform("refractionAmount", -p.refractionAmount / scale, -p.actionsRefractionAmount / scale)
                }
                val lensEffect = RenderEffect.createRuntimeShaderEffect(shader, "content")
                backdropNode.setRenderEffect(if (filter == null) lensEffect else RenderEffect.createChainEffect(lensEffect, filter))
            }
            lensSource = backdropNode
            lensFilter = filter
            lensKey = LensKey(
                w, h, offsetX, offsetY, scale, p.inputWidth, p.actionsLeft,
                p.edgeWidth, p.refractionAmount, p.actionsRefractionAmount,
                p.dispersion, p.edgeShading, p.night,
            )
        }
    }

    private fun drawGlow(canvas: Canvas, width: Int, height: Int, p: LiquidGlassStyle.Material) {
        val g = p.glowProgress.coerceIn(0f, 1.2f)
        glowScreenPaint.color = Color.WHITE
        glowScreenPaint.alpha = (255f * 0.035f * g).toInt().coerceIn(0, 255)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), glowScreenPaint)
        val shader = glow ?: return
        shader.setFloatUniform("strength", (0.28f * g).coerceIn(0f, 0.35f))
        shader.setFloatUniform("radius", min(width, height) * 1.35f)
        shader.setFloatUniform("position", p.touchX.coerceIn(0f, width.toFloat()), height / 2f)
        glowDodgePaint.shader = shader
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), glowDodgePaint)
        glowDodgePaint.shader = null
    }

    /** KernelSU draws a downward-offset cutout under the two additive rim lights. */
    private class DropletLighting {
        private val shadow = RenderNode("DropletInnerShadow").apply { setUseCompositingLayer(true, null) }
        private val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x26000000 }
        private val cutout = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.CLEAR }
        private val edge = RuntimeShader(LiquidGlassShaders.DROPLET_EDGE)
        private val light = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply { blendMode = BlendMode.PLUS }
        private var blur = Float.NaN
        private var density = Float.NaN

        /** The caller already clipped the surface. Only the shadow mask needs an offscreen blur. */
        fun draw(canvas: Canvas, w: Int, h: Int, p: LiquidGlassStyle.Material) {
            val radius = LiquidGlassStyle.DROPLET_SHADOW_RADIUS_DP * p.density * p.highlightAlpha
            val width = w.toFloat()
            val height = h.toFloat()
            val resized = shadow.setPosition(0, 0, w, h)
            if (resized || radius != blur || density != p.rimDensity || !shadow.hasDisplayList()) {
                val corner = min(width, height) * 0.5f
                val mask = shadow.beginRecording(w, h)
                try {
                    mask.drawRoundRect(0f, 0f, width, height, corner, corner, shade)
                    mask.drawRoundRect(0f, radius, width, height + radius, corner, corner, cutout)
                } finally {
                    shadow.endRecording()
                }
                if (radius != blur) {
                    shadow.setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.DECAL))
                    blur = radius
                }
                edge.setFloatUniform("halfView", width * 0.5f, height * 0.5f)
                density = p.rimDensity
                edge.setFloatUniform("density", density)
                edge.setFloatUniform("rimIntensity", p.rim.intensity)
                edge.setFloatUniform("specularIntensity", p.rim.specular)
                edge.setFloatUniform("highlightAlpha", p.highlightAlpha)
            }
            shadow.alpha = p.highlightAlpha
            canvas.drawRenderNode(shadow)
            light.shader = edge
            canvas.drawRect(0f, 0f, width, height, light)
            light.shader = null
        }

        fun release() = shadow.discardDisplayList()
    }

    private fun drawBloom(canvas: Canvas, width: Int, height: Int, p: LiquidGlassStyle.Material) {
        val current = bloom ?: return
        val outset = kotlin.math.ceil(0.5f * p.rimDensity + 1f).toInt().coerceAtLeast(1)
        val changed = width != bloomWidth || height != bloomHeight ||
            p.inputWidth != bloomInputWidth || p.actionsLeft != bloomActionsLeft ||
            p.rimDensity != bloomDensity || p.highlightAlpha != bloomAlpha || p.rim != bloomRim ||
            outset != bloomOutset ||
            !bloomNode.hasDisplayList()
        if (changed) {
            current.prepare(width, height, p, outset)
            bloomWidth = width
            bloomHeight = height
            bloomInputWidth = p.inputWidth
            bloomActionsLeft = p.actionsLeft
            bloomDensity = p.rimDensity
            bloomAlpha = p.highlightAlpha
            bloomRim = p.rim
            bloomOutset = outset
            bloomNode.setPosition(-outset, -outset, width + outset, height + outset)
            val bloomCanvas = bloomNode.beginRecording(width + 2 * outset, height + 2 * outset)
            try {
                lightPaint.color = Color.WHITE
                lightPaint.alpha = 255
                lightPaint.shader = current.shader
                bloomCanvas.drawRect(0f, 0f, (width + 2 * outset).toFloat(), (height + 2 * outset).toFloat(), lightPaint)
            } finally {
                lightPaint.shader = null
                bloomNode.endRecording()
            }
        }
        canvas.drawRenderNode(bloomNode)
    }

    private class Bloom {
        val shader = RuntimeShader(LiquidGlassShaders.BLOOM)
        private var width = 0
        private var height = 0
        private var inputWidth = -1
        private var actionsLeft = -1
        private var density = Float.NaN
        private var alpha = Float.NaN
        private var rim: LiquidGlassStyle.Rim? = null

        fun prepare(w: Int, h: Int, p: LiquidGlassStyle.Material, outset: Int) {
            if (width != w || height != h || density != p.rimDensity) {
                val halfW = w / 2f
                val halfH = h / 2f
                shader.setFloatUniform("halfView", halfW, halfH)
                shader.setFloatUniform("density", p.rimDensity)
                width = w
                height = h
                density = p.rimDensity
            }
            shader.setFloatUniform("origin", outset.toFloat(), outset.toFloat())
            if (inputWidth != p.inputWidth || actionsLeft != p.actionsLeft) {
                val split = p.inputWidth > 0 && p.actionsLeft < w
                shader.setFloatUniform(
                    "splitRange",
                    if (split) p.inputWidth.toFloat() else 0f,
                    if (split) p.actionsLeft.toFloat() else 0f,
                )
                inputWidth = p.inputWidth
                actionsLeft = p.actionsLeft
            }
            if (alpha != p.highlightAlpha) {
                shader.setFloatUniform("highlightAlpha", p.highlightAlpha)
                alpha = p.highlightAlpha
            }
            if (rim != p.rim) {
                shader.setFloatUniform("dark", if (p.night) 1f else 0f)
                shader.setFloatUniform("lightTipAlpha", if (p.night) 0f else 0.44313726f)
                rim = p.rim
            }
        }
    }

    private inner class Pass {
        val source = RenderNode("LiquidGlassFilteredBackdrop")
        var filter: RenderEffect? = null
            private set
        private val residual = FloatArray(2)
        val originX: Float get() = -padding - residual[0]
        val originY: Float get() = -padding - residual[1]
        private var fullResolution: RenderNode? = null
        private val cascade = arrayOfNulls<RenderNode>(2)
        private val downsample = arrayOfNulls<RuntimeShader>(2)
        private val downsampleKeys = arrayOfNulls<Triple<Int, Int, Int>>(2)
        var width = 0
            private set
        var height = 0
            private set
        private var revision = -1L
        private var filterRadius = Float.NaN
        private var filterSaturation = Float.NaN
        private var filterColorScale = Float.NaN
        private var filterColorBias = Float.NaN
        private var filterW = 0
        private var filterH = 0
        private var filterLevel = -1
        private var kernel = LiquidGlassBlur.Kernel(FloatArray(0), FloatArray(0))
        private var colorShader: RuntimeShader? = null
        private var horizontal: RuntimeShader? = null
        private var vertical: RuntimeShader? = null
        private var taps = -1
        private var combinedColor = false
        private var padding = 0f
        var scale = 1
            private set

        fun prepare(w: Int, h: Int, level: Int, p: LiquidGlassStyle.Material,
            frame: Long, record: (Canvas, Float, Int, FloatArray) -> Unit) {
            val nextScale = 1 shl level
            val combineColor = standardColor && p.refractionAmount > 0f && p.blurRadius > 0f
            val bilinearHalf = nextScale == 2 && combineColor
            val modeChanged = combinedColor != combineColor
            val kernelChanged = filterRadius != p.blurRadius || filterLevel != level || modeChanged
            if (kernelChanged) {
                kernel = LiquidGlassBlur.kernel(p.blurRadius, level, bilinearHalf)
            }
            val nextPadding = if (combineColor && !kernelChanged) padding.toInt()
                else LiquidGlassStyle.filterPadding(p, nextScale, if (combineColor) kernel else null)
            val fullW = w + 2 * nextPadding
            val fullH = h + 2 * nextPadding
            val texW = (fullW / nextScale).coerceAtLeast(1)
            val texH = (fullH / nextScale).coerceAtLeast(1)
            if (kernelChanged || filterSaturation != p.saturation || filterColorScale != p.colorScale ||
                filterColorBias != p.colorBias || filterW != texW || filterH != texH) {
                configureFilter(p, texW, texH, LiquidGlassBlur.MAX_PADDING - nextPadding / nextScale, combineColor)
                combinedColor = combineColor
                filterRadius = p.blurRadius
                filterSaturation = p.saturation
                filterColorScale = p.colorScale
                filterColorBias = p.colorBias
                filterW = texW
                filterH = texH
                filterLevel = level
            }
            val bandResized = nextScale > 1 &&
                (fullResolution?.width != fullW || fullResolution?.height != fullH)
            val resized = modeChanged || width != texW || height != texH || scale != nextScale ||
                padding != nextPadding.toFloat() || bandResized
            if (resized || revision != frame || !source.hasDisplayList()) {
                padding = nextPadding.toFloat()
                recordSource(fullW, fullH, nextScale, bilinearHalf, resized, record)
                width = texW
                height = texH
                scale = nextScale
                revision = frame
            }
        }

        private fun recordSource(
            fullW: Int, fullH: Int, factor: Int, bilinearHalf: Boolean, resized: Boolean,
            record: (Canvas, Float, Int, FloatArray) -> Unit,
        ) {
            residual.fill(0f)
            if (factor == 1) {
                recordNode(source, fullW, fullH) { canvas ->
                    record(canvas, padding, factor, residual)
                }
                return
            }
            // Rasterize the padded strip before scaling it. Replaying the page display list
            // at 0.5x snaps fine strokes to alternate rows on one-pixel scrolls.
            val full = fullResolution ?: RenderNode("LiquidGlassFullBand").also { fullResolution = it }
            if (resized) {
                val radius = LiquidGlassBlur.PREFILTER_RADIUS
                full.setUseCompositingLayer(bilinearHalf, null)
                full.setRenderEffect(if (bilinearHalf) null else RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP))
            }
            recordNode(full, fullW, fullH) { record(it, padding, 2, residual) }
            if (!resized && source.hasDisplayList()) return
            val half = if (factor == 2) source else {
                cascade[0] ?: RenderNode("LiquidGlassHalfBackdrop").also { cascade[0] = it }
            }
            recordNode(half, fullW / 2, fullH / 2) { canvas ->
                canvas.scale(0.5f, 0.5f)
                canvas.drawRenderNode(full)
            }
            if (factor == 2) return
            if (factor == 16) {
                val eighth = cascade[1] ?: RenderNode("LiquidGlassEighthBackdrop").also { cascade[1] = it }
                downsampleStep(0, half, eighth, 4)
                downsampleStep(1, eighth, source, 2)
            } else downsampleStep(0, half, source, factor / 2)
        }

        private fun downsampleStep(slot: Int, input: RenderNode, output: RenderNode, factor: Int) {
            val previous = downsampleKeys[slot]
            if (previous == null || previous.first != input.width || previous.second != input.height || previous.third != factor) {
                val shader = if (previous?.third != factor) {
                    RuntimeShader(if (factor == 2) LiquidGlassShaders.DOWNSAMPLE_2X else LiquidGlassShaders.DOWNSAMPLE_4X)
                        .also { downsample[slot] = it }
                } else requireNotNull(downsample[slot])
                shader.setFloatUniform("maxCoord", input.width - 0.5f, input.height - 0.5f)
                input.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "child"))
                downsampleKeys[slot] = Triple(input.width, input.height, factor)
            }
            recordNode(output, input.width / factor, input.height / factor) { canvas ->
                canvas.scale(1f / factor, 1f / factor)
                canvas.drawRenderNode(input)
            }
        }

        private inline fun recordNode(node: RenderNode, w: Int, h: Int, draw: (Canvas) -> Unit) {
            node.setPosition(0, 0, w.coerceAtLeast(1), h.coerceAtLeast(1))
            val canvas = node.beginRecording(node.width, node.height)
            try { draw(canvas) } finally { node.endRecording() }
        }

        private fun configureFilter(p: LiquidGlassStyle.Material, w: Int, h: Int, ditherOffset: Int, combineColor: Boolean) {
            var effect: RenderEffect? = null
            val count = kernel.weights.size
            fun grade(shader: RuntimeShader) {
                shader.setFloatUniform("in_colorScale", p.colorScale)
                shader.setFloatUniform("in_colorBias", p.colorBias)
                shader.setFloatUniform("in_saturation", p.saturation)
                shader.setFloatUniform("in_ditherOffset", ditherOffset.toFloat())
            }
            if (count > 0) {
                if (taps != count || combinedColor != combineColor) {
                    horizontal = RuntimeShader(LiquidGlassShaders.blur(count))
                    vertical = RuntimeShader(LiquidGlassShaders.blur(count, grade = combineColor))
                    taps = count
                }
                for (axis in 0..1) {
                    val shader = (if (axis == 0) horizontal else vertical) ?: continue
                    val offsets = FloatArray(count * 2)
                    for (i in 0 until count) offsets[i * 2 + axis] = kernel.offsets[i]
                    shader.setFloatUniform("in_blurOffset", offsets)
                    shader.setFloatUniform("in_blurWeight", kernel.weights)
                    shader.setFloatUniform("in_maxCoord", w - 0.5f, h - 0.5f)
                    if (axis == 1 && combineColor) grade(shader)
                    val next = RenderEffect.createRuntimeShaderEffect(shader, "child")
                    effect = if (effect == null) next else RenderEffect.createChainEffect(next, effect)
                }
            } else {
                taps = 0
            }
            if ((count == 0 || !combineColor) &&
                (p.saturation != 1f || p.colorScale != 1f || p.colorBias != 0f)) {
                val shader = colorShader ?: RuntimeShader(LiquidGlassShaders.COLOR_CONTROLS).also { colorShader = it }
                grade(shader)
                val color = RenderEffect.createRuntimeShaderEffect(shader, "child")
                effect = if (effect == null) color else RenderEffect.createChainEffect(color, effect)
            }
            filter = effect
        }

        fun release() {
            source.discardDisplayList()
            fullResolution?.discardDisplayList()
            cascade.forEach { it?.discardDisplayList() }
            revision = -1L
        }
    }

    private data class LensKey(
        val width: Int,
        val height: Int,
        val offsetX: Float,
        val offsetY: Float,
        val scale: Int,
        val inputWidth: Int,
        val actionsLeft: Int,
        val edgeWidth: Float,
        val amount: Float,
        val actionsAmount: Float,
        val dispersion: Float,
        val edgeShading: Float,
        val night: Boolean,
    ) {
        fun matches(w: Int, h: Int, ox: Float, oy: Float, factor: Int, p: LiquidGlassStyle.Material): Boolean =
            width == w && height == h && offsetX == ox && offsetY == oy && scale == factor &&
                inputWidth == p.inputWidth && actionsLeft == p.actionsLeft &&
                edgeWidth == p.edgeWidth && amount == p.refractionAmount && actionsAmount == p.actionsRefractionAmount &&
                dispersion == p.dispersion &&
                edgeShading == p.edgeShading && night == p.night
    }

    private fun disable(failure: RuntimeException) {
        isAvailable = false
        release()
        XposedCompat.log("[LiquidGlass] GPU renderer unavailable: ${failure.message}")
        XposedCompat.log(failure)
    }

    fun release() {
        passes.forEach { it?.release() }
        blendedBackdrop.discardDisplayList()
        bloomNode.discardDisplayList()
        bloomWidth = -1
        bloomHeight = -1
        dropletLighting?.release()
        bloomOutset = -1
        lensKey = null
        lensSource = null
        lensFilter = null
    }
}
