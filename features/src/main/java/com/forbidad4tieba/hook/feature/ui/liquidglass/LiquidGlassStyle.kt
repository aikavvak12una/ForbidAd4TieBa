// Copyright 2026, compose-miuix-ui contributors
// SPDX-License-Identifier: Apache-2.0
// KernelSU FloatingBottomBar material policy on the existing native View renderer.
// Source mapping and modification details: app/src/main/assets/open-source-licenses.txt.
package com.forbidad4tieba.hook.feature.ui.liquidglass

import com.forbidad4tieba.hook.config.BottomTabLiquidGlassConfig
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/** One material policy is consumed by both the Tab and split reply surfaces. */
internal object LiquidGlassStyle {
    const val PRESS_IN_MS = 180L
    const val PRESS_OUT_MS = 320L
    const val PRESS_SCALE = 0.95f
    const val ARTWORK_SCALE = 1.08f
    const val DROPLET_MAGNIFICATION = 0.12f

    // Floating-bar material only; these values do not configure custom page backgrounds.
    const val MAX_BLUR_RADIUS_DP = 12f
    const val CLEAR_HEIGHT_FRACTION = 0.35f
    private const val CLEAR_EDGE_WIDTH_DP = 28f
    private const val CLEAR_DISPLACEMENT_DP = 56f * 0.85f
    const val LIGHT_SURFACE_RGB = 0xFFFFFF
    const val DARK_SURFACE_RGB = 0x242424
    const val SHADOW_RADIUS_DP = 12f
    const val SHADOW_OFFSET_Y_DP = 0f
    const val LIGHT_SHADOW_COLOR = 0x14000000
    const val DARK_SHADOW_COLOR = 0x2E000000
    const val DROPLET_SHADOW_RADIUS_DP = 10f
    const val DROPLET_SHADOW_OFFSET_Y_DP = 3f
    const val LIGHT_DROPLET_SHADOW_ALPHA = 0x24
    const val DARK_DROPLET_SHADOW_ALPHA = 0x42

    enum class Rim(val intensity: Float, val shadowAlpha: Float, val specular: Float = 0f) {
        LIGHT_BAR(0.70f, 0.14f),
        DARK_BAR(0.25f, 0.20f),
        LIGHT_DROPLET(1f, 0.10f, 0.55f),
        DARK_DROPLET(0.58f, 0.10f, 0.55f),
    }

    data class Material(
        val density: Float,
        val night: Boolean,
        val capturePadding: Int,
        val blurRadius: Float,
        val saturation: Float,
        val contrast: Float,
        val whitePoint: Float,
        val edgeWidth: Float,
        val refractionAmount: Float,
        val actionsRefractionAmount: Float,
        val dispersion: Float,
        val magnification: Float,
        val edgeShading: Float,
        val tint: Int,
        val pressedTint: Int,
        val highlightAlpha: Float,
        val rim: Rim,
        val glowProgress: Float,
        val touchX: Float,
        val inputWidth: Int,
        val actionsLeft: Int,
    )

