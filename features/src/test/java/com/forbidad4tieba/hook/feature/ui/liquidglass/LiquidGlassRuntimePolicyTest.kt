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
    fun clearGlassUsesSaltWhitePointOrderAndCurve() {
        val colorShader = LiquidGlassShaders.COLOR_CONTROLS
        val saturation = colorShader.indexOf("encodeSrgb(mix(float3(lum), lin, chromaScale))")
        val whitePoint = colorShader.indexOf("c = mix(c, float3(1.0), in_brightness);")
        val contrast = colorShader.indexOf("(c - 0.5) * in_contrast")
        assertTrue(saturation >= 0 && saturation < whitePoint && whitePoint < contrast)
        assertTrue(LiquidGlassShaders.LENS.contains("return exp(-t / 0.225) * cutoff * cutoff;"))
    }

    @Test
    fun glassUsesTheSameBlurRegardlessOfStandaloneSwitchAndNeverRegradesTheDroplet() {
        val glass = LiquidGlassStyle.params(620, 128, 2f, false, config.copy(blurEnabled = false))
        assertEquals(glass, LiquidGlassStyle.params(620, 128, 2f, false, config))
        val blurOnly = LiquidGlassStyle.params(620, 128, 2f, false, config.copy(liquidGlassEnabled = false))
        assertEquals(glass.blurRadius, blurOnly.blurRadius, 0f)
        assertEquals(0f, blurOnly.refractionAmount, 0f)
        assertEquals(0f, blurOnly.highlightAlpha, 0f)
        val droplet = LiquidGlassStyle.params(120, 96, 2f, false, config, droplet = true, press = 1f)
        assertEquals(1f, droplet.saturation, 0f)
        assertEquals(1f, droplet.contrast, 0f)
        assertEquals(0f, droplet.whitePoint, 0f)
    }

    @Test
    fun bothBarRimsStayTranslucentAndOnlyThePressedDropletUsesSpecularLight() {
        val light = LiquidGlassStyle.params(620, 128, 2f, false, config)
        val dark = LiquidGlassStyle.params(620, 128, 2f, true, config)
        assertTrue(dark.rim.intensity < light.rim.intensity)
        for (bar in listOf(light, dark)) {
            val reply = LiquidGlassStyle.params(620, 88, 2f, bar.night, config, inputWidth = 394, actionsLeft = 410)
            val droplet = LiquidGlassStyle.params(120, 96, 2f, bar.night, config, droplet = true, press = 1f)
            assertEquals(bar.rim, reply.rim)
            assertTrue(bar.rim.intensity > 0f && bar.rim.intensity < 1f)
            assertEquals(0f, bar.rim.specular, 0f)
            assertTrue(droplet.highlightAlpha * droplet.rim.specular > 0f)
        }
    }

    @Test
    fun clearGlassSeparatesFixedEdgeFalloffFromSizeLimitedDisplacement() {
        val home = LiquidGlassStyle.params(620, 128, 2f, night = false, config = config)
        val reply = LiquidGlassStyle.params(620, 88, 2f, night = false, config = config)
        val large = LiquidGlassStyle.params(620, 240, 2f, night = false, config = config)

        assertEquals(56f, home.edgeWidth, 0.001f)
        assertEquals(home.edgeWidth, reply.edgeWidth, 0f)
        assertEquals(64f, home.refractionAmount, 0f)
        assertEquals(44f, reply.refractionAmount, 0f)
        assertEquals(95.2f, large.refractionAmount, 0.001f)
        assertTrue(LiquidGlassStyle.CLEAR_HEIGHT_FRACTION * 2f <= 0.75f)
    }

    @Test
    fun splitCapsulesLimitInwardSamplingToTheirOwnRadius() {
        val split = LiquidGlassStyle.params(500, 100, 2f, false, config, inputWidth = 400, actionsLeft = 420)
        val input = LiquidGlassStyle.params(400, 100, 2f, false, config)
        val actions = LiquidGlassStyle.params(80, 100, 2f, false, config)
        assertEquals(input.refractionAmount, split.refractionAmount, 0f)
        assertEquals(actions.refractionAmount, split.actionsRefractionAmount, 0f)
        assertTrue(split.refractionAmount > split.actionsRefractionAmount)

        val reversed = LiquidGlassStyle.params(500, 100, 2f, false, config, inputWidth = 80, actionsLeft = 100)
        assertEquals(split.refractionAmount, reversed.actionsRefractionAmount, 0f)
        assertEquals(split.actionsRefractionAmount, reversed.refractionAmount, 0f)
    }

    @Test
    fun singleSurfaceAlphaControlsBothLightAndDarkTranslucentOverlays() {
        val defaultAlpha = LiquidGlassStyle.surfaceAlpha(BottomTabLiquidGlassConfig.DEFAULT.surfaceAlphaPercent)
        assertEquals(defaultAlpha, LiquidGlassStyle.surfaceTint(night = false, translucent = true) ushr 24)
        assertEquals(defaultAlpha, LiquidGlassStyle.surfaceTint(night = true, translucent = true) ushr 24)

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
        motion.setColumnWidth(100f)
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
    fun dragStretchIsSymmetricAndBoundedEvenOnFastReversals() {
        val left = held()
        val right = held()
        val restingWidth = left.scaleX
        val restingHeight = left.scaleY
        assertTrue(restingHeight > restingWidth && restingWidth > 1f)
        var stretched = false
        for (distance in listOf(280f, -200f, 0f)) {
            right.dragTo(distance, distance - right.targetX)
            left.dragTo(-distance, -distance - left.targetX)
            repeat(6) {
                left.advance(1f / 90f)
                right.advance(1f / 90f)
                assertEquals(-left.x, right.x, 0.001f)
                assertEquals(left.scaleX, right.scaleX, 0.0001f)
                assertEquals(left.scaleY, right.scaleY, 0.0001f)
                assertTrue(right.scaleX in restingWidth..(restingWidth * 1.10f))
                if (right.scaleX > restingWidth && right.scaleY < restingHeight) stretched = true
            }
        }
        assertTrue(stretched)
        settle(right)
        assertEquals(restingWidth, right.scaleX, 0f)
        assertEquals(restingHeight, right.scaleY, 0f)
    }

    @Test
    fun dragTracksFasterThanATapAndOnlyTheTapOvershoots() {
        val drag = held()
        val tap = held()
        drag.dragTo(100f, 100f)
        tap.moveTo(100f)
        tap.release()
        drag.advance(0.125f)
        tap.advance(0.125f)
        assertTrue(drag.x >= 95f && tap.x < 95f)
        var peak = tap.x
        repeat(40) {
            drag.advance(0.01f)
            tap.advance(0.01f)
            assertTrue(drag.x <= 100f)
            peak = maxOf(peak, tap.x)
        }
        assertTrue(peak > 100f && peak < 101f)
        settle(tap)
        assertEquals(100f, tap.x, 0f)
    }

    @Test
    fun switchingFromDragToLandingKeepsExistingMomentum() {
        val motion = held()
        motion.dragTo(100f, 100f)
        motion.advance(0.035f)
        val current = motion.x
        motion.moveTo(0f)
        motion.release()
        assertEquals(current, motion.x, 0f)
        motion.advance(0.001f)
        assertTrue(motion.x > current)
        settle(motion)
        assertEquals(0f, motion.x, 0f)
    }

    @Test
    fun landingWindowScalesWithOneColumnAndDoesNotCloseEarly() {
        for (width in listOf(80f, 240f)) {
            val motion = held()
            motion.setColumnWidth(width)
            motion.moveTo(width * 0.08f)
            motion.release()
            motion.advance(0.01f)
            assertEquals(1f, motion.pressProgress, 0f)
            motion.moveTo(width * 0.05f)
            motion.advance(0.01f)
            assertTrue(motion.pressProgress < 1f)
        }
    }

    @Test
    fun stationaryPreviewFadesThePreviousPillAndCancellationClearsBoth() {
        val motion = DropletMotion()
        motion.setColumnWidth(100f)
        motion.snapTo(100f)
        motion.previewAt(300f)
        assertEquals(300f, motion.x, 0f)
        assertEquals(100f, motion.outgoingX, 0f)
        motion.advance(0.07f)
        assertTrue(motion.outgoingAlpha > 0f && motion.outgoingAlpha < 1f)
        assertTrue(motion.pressProgress > 0f)
        settle(motion)
        assertEquals(0f, motion.outgoingAlpha, 0f)
        assertEquals(1f, motion.pressProgress, 0f)
        motion.previewAt(0f)
        motion.advance(0.01f)
        motion.snapTo(100f)
        assertFalse(motion.isAnimating)
        assertEquals(0f, motion.outgoingAlpha, 0f)
        assertEquals(0f, motion.pressProgress, 0f)
    }

    @Test
    fun selectionMotionConvergesAndCancellationClearsItsDebt() {
        val motion = held()
        val heldWidth = motion.scaleX
        motion.moveTo(300f)
        motion.advance(0.04f)
        val beforeReversal = motion.x
        motion.moveTo(0f)
        assertEquals(beforeReversal, motion.x, 0f)
        settle(motion)
        assertEquals(0f, motion.x, 0f)
        assertEquals(heldWidth, motion.scaleX, 0f)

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
        motion.setColumnWidth(100f)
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
    fun blurTransitionsKeepAdjacentKernelsNormalizedWithoutChangingSamplingPhase() {
        for (radius in listOf(5f, 21f)) {
            val levels = LiquidGlassBlur.levels(radius)
            assertEquals(levels.low + 1, levels.high)
            assertTrue(levels.mix > 0f && levels.mix < 1f)
            val material = LiquidGlassStyle.params(858, 176, 2.75f, false, config).copy(blurRadius = radius)
            for (level in levels.low..levels.high) {
                val kernel = LiquidGlassBlur.kernel(radius, level)
                assertEquals(1f, 2f * kernel.weights.sum(), 0.0001f)
                val scale = 1 shl level
                val padding = LiquidGlassStyle.filterPadding(material, scale, kernel)
                assertEquals(0, padding % scale)
                assertTrue(padding >= (kernel.offsets.last() + 2f) * scale)
                assertTrue(LiquidGlassStyle.margin(material) >= padding)
            }
        }
    }

    @Test
    fun filterBandTracksActualKernelWithoutMovingTheSamplingGrid() {
        val material = LiquidGlassStyle.params(948, 143, 2.75f, false, config)
        val short = LiquidGlassBlur.kernel(material.blurRadius, 1)
        val long = LiquidGlassBlur.kernel(16f, 1)
        val padding = LiquidGlassStyle.filterPadding(material, 2, short)
        assertTrue(padding < LiquidGlassStyle.filterPadding(material.copy(blurRadius = 16f), 2, long))
        assertTrue(padding >= 2f * (short.offsets.last() + 3f) + 3f * LiquidGlassBlur.PREFILTER_RADIUS)
        assertEquals(0, (LiquidGlassStyle.filterPadding(material, 2) - padding) % 2)
    }

    @Test
    fun typicalGlassFiltersOnlyTheBlurBandAndRetainsDragCoverage() {
        val material = LiquidGlassStyle.params(858, 176, 2.75f, false, config)
        assertEquals(LiquidGlassBlur.Levels(1, 1, 0f), LiquidGlassBlur.levels(material.blurRadius))
        assertTrue(LiquidGlassStyle.filterPadding(material, 2) < LiquidGlassStyle.margin(material))
        assertTrue(LiquidGlassStyle.margin(material) >= material.refractionAmount)
        val droplet = LiquidGlassStyle.params(160, 140, 2.75f, false, config, droplet = true, press = 1f)
        assertTrue(LiquidGlassStyle.filterPadding(droplet, 1) >= droplet.refractionAmount * (1f + 0.75f * droplet.dispersion))
    }

    private fun held(): DropletMotion = DropletMotion().apply {
        setColumnWidth(100f)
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
