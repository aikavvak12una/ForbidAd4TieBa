package com.forbidad4tieba.hook.feature.ui.liquidglass

import android.graphics.Path
import kotlin.math.min

/** Keeps the single or split-capsule clip path until dimensions change. */
internal class LiquidGlassClip {
    private val path = Path()
    private var width = Int.MIN_VALUE
    private var height = Int.MIN_VALUE
    private var inputWidth = Int.MIN_VALUE
    private var actionsLeft = Int.MIN_VALUE

    fun forSize(w: Int, h: Int, leftWidth: Int = 0, rightLeft: Int = 0): Path {
        if (width != w || height != h || inputWidth != leftWidth || actionsLeft != rightLeft) {
            path.reset()
            val hf = h.toFloat()
            if (leftWidth > 0 && rightLeft < w) {
                val leftR = min(leftWidth.toFloat(), hf) / 2f
                path.addRoundRect(0f, 0f, leftWidth.toFloat(), hf, leftR, leftR, Path.Direction.CW)
                val rightW = (w - rightLeft).toFloat()
                val rightR = min(rightW, hf) / 2f
                path.addRoundRect(rightLeft.toFloat(), 0f, w.toFloat(), hf, rightR, rightR, Path.Direction.CW)
            } else {
                val radius = min(w, h) / 2f
                path.addRoundRect(0f, 0f, w.toFloat(), hf, radius, radius, Path.Direction.CW)
            }
            width = w
            height = h
            inputWidth = leftWidth
            actionsLeft = rightLeft
        }
        return path
    }
}
