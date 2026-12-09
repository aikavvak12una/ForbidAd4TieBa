package com.forbidad4tieba.hook.feature.ui.liquidglass

import com.forbidad4tieba.hook.config.BottomTabLiquidGlassConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiquidGlassRuntimePolicyTest {
    private val config = BottomTabLiquidGlassConfig(blurEnabled = true, liquidGlassEnabled = true)

    @Test
    fun disabledMaterialRequestsNoBackdropOrShaderWork() {
        val disabled = config.copy(blurEnabled = false, liquidGlassEnabled = false)
        for (droplet in listOf(false, true)) {
            val params = LiquidGlassStyle.params(
                620, 112, 2f, false, disabled, droplet = droplet, press = 1f,
            )
            assertEquals(0f, params.blurRadius, 0f)
            assertEquals(0f, params.refractionAmount, 0f)
            assertEquals(0f, params.dispersion, 0f)
            assertEquals(0f, params.magnification, 0f)
            assertEquals(0f, params.edgeShading, 0f)
            assertEquals(0f, params.highlightAlpha, 0f)
            assertEquals(0f, params.glowProgress, 0f)
        }
        assertFalse(disabled.needsBackdrop)
        val flat = LiquidGlassStyle.params(620, 112, 2f, false, disabled)
        assertEquals(255, flat.tint ushr 24)
        assertEquals(0, LiquidGlassStyle.margin(flat))
    }

    @Test
    fun zeroBlurKeepsThePageVisibleThroughBothBarsWithoutCapture() {
        val clear = config.copy(blurEnabled = true, liquidGlassEnabled = false, blurPercent = 0)
        assertFalse(clear.needsBackdrop)
        for (night in listOf(false, true)) {
            for (split in listOf(false, true)) {
                val zero = LiquidGlassStyle.params(
                    672, 96, 2f, night, clear,
                    inputWidth = if (split) 394 else 0,
                    actionsLeft = if (split) 410 else 0,
                )
                assertTrue((zero.tint ushr 24) in 1..254)
                assertEquals(0f, zero.blurRadius, 0f)
                assertEquals(0f, zero.refractionAmount, 0f)
                assertEquals(0, LiquidGlassStyle.margin(zero))
            }
        }
    }

    @Test
    fun singleSurfaceAlphaControlsBothLightAndDarkTranslucentOverlays() {
        assertEquals(LiquidGlassStyle.LIGHT_SURFACE_ALPHA, LiquidGlassStyle.surfaceTint(night = false, translucent = true) ushr 24)
        assertEquals(LiquidGlassStyle.DARK_SURFACE_ALPHA, LiquidGlassStyle.surfaceTint(night = true, translucent = true) ushr 24)

        val transparent = config.copy(surfaceAlphaPercent = 0)
        val lightClear = LiquidGlassStyle.params(620, 112, 2f, night = false, config = transparent)
        val darkClear = LiquidGlassStyle.params(620, 112, 2f, night = true, config = transparent)
        assertEquals(0, lightClear.tint ushr 24)
        assertEquals(LiquidGlassStyle.LIGHT_SURFACE_RGB, lightClear.tint and 0xFFFFFF)
        assertEquals(0, darkClear.tint ushr 24)
        assertEquals(LiquidGlassStyle.DARK_SURFACE_RGB, darkClear.tint and 0xFFFFFF)

        val mid = config.copy(surfaceAlphaPercent = 40)
        assertEquals(102, LiquidGlassStyle.params(620, 112, 2f, night = false, config = mid).tint ushr 24)
        assertEquals(102, LiquidGlassStyle.params(620, 112, 2f, night = true, config = mid).tint ushr 24)

        val opaque = config.copy(surfaceAlphaPercent = 100)
        assertEquals(255, LiquidGlassStyle.params(620, 112, 2f, night = false, config = opaque).tint ushr 24)
        assertEquals(255, LiquidGlassStyle.params(620, 112, 2f, night = true, config = opaque).tint ushr 24)

        val disabled = transparent.copy(blurEnabled = false, liquidGlassEnabled = false)
        assertEquals(255, LiquidGlassStyle.params(620, 112, 2f, night = false, config = disabled).tint ushr 24)
        assertEquals(255, LiquidGlassStyle.params(620, 112, 2f, night = true, config = disabled).tint ushr 24)

        val dropletResting = LiquidGlassStyle.params(620, 112, 2f, night = false, config = transparent, droplet = true, press = 0f)
        assertEquals(LiquidGlassStyle.selectionTint(night = false, progress = 0f), dropletResting.tint)
        assertEquals(0f, dropletResting.magnification, 0f)
        assertEquals(0f, dropletResting.edgeShading, 0f)

        val dropletActive = LiquidGlassStyle.params(620, 112, 2f, night = false, config = transparent, droplet = true, press = 1f)
        assertEquals(LiquidGlassStyle.DROPLET_MAGNIFICATION, dropletActive.magnification, 0f)
        assertTrue(dropletActive.edgeShading > 0f)
        assertTrue(dropletActive.dispersion > 0f)

        val hiddenTabBackdrop = LiquidGlassStyle.params(620, 112, 2f, night = false, config = transparent, drawHighlight = false)
        assertEquals(0f, hiddenTabBackdrop.edgeShading, 0f)
        assertEquals(0f, hiddenTabBackdrop.highlightAlpha, 0f)
    }

    @Test
    fun tapTransitionTriggersArrivalGlowWhichDecaysToRest() {
        val motion = DropletMotion(effectsEnabled = true)
        motion.setSpan(300f)
        motion.moveTo(300f)
        motion.press()
        motion.release()
        var sawArrivalGlow = false
        repeat(180) {
            val running = motion.advance(1f / 60f)
            if (motion.glowProgress > 0.1f) sawArrivalGlow = true
            if (!running) return@repeat
        }
        assertTrue("Expected brief arrival glow after droplet lands on destination tab", sawArrivalGlow)
        assertEquals(0f, motion.glowProgress, 0f)
        assertEquals(0f, motion.pressProgress, 0f)
        assertFalse(motion.isAnimating)
    }

    @Test
    fun selectionMotionConvergesAndCancellationClearsItsDebt() {
        val motion = held()
        motion.moveTo(300f)
        motion.advance(0.04f)
        val beforeReversal = motion.x
        motion.moveTo(0f)
        assertEquals(beforeReversal, motion.x, 0f)
        settle(motion)
        assertEquals(0f, motion.x, 0f)
        assertEquals(DropletMotion.HELD_SCALE, motion.scaleX, 0f)

        motion.moveTo(300f)
        motion.release()
        motion.advance(0.05f)
        motion.snapTo(0f)
        assertFalse(motion.isAnimating)
        assertFalse(motion.advance(0.5f))
        assertEquals(0f, motion.x, 0f)
        assertEquals(0f, motion.pressProgress, 0f)
        assertEquals(1f, motion.scaleX, 0f)
        assertEquals(1f, motion.scaleY, 0f)
    }

    @Test
    fun disabledFeedbackStillMovesSelectionWithoutDeformation() {
        val motion = DropletMotion(effectsEnabled = false)
        motion.setSpan(300f)
        motion.press()
        motion.moveTo(300f)
        motion.release()
        repeat(60) {
            motion.advance(1f / 60f)
            assertEquals(0f, motion.pressProgress, 0f)
            assertEquals(1f, motion.scaleX, 0f)
            assertEquals(1f, motion.scaleY, 0f)
        }
        assertEquals(300f, motion.x, 0f)
        assertFalse(motion.isAnimating)
    }

    @Test
    fun autoHideAccumulatesResetsAndRestoresNativeHiddenState() {
        val state = PostReplyAutoHideState()
        assertNull(state.onScroll(100, 1000, 128))
        assertEquals(true, state.onScroll(28, 1016, 128))
        assertNull(state.onScroll(-23, 1900, 24))
        assertEquals(false, state.onScroll(-1, 1916, 24))

        state.onScroll(128, 1000, 128)
        state.hideThresholdPx = 256
        state.showThresholdPx = 48
        state.reset()
        assertFalse(state.hidden)
        assertEquals(0, state.accumulatedDy)
        assertEquals(0, state.hideThresholdPx)
        assertEquals(0, state.showThresholdPx)

        state.reset(initiallyHidden = true)
        assertNull(state.onScroll(300, 1000, 128))
        assertTrue(state.hidden)
        assertEquals(false, state.onScroll(-24, 2000, 24))
    }

    @Test
    fun scrollSingleLevelBlurCollapsesDualLevelBandsWithoutChangingHighTier() {
        val blendRadius = 21f // sigma = 9.45, inside [8.36, 10.64] transition between levels 1 and 2
        assertTrue(LiquidGlassBlur.isDualLevel(blendRadius))
        val full = LiquidGlassBlur.levels(blendRadius, singleLevel = false)
        assertEquals(1, full.low)
        assertEquals(2, full.high)
        assertTrue(full.mix > 0f && full.mix < 1f)

        val collapsed = LiquidGlassBlur.levels(blendRadius, singleLevel = true)
        assertEquals(LiquidGlassBlur.Levels(full.high, full.high, 0f), collapsed)

        val steadyRadius = 12f // sigma = 5.4, single-level band (level 1)
        assertFalse(LiquidGlassBlur.isDualLevel(steadyRadius))
        assertEquals(
            LiquidGlassBlur.levels(steadyRadius, singleLevel = false),
            LiquidGlassBlur.levels(steadyRadius, singleLevel = true),
        )
    }

    private fun held(): DropletMotion = DropletMotion().apply {
        setSpan(300f)
        press()
        settle(this)
    }

    private fun settle(motion: DropletMotion) {
        repeat(180) {
            if (!motion.advance(1f / 60f)) return
        }
        throw AssertionError("A resting gesture must stop requesting frames")
    }
}
