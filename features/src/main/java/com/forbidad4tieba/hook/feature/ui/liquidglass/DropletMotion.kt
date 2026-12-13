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
    private val position = if (effectsEnabled) Channel(0f, 24.0, 0.85, 0.1f)
        else Channel(0f, sqrt(1000.0), 1.0, 0.1f)
    private val pressure = Channel(0f, sqrt(1000.0), 1.0, 0.001f)
    private val width = Channel(1f, sqrt(250.0), 0.6, 0.001f)
    private val height = Channel(1f, sqrt(250.0), 0.7, 0.001f)
    private val glow = Channel(0f, sqrt(300.0), 1.0, 0.001f)
    private val dragOffset = Channel(0f, sqrt(300.0), 1.0, 0.5f)
    private var columnWidth = 1f
    private val arrivalDistance: Float get() = columnWidth * 0.06f
    private var releasePending = false
    private var traveled = false
    private var dragging = false
    private var stretch = 0f
    var outgoingX = 0f
        private set
    var outgoingAlpha = 0f
        private set

    val x: Float get() = position.value
    val targetX: Float get() = position.target
    val pressProgress: Float get() = pressure.value.coerceIn(0f, 1f)
    val glowProgress: Float get() = glow.value.coerceAtLeast(0f)
    val accumulatedDrag: Float get() = dragOffset.value
    val scaleX: Float get() = width.value * (1f + stretch)
    val scaleY: Float get() = height.value * (1f - stretch * 0.35f)
    val isAnimating: Boolean get() = releasePending || position.moving || pressure.moving ||
        width.moving || height.moving || glow.moving || dragOffset.moving || outgoingAlpha > 0f

    fun setColumnWidth(value: Float) {
        columnWidth = value.coerceAtLeast(1f)
        position.threshold = columnWidth * 0.001f
    }

    fun moveTo(x: Float) {
        if (effectsEnabled && abs(x - position.value) > arrivalDistance) traveled = true
        position.target = x
        dragging = false
    }

    fun dragTo(destination: Float, delta: Float) {
        moveTo(destination)
        if (!effectsEnabled) return
        dragging = true
        dragOffset.snapTo(dragOffset.value + delta)
    }

    fun previewAt(destination: Float) {
        val previous = x
        snapTo(destination)
        if (effectsEnabled && abs(previous - destination) > arrivalDistance) {
            outgoingX = previous
            outgoingAlpha = 1f
        }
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
        if (!effectsEnabled) return
        pressure.target = 1f
        width.target = 1.15f
        height.target = 1.35f
    }

    /** Keep the lens open during travel; shrinking early hides its arrival at the chosen tab. */
    fun release() {
        dragging = false
        releasePending = effectsEnabled
        releaseIfArrived()
    }

    fun snapTo(x: Float) {
        position.snapTo(x)
        pressure.snapTo(0f)
        width.snapTo(1f)
        height.snapTo(1f)
        stretch = 0f
        outgoingAlpha = 0f
        dragging = false
        glow.snapTo(0f)
        dragOffset.snapTo(0f)
        releasePending = false
        traveled = false
    }

    fun advance(seconds: Float): Boolean {
        if (!seconds.isFinite() || seconds <= 0f) return isAnimating
        val elapsed = seconds.toDouble()
        if (dragging) position.advance(elapsed, frequency = 40.0, damping = 1.0)
        else position.advance(elapsed)
        if (effectsEnabled) stretch = (abs(position.velocity) * 0.015f / columnWidth).coerceAtMost(0.1f)
        if (outgoingAlpha > 0f) outgoingAlpha = (outgoingAlpha - seconds / 0.14f).coerceAtLeast(0f)
        releaseIfArrived()
        pressure.advance(elapsed)
        width.advance(elapsed)
        height.advance(elapsed)
        glow.advance(elapsed)
        dragOffset.advance(elapsed)
        return isAnimating
    }

    private fun releaseIfArrived() {
        if (!releasePending || abs(position.value - position.target) > arrivalDistance) return
        releasePending = false
        pressure.target = 0f
        width.target = 1f
        height.target = 1f
        if (traveled && effectsEnabled) {
            traveled = false
            glow.snapTo(maxOf(glow.value, 0.65f))
            glow.target = 0f
        } else {
            traveled = false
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
