// Copyright 2026, compose-miuix-ui contributors
// SPDX-License-Identifier: Apache-2.0
// Adapted from miuix DampedDragAnimation (itself adapted from Kyant0/AndroidLiquidGlass).
// Local changes: native gesture state and analytical spring channels without Compose.
// Source revisions and notices: app/src/main/assets/open-source-licenses.txt.
package com.forbidad4tieba.hook.feature.ui.liquidglass

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** Gesture state in row coordinates. Resting, including a stationary hold, requires no frames. */
internal class DropletMotion(private val effectsEnabled: Boolean = true) {
    companion object {
        private const val DRAG_TRACKING_FREQUENCY = 115.0
        private const val MAX_TRANSITION_FRAME_SECONDS = 0.05f
        private const val DRAG_OFFSET_LIMIT_COLUMNS = 2.2f
        private const val PRESSED_SCALE = 1.36f
        private const val DRAG_DEFORMATION = 0.66f
    }

    private val position = if (effectsEnabled) Channel(0f, 24.0, 0.85, 0.1f)
        else Channel(0f, sqrt(1000.0), 1.0, 0.1f)
    // The bar keeps its own tracking and glow. Only the lens follows KernelSU's drag spring.
    private val lensPosition = if (effectsEnabled) Channel(0f, sqrt(1000.0), 1.0, 0.1f) else position
    private val pressure = Channel(0f, sqrt(1000.0), 1.0, 0.001f)
    private val lensPressure = Channel(0f, sqrt(1000.0), 1.0, 0.001f)
    private val width = Channel(1f, sqrt(250.0), 0.6, 0.001f)
    private val height = Channel(1f, sqrt(250.0), 0.7, 0.001f)
    private val glow = Channel(0f, sqrt(300.0), 1.0, 0.001f)
    private val dragOffset = Channel(0f, 45.0, 1.0, 0.5f)
    private var columnWidth = 1f
    private val arrivalDistance: Float get() = columnWidth * 0.06f
    private var releasePending = false
    private var lensReleasePending = false
    private var traveled = false
    private var dragging = false
    private var travel = 1f
    // Velocity is signed and measured in full tab ranges per second, independent of DPI.
    private val velocity: Float get() = if (effectsEnabled) lensPosition.velocity / travel / 10f else 0f

    val x: Float get() = position.value
    val lensX: Float get() = lensPosition.value
    val targetX: Float get() = position.target
    val pressProgress: Float get() = pressure.value.coerceIn(0f, 1f)
    val lensProgress: Float get() = lensPressure.value.coerceIn(0f, 1f)
    val glowProgress: Float get() = glow.value.coerceAtLeast(0f)
    val accumulatedDrag: Float get() = dragOffset.value
    // Attenuate the final displacement so fast drags keep the same ratio even at the cap.
    val scaleX: Float get() {
        val stretch = (velocity * 0.75f).coerceIn(-0.2f, 0.2f)
        return width.value * (1f + DRAG_DEFORMATION * stretch / (1f - stretch))
    }
    val scaleY: Float get() = height.value * (1f - DRAG_DEFORMATION * (velocity * 0.25f).coerceIn(-0.2f, 0.2f))
    val isAnimating: Boolean get() = releasePending || position.moving || pressure.moving || glow.moving ||
        dragOffset.moving || lensReleasePending || lensPosition.moving || lensPressure.moving || width.moving || height.moving

    fun setColumnWidth(value: Float, tabCount: Int = 2) {
        columnWidth = value.coerceAtLeast(1f)
        travel = columnWidth * (tabCount - 1).coerceAtLeast(1)
        position.threshold = columnWidth * 0.001f
        lensPosition.threshold = position.threshold
    }

    fun moveTo(x: Float) {
        if (effectsEnabled && abs(x - position.value) > arrivalDistance) traveled = true
        position.target = x
        lensPosition.target = x
        dragging = false
    }

    fun dragTo(destination: Float, delta: Float) {
        moveTo(destination)
        if (!effectsEnabled) return
        dragging = true
        val limit = columnWidth * DRAG_OFFSET_LIMIT_COLUMNS
        dragOffset.target = (dragOffset.target + delta).coerceIn(-limit, limit)
    }

    fun previewAt(destination: Float) {
        // Native selection may confirm this same target on UP, so start sliding on preview.
        moveTo(destination)
        touchDown()
    }

