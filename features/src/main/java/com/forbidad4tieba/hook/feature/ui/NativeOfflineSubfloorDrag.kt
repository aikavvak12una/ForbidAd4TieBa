package com.forbidad4tieba.hook.feature.ui

import kotlin.math.abs

/** Single-pointer downward admission after the reply content reaches its top. */
internal class NativeOfflineSubfloorDrag(private val slop: Float, private val dismissDistance: Float) {
    private var startX = 0f
    private var startY = 0f
    private var tracking = false
    var dragging = false
        private set
    var distance = 0f
        private set

    fun begin(x: Float, y: Float) {
        cancel()
        startX = x
        startY = y
        tracking = true
    }

    fun move(x: Float, y: Float, atTop: Boolean): Boolean {
        if (!tracking) return false
        if (!dragging && !atTop) {
            startX = x
            startY = y
            return false
        }
        val dy = y - startY
        if (!dragging) {
            val dx = abs(x - startX)
            if ((dx > slop && dx >= abs(dy)) || dy < -slop) {
                tracking = false
                return false
            }
            if (dy <= slop || dy <= dx) return false
            dragging = true
        }
        distance = dy.coerceAtLeast(0f)
        return true
    }

    fun end(): Boolean {
        val dismiss = dragging && distance > dismissDistance
        cancel()
        return dismiss
    }

    fun cancel() {
        tracking = false
        dragging = false
        distance = 0f
    }
}