    fun params(
        width: Int,
        height: Int,
        density: Float,
        night: Boolean,
        config: BottomTabLiquidGlassConfig,
        inputWidth: Int = 0,
        actionsLeft: Int = 0,
        droplet: Boolean = false,
        press: Float = 0f,
        touchX: Float = width / 2f,
        glow: Float = press,
        drawHighlight: Boolean = true,
    ): Material {
        require(width > 0 && height > 0 && density > 0f)
        val split = inputWidth > 0 && actionsLeft > inputWidth && actionsLeft < width
        val progress = if (config.liquidGlassEnabled) press.coerceIn(0f, 1f) else 0f
        val refract = config.liquidGlassEnabled
        val amount = if (!refract) 0f else if (droplet) 14f * progress * density else CLEAR_DISPLACEMENT_DP * density
        val edgeWidth = if (!refract) 0f else if (droplet) 10f * progress * density else CLEAR_EDGE_WIDTH_DP * density
        val primaryWidth = if (split) inputWidth else width
        val actionsWidth = if (split) width - actionsLeft else 0
        val blurRadius = if (config.needsBackdrop && !droplet) {
            MAX_BLUR_RADIUS_DP * config.blurPercent.coerceIn(0, BottomTabLiquidGlassConfig.MAX_BLUR_PERCENT) /
                BottomTabLiquidGlassConfig.MAX_BLUR_PERCENT * density
        } else 0f
        return Material(
            density = density,
            night = night,
            capturePadding = ceil(maxOf(amount, if (!droplet && drawHighlight && refract) 40f * density else 0f)).toInt(),
            // Both material modes use the slider; the selection lens never treats the colors twice.
            blurRadius = blurRadius,
            saturation = if (blurRadius <= 0f) 1f else if (refract) 1.05f else 1.35f,
            contrast = if (blurRadius > 0f && refract) 1.08f else 1f,
            whitePoint = if (blurRadius <= 0f || night) 0f else if (refract) 0.17f else 0.18f,
            edgeWidth = edgeWidth,
            refractionAmount = if (droplet) amount else min(amount, min(primaryWidth, height) * 0.5f),
            actionsRefractionAmount = min(amount, min(actionsWidth, height) * 0.5f),
            dispersion = if (droplet && refract) 0.18f else 0f,
            magnification = if (droplet && refract) DROPLET_MAGNIFICATION * progress else 0f,
            edgeShading = if (refract && drawHighlight) (if (droplet) progress else 1f) * (if (night) 0.72f else 1f) else 0f,
            // Zero-radius blur remains translucent even though it needs no page capture.
            tint = if (droplet) selectionTint(night, progress) else surfaceTint(night, refract || config.blurEnabled, config),
            pressedTint = if (droplet) ((0.03f * progress * 255f).roundToInt() shl 24) else 0,
            highlightAlpha = if (refract && drawHighlight) (if (droplet) progress * (if (night) 0.80f else 0.90f) else 1f) else 0f,
            rim = when {
                droplet -> if (night) Rim.DARK_DROPLET else Rim.LIGHT_DROPLET
                night -> Rim.DARK_BAR
                else -> Rim.LIGHT_BAR
            },
            glowProgress = if (!droplet && refract) glow.coerceAtLeast(0f) else 0f,
            touchX = touchX,
            inputWidth = if (split) inputWidth else 0,
            actionsLeft = if (split) actionsLeft else 0,
        )
    }

    fun selectionTint(night: Boolean, progress: Float): Int =
        ((0.1f * (1f - progress) * 255f).roundToInt() shl 24) or (if (night) 0xFFFFFF else 0)

    fun surfaceAlpha(percent: Int): Int {
        val clamped = percent.coerceIn(0, BottomTabLiquidGlassConfig.MAX_SURFACE_ALPHA_PERCENT)
        return (clamped * 255f / BottomTabLiquidGlassConfig.MAX_SURFACE_ALPHA_PERCENT).roundToInt()
    }

    fun surfaceTint(
        night: Boolean,
        translucent: Boolean,
        config: BottomTabLiquidGlassConfig = BottomTabLiquidGlassConfig.DEFAULT,
    ): Int {
        val alpha = if (!translucent) 0xFF else surfaceAlpha(config.surfaceAlphaPercent)
        return (alpha shl 24) or (if (night) DARK_SURFACE_RGB else LIGHT_SURFACE_RGB)
    }

    fun margin(material: Material): Int = maxOf(
        material.capturePadding,
        filterPadding(material, 1 shl LiquidGlassBlur.levels(material.blurRadius).high),
    )

    fun filterPadding(material: Material, scale: Int, kernel: LiquidGlassBlur.Kernel? = null): Int = when {
        material.blurRadius > 0f -> kernel?.padding(scale) ?: (LiquidGlassBlur.MAX_PADDING * scale)
        material.dispersion > 0f -> ceil(16f * material.density).toInt()
        material.refractionAmount > 0f -> 2
        else -> 0
    }
}