    fun touchDown() {
        press()
        if (effectsEnabled) glow.target = 1f
    }

    fun touchUp() {
        glow.target = 0f
        dragOffset.target = 0f
    }

    fun press() {
        releasePending = false
        lensReleasePending = false
        if (!effectsEnabled) return
        pressure.target = 1f
        lensPressure.target = 1f
        width.target = PRESSED_SCALE
        height.target = PRESSED_SCALE
    }

    /** Keep the lens open during travel; shrinking early hides its arrival at the chosen tab. */
    fun release() {
        dragging = false
        releasePending = effectsEnabled
        lensReleasePending = effectsEnabled
        // Build the glow in flight so landing only changes its target, never its brightness.
        if (traveled) glow.target = 0.65f
        releaseIfArrived()
    }

    fun snapTo(x: Float) {
        position.snapTo(x)
        lensPosition.snapTo(x)
        pressure.snapTo(0f)
        lensPressure.snapTo(0f)
        lensReleasePending = false
        width.snapTo(1f)
        height.snapTo(1f)
        dragging = false
        glow.snapTo(0f)
        dragOffset.snapTo(0f)
        releasePending = false
        traveled = false
    }

    fun advance(seconds: Float, durationScale: Float = 1f): Boolean {
        if (durationScale <= 0f) {
            snapTo(targetX)
            return false
        }
        if (!seconds.isFinite() || seconds <= 0f) return isAnimating
        // A blocked UI thread can otherwise consume the whole slide or release in one frame.
        // Bound wall time before applying the system speed, leaving finger tracking uncapped.
        val frame = if (!dragging && (traveled || pressure.moving)) {
            seconds.coerceAtMost(MAX_TRANSITION_FRAME_SECONDS)
        } else seconds
        val elapsed = (frame / durationScale).toDouble()
        if (dragging) position.advance(elapsed, frequency = DRAG_TRACKING_FREQUENCY, damping = 1.0)
        else position.advance(elapsed)
        if (effectsEnabled) lensPosition.advance(elapsed)
        releaseIfArrived()
        pressure.advance(elapsed)
        lensPressure.advance(elapsed)
        width.advance(elapsed)
        height.advance(elapsed)
        glow.advance(elapsed)
        dragOffset.advance(elapsed)
        return isAnimating
    }

    private fun releaseIfArrived() {
        if (releasePending && abs(position.value - position.target) <= arrivalDistance) {
            releasePending = false
            pressure.target = 0f
            glow.target = 0f
            traveled = false
        }
        // The bar can settle first. Keep the slower lens open until it reaches the landing window.
        if (lensReleasePending && abs(lensPosition.value - lensPosition.target) <= travel * 0.025f) {
            lensReleasePending = false
            lensPressure.target = 0f
            width.target = 1f
            height.target = 1f
        }
    }

    /** Exact damped-oscillator step; frame rate and skipped frames do not change the trajectory. */
    private class Channel(
        initial: Float,
        private val frequency: Double,
        private val damping: Double,
        var threshold: Float,
    ) {
        var value = initial
            private set
        var velocity = 0f
            private set
        var target = initial
        val moving: Boolean get() = abs(value - target) > threshold || abs(velocity) > threshold * 62.5f

        fun snapTo(next: Float) {
            value = next
            target = next
            velocity = 0f
        }

        fun advance(seconds: Double, frequency: Double = this.frequency, damping: Double = this.damping) {
            if (!moving) { snapTo(target); return }
            val offset = (value - target).toDouble()
            val speed = velocity.toDouble()
            val decay = exp(-damping * frequency * seconds)
            if (damping == 1.0) {
                val slope = speed + frequency * offset
                value = (target + decay * (offset + slope * seconds)).toFloat()
                velocity = (decay * (speed - frequency * slope * seconds)).toFloat()
            } else {
                val angular = frequency * sqrt(max(0.0, 1.0 - damping * damping))
                val sine = sin(angular * seconds)
                val cosine = cos(angular * seconds)
                val slope = (speed + damping * frequency * offset) / angular
                val wave = offset * cosine + slope * sine
                value = (target + decay * wave).toFloat()
                velocity = (decay * (angular * (slope * cosine - offset * sine) - damping * frequency * wave)).toFloat()
            }
            if (!moving) snapTo(target)
        }
    }
}
