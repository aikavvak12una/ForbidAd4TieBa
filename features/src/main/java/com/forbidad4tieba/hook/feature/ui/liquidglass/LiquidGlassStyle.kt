// Copyright 2026, compose-miuix-ui contributors
// SPDX-License-Identifier: Apache-2.0
// Floating bar material calibrated on a 56dp capsule at 440dpi.
// Source mapping and modification details: app/src/main/assets/open-source-licenses.txt.
package com.forbidad4tieba.hook.feature.ui.liquidglass

import com.forbidad4tieba.hook.config.BottomTabLiquidGlassConfig
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** One material policy is consumed by both the Tab and split reply surfaces. */
internal object LiquidGlassStyle {
    const val PRESS_IN_MS = 180L
    const val PRESS_OUT_MS = 320L
    const val PRESS_SCALE = 0.95f
    const val SELECTED_TAB_COLOR = 0xFF4070FF.toInt()
    private const val ARTWORK_SCALE = 1.2f
    private const val DROPLET_REFRACTION_DP = 14f
    private const val DROPLET_DISPERSION = 0.5f

    // Floating-bar material only; these values do not configure custom page backgrounds.
    const val MAX_BLUR_RADIUS_DP = 12f
    // The soft refraction zone is calibrated for a 56 dp capsule
    // with an optical corner radius of 1.5 times the geometric radius.
    const val CLEAR_HEIGHT_FRACTION = 0.15f
    private const val CLEAR_EDGE_WIDTH_DP = 20f
    private const val CLEAR_DISPLACEMENT_DP = 48f * 0.7f
    const val LIGHT_SURFACE_RGB = 0xFFFFFF
    const val DARK_SURFACE_RGB = 0x242424
    const val SURFACE_EFFECT_RANGE_SCALE = 0.75f
    // Keep the calibrated 40% setting independent of the default so saved values retain their grade.
    private const val REFERENCE_PIVOT_EFFECTIVE_PERCENT = 40f * SURFACE_EFFECT_RANGE_SCALE
    // At the pivot, #f3f3f3 becomes #f8f8f8 in light mode and black becomes #222222 in dark mode.
    private const val BASELINE_LIGHT_SCALE = 0.559f
    private const val BASELINE_LIGHT_BIAS = 0.439f
    private const val CLEAR_LIGHT_SCALE = 0.988f
    private const val BASELINE_DARK_SCALE = 0.7225098f
    private const val BASELINE_DARK_BIAS = 0.1339935f
    private const val OPAQUE_DARK_BIAS = 36f / 255f
    const val SHADOW_RADIUS_DP = 12f
    const val SHADOW_OFFSET_Y_DP = 0f
    const val LIGHT_SHADOW_COLOR = 0x14000000
    const val DARK_SHADOW_COLOR = 0x2E000000
    const val GLASS_SHADOW_RADIUS_DP = 9f
    const val GLASS_SHADOW_OFFSET_Y_DP = 6.5f
    const val LIGHT_GLASS_SHADOW_COLOR = 0x0B000000
    const val DARK_GLASS_SHADOW_COLOR = 0x20000000
    const val DROPLET_SHADOW_RADIUS_DP = 8f

    enum class Rim(val intensity: Float, val specular: Float = 0f) {
        LIGHT_BAR(0.443f),
        DARK_BAR(0.16f),
        DROPLET(0.12f, 1f),
    }

