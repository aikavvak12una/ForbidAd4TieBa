// Copyright 2026, compose-miuix-ui contributors
// SPDX-License-Identifier: Apache-2.0
// Adapted from miuix-blur 0.9.4, BlurEffect.kt; see app/src/main/assets/open-source-licenses.txt.
package com.forbidad4tieba.hook.feature.ui.liquidglass

import kotlin.math.ceil
import kotlin.math.exp

/** The reference blur's Gaussian kernel and continuous resolution transitions. */
internal object LiquidGlassBlur {
    const val KERNEL_RADIUS = 13
    const val PREFILTER_RADIUS = 1.9f
    private const val SAMPLING_GUARD = 3
    const val MAX_PADDING = KERNEL_RADIUS + SAMPLING_GUARD
    data class Levels(val low: Int, val high: Int, val mix: Float)
    data class Kernel(val offsets: FloatArray, val weights: FloatArray) {
        private val reach = ceil(offsets.lastOrNull() ?: 0f).toInt()

        fun padding(scale: Int): Int {
            val prefilter = if (scale == 1) 0 else ceil(3f * PREFILTER_RADIUS / scale).toInt()
            return minOf(MAX_PADDING, reach + SAMPLING_GUARD + prefilter) * scale
        }
    }

    private val boundaries = floatArrayOf(2.25f, 9.5f, 20f, 44.10215f)
    private val boxVariance = floatArrayOf(0f, 3.0265f, 7.5625f, 9f, 202.696f)

    fun levels(radius: Float): Levels {
        val sigma = radius * 0.45f
        for (level in boundaries.indices) {
            val low = boundaries[level] * 0.88f
            val high = boundaries[level] * 1.12f
            if (sigma <= low) return Levels(level, level, 0f)
            if (sigma < high) {
                val progress = (sigma - low) / (high - low)
                val mix = progress * progress * (3f - 2f * progress)
                if (mix <= 0.001f) return Levels(level, level, 0f)
                if (mix >= 0.999f) return Levels(level + 1, level + 1, 0f)
                return Levels(level, level + 1, mix)
            }
        }
        return Levels(boundaries.size, boundaries.size, 0f)
    }

    fun kernel(radius: Float, level: Int, bilinearHalf: Boolean = false): Kernel {
        val scale = (1 shl level).toFloat()
        val sigma = radius * 0.45f
        // A 2:1 bilinear sample averages two adjacent pixels per axis (variance 0.25).
        // The half-size glass pass only uses the bilinear sample, without a separate pre-blur.
        val inputVariance = if (bilinearHalf) 0.25f else boxVariance[level]
        val variance = ((sigma * sigma - inputVariance) / (scale * scale)).coerceAtLeast(0.1f)
        if (radius <= 0f || variance <= 0.25f) return Kernel(FloatArray(0), FloatArray(0))
        val raw = DoubleArray(KERNEL_RADIUS + 1) { exp(-0.5 * it.toDouble() * it / variance) }
        var total = raw[0]
        for (i in 1..KERNEL_RADIUS) total += raw[i] * 2.0
        for (i in raw.indices) raw[i] /= total
        val offsets = FloatArray((KERNEL_RADIUS + 1) / 2)
        val weights = FloatArray(offsets.size)
        val halfCentre = raw[0] * 0.5
        offsets[0] = (raw[1] / (halfCentre + raw[1])).toFloat()
        var count = 1
        var i = 2
        while (i < KERNEL_RADIUS && count < weights.size) {
            val a = raw[i]
            val b = raw[i + 1]
            val combined = a + b
            if (combined < 0.002) break
            offsets[count] = ((a * i + b * (i + 1)) / combined).toFloat()
            weights[count] = combined.toFloat()
            count++
            i += 2
        }
        var sum = 0f
        for (j in 1 until count) sum += weights[j]
        weights[0] = (0.5f - sum).coerceAtLeast(0f)
        return Kernel(offsets.copyOf(count), weights.copyOf(count))
    }
}