    data class Material(
        val density: Float,
        val rimDensity: Float,
        val night: Boolean,
        val droplet: Boolean,
        val capturePadding: Int,
        val blurRadius: Float,
        val saturation: Float,
        val colorScale: Float,
        val colorBias: Float,
        val edgeWidth: Float,
        val refractionAmount: Float,
        val actionsRefractionAmount: Float,
        val dispersion: Float,
        val edgeShading: Float,
        val backdropAlpha: Float,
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
        val amount = if (!refract) 0f else if (droplet) DROPLET_REFRACTION_DP * progress * density else CLEAR_DISPLACEMENT_DP * density
        val edgeWidth = if (!refract) 0f else if (droplet) 10f * progress * density else CLEAR_EDGE_WIDTH_DP * density
        val primaryWidth = if (split) inputWidth else width
        val actionsWidth = if (split) width - actionsLeft else 0
        val blurRadius = if (config.needsBackdrop && !droplet) {
            val percent = config.blurPercent.coerceIn(0, BottomTabLiquidGlassConfig.MAX_BLUR_PERCENT)
            val fraction = percent.toFloat() / BottomTabLiquidGlassConfig.MAX_BLUR_PERCENT
            // Match the observed spread at 17% while retaining both slider endpoints.
            val strength = if (refract) (3.6f * fraction / (1f + 2.6f * fraction)).pow(1.5f) else fraction
            MAX_BLUR_RADIUS_DP * strength * density
        } else 0f
        val grade = blurRadius > 0f && refract
        // The slider spans clear to 75% effective tint.
        val (gradedScale, gradedBias) = if (grade) gradedSurface(night, config.surfaceAlphaPercent) else 1f to 0f
        return Material(
            density = density,
            // A short split reply has four rounded ends. Scale only the rim, keeping a
            // floor for small bars and capping taller ones at the home bar's stroke.
            rimDensity = if (split && !droplet) {
                (height / LiquidGlassBarMetrics.TAB_HEIGHT_DP).coerceIn(0.8f * density, density)
            } else density,
            night = night,
            droplet = droplet,
            capturePadding = ceil(maxOf(amount, if (!droplet && drawHighlight && refract) 40f * density else 0f)).toInt(),
            blurRadius = blurRadius,
            saturation = when {
                !grade -> if (blurRadius > 0f) 1.35f else 1f
                night -> 1.25f
                else -> 1.5f
            },
            colorScale = gradedScale,
            colorBias = gradedBias,
            edgeWidth = edgeWidth,
            refractionAmount = if (droplet) amount else min(amount, min(primaryWidth, height) * 0.5f),
            actionsRefractionAmount = min(amount, min(actionsWidth, height) * 0.5f),
            dispersion = if (droplet && refract) DROPLET_DISPERSION else 0f,
            edgeShading = if (refract && drawHighlight && !droplet) 1f else 0f,
            // Ease the refracted artwork into the native tabs underneath the resting tint.
            backdropAlpha = if (droplet) progress * progress * (3f - 2f * progress) else 1f,
            // Zero-radius blur remains translucent even though it needs no page capture.
            tint = when {
                droplet -> selectionTint(night, progress)
                grade -> if (night) DARK_SURFACE_RGB else LIGHT_SURFACE_RGB
                else -> surfaceTint(night, refract || config.blurEnabled, config)
            },
            pressedTint = if (droplet) ((0.03f * progress * 255f).roundToInt() shl 24) else 0,
            highlightAlpha = if (refract && drawHighlight) (if (droplet) progress else 1f) else 0f,
            rim = when {
                droplet -> Rim.DROPLET
                night -> Rim.DARK_BAR
                else -> Rim.LIGHT_BAR
            },
            glowProgress = if (!droplet && refract) glow.coerceAtLeast(0f) else 0f,
            touchX = touchX,
            inputWidth = if (split) inputWidth else 0,
            actionsLeft = if (split) actionsLeft else 0,
        )
    }

    /** Distance is measured in tab columns. Adjacent zoom weights add up to one during a drag. */
    fun artworkScale(distance: Float, progress: Float, barScale: Float): Float {
        val t = (1f - abs(distance)).coerceIn(0f, 1f)
        val weight = t * t * (3f - 2f * t)
        return 1f + (ARTWORK_SCALE / barScale - 1f) * progress * weight
    }

    fun selectionTint(night: Boolean, progress: Float): Int =
        ((0.1f * (1f - progress) * 255f).roundToInt() shl 24) or (if (night) 0xFFFFFF else 0)

    private fun gradedSurface(night: Boolean, percent: Int): Pair<Float, Float> {
        val clamped = percent.coerceIn(0, BottomTabLiquidGlassConfig.MAX_SURFACE_ALPHA_PERCENT)
        val effective = clamped * SURFACE_EFFECT_RANGE_SCALE
        val pivot = REFERENCE_PIVOT_EFFECTIVE_PERCENT
        val fullSpan = BottomTabLiquidGlassConfig.MAX_SURFACE_ALPHA_PERCENT - pivot
        return if (!night) {
            if (effective <= pivot) {
                val t = effective / pivot
                (CLEAR_LIGHT_SCALE + (BASELINE_LIGHT_SCALE - CLEAR_LIGHT_SCALE) * t) to (BASELINE_LIGHT_BIAS * t)
            } else {
                val t = (effective - pivot) / fullSpan
                (BASELINE_LIGHT_SCALE * (1f - t)) to (BASELINE_LIGHT_BIAS + (1f - BASELINE_LIGHT_BIAS) * t)
            }
        } else {
            if (effective <= pivot) {
                val t = effective / pivot
                (1f + (BASELINE_DARK_SCALE - 1f) * t) to (BASELINE_DARK_BIAS * t)
            } else {
                val t = (effective - pivot) / fullSpan
                (BASELINE_DARK_SCALE * (1f - t)) to (BASELINE_DARK_BIAS + (OPAQUE_DARK_BIAS - BASELINE_DARK_BIAS) * t)
            }
        }
    }

    fun surfaceAlpha(percent: Int): Int {
        val clamped = percent.coerceIn(0, BottomTabLiquidGlassConfig.MAX_SURFACE_ALPHA_PERCENT)
        return (clamped * SURFACE_EFFECT_RANGE_SCALE * 255f / BottomTabLiquidGlassConfig.MAX_SURFACE_ALPHA_PERCENT)
            .roundToInt()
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
        // Reserve the widest sample offset throughout the press so the lens texture stays the same size.
        material.dispersion > 0f ->
            ceil(DROPLET_REFRACTION_DP * material.density * (1f + material.dispersion)).toInt()
        material.refractionAmount > 0f -> 2
        else -> 0
    }
}
