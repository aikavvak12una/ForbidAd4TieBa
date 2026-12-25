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
    fun glassGradesSrgbAfterSaturation() {
        // The shader is AGSL source. Check the order of its stages independently of tuning constants.
        val body = LiquidGlassShaders.COLOR_CONTROLS.substringAfter("half4 applyColor(").substringBefore("half4 main(")
        val encoded = body.indexOf("encodeSrgb(")
        assertTrue(encoded >= 0 && body.indexOf("in_saturation") in 0 until encoded)
        assertTrue(body.indexOf("in_colorScale") > encoded)
        assertTrue(body.indexOf("in_colorBias") > encoded)
    }

    @Test
    fun glassUsesTheSameBlurRegardlessOfStandaloneSwitchAndNeverRegradesTheDroplet() {
        val glass = LiquidGlassStyle.params(620, 128, 2f, false, config.copy(blurEnabled = false))
        assertEquals(glass, LiquidGlassStyle.params(620, 128, 2f, false, config))
        val blurOnly = LiquidGlassStyle.params(620, 128, 2f, false, config.copy(liquidGlassEnabled = false))
        assertTrue(blurOnly.blurRadius > 0f)
        assertTrue(glass.blurRadius > blurOnly.blurRadius)
        assertEquals(0f, blurOnly.refractionAmount, 0f)
        assertEquals(0f, blurOnly.highlightAlpha, 0f)
        val droplet = LiquidGlassStyle.params(120, 96, 2f, false, config, droplet = true, press = 1f)
        assertEquals(1f, droplet.saturation, 0f)
        assertEquals(1f, droplet.colorScale, 0f)
        assertEquals(0f, droplet.colorBias, 0f)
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
            assertEquals(0f, bar.dispersion, 0f)
            assertEquals(0f, reply.dispersion, 0f)
            assertTrue(bar.rim.intensity > 0f && bar.rim.intensity < 1f)
            assertEquals(0f, bar.rim.specular, 0f)
            assertTrue(droplet.highlightAlpha * droplet.rim.specular > 0f)
            val half = LiquidGlassStyle.params(120, 96, 2f, bar.night, config, droplet = true, press = 0.5f)
            assertEquals(0.5f, half.highlightAlpha, 0f)
            assertEquals(1f, droplet.highlightAlpha, 0f)
        }
    }

    @Test
    fun dropletRefractsOnlyTheRimAndLeavesTheUnderlyingBarMaterialAlone() {
        for (night in listOf(false, true)) {
            fun lens(progress: Float) = LiquidGlassStyle.params(210, 154, 2.75f, night, config, droplet = true, press = progress)
            val full = lens(1f)
            val half = lens(0.5f)
            val rest = lens(0f)
            assertEquals(0f, rest.edgeWidth, 0f)
            assertEquals(0f, rest.refractionAmount, 0f)
            assertEquals(full.edgeWidth * 0.5f, half.edgeWidth, 0f)
            assertEquals(full.refractionAmount * 0.5f, half.refractionAmount, 0f)
            assertTrue(full.dispersion > 0f && full.refractionAmount > full.edgeWidth)
            assertEquals(0f, full.edgeShading, 0f)
            assertEquals(0f, full.blurRadius, 0f)
            assertEquals(0f, full.glowProgress, 0f)
            val bar = LiquidGlassStyle.params(900, 176, 2.75f, night, config, press = 1f)
            assertTrue(bar.edgeShading > 0f && bar.glowProgress > 0f)
        }
    }

    @Test
    fun shorterSplitBarsScaleOnlyTheRimWithinTheHomeStrokeLimit() {
        fun reply(height: Int) = LiquidGlassStyle.params(
            620, height, 2f, false, config, inputWidth = 394, actionsLeft = 410,
        )
        val single = LiquidGlassStyle.params(620, 104, 2f, false, config)
        val split = reply(104)
        val smallest = reply(72)
        assertEquals(single.density, single.rimDensity, 0f)
        assertTrue(split.rimDensity < single.rimDensity)
        assertTrue(smallest.rimDensity > 0f && smallest.rimDensity < split.rimDensity)
        assertEquals(smallest.rimDensity, reply(88).rimDensity, 0f)
        assertEquals(single.rimDensity, reply(160).rimDensity, 0f)
        assertEquals(single.blurRadius, split.blurRadius, 0f)
        assertEquals(single.edgeWidth, split.edgeWidth, 0f)
        assertEquals(single.refractionAmount, split.refractionAmount, 0f)
    }

    @Test
    fun clearGlassSeparatesFixedEdgeFalloffFromSizeLimitedDisplacement() {
        val home = LiquidGlassStyle.params(620, 128, 2f, night = false, config = config)
        val reply = LiquidGlassStyle.params(620, 88, 2f, night = false, config = config)
        val large = LiquidGlassStyle.params(620, 240, 2f, night = false, config = config)

        assertTrue(home.edgeWidth > 0f)
        assertEquals(home.edgeWidth, reply.edgeWidth, 0f)
        assertEquals(home.edgeWidth, large.edgeWidth, 0f)
        assertTrue(large.refractionAmount > 0f && large.refractionAmount < 240f / 2)
        assertEquals(minOf(large.refractionAmount, 128f / 2), home.refractionAmount, 0f)
        assertEquals(minOf(large.refractionAmount, 88f / 2), reply.refractionAmount, 0f)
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
        assertEquals(5, BottomTabLiquidGlassConfig.DEFAULT.surfaceAlphaPercent)
        assertEquals(defaultAlpha, LiquidGlassStyle.surfaceTint(night = false, translucent = true) ushr 24)
        assertEquals(defaultAlpha, LiquidGlassStyle.surfaceTint(night = true, translucent = true) ushr 24)

        val transparent = config.copy(surfaceAlphaPercent = 0)
        val lightClear = LiquidGlassStyle.params(620, 112, 2f, night = false, config = transparent)
        val darkClear = LiquidGlassStyle.params(620, 112, 2f, night = true, config = transparent)
        assertEquals(0, lightClear.tint ushr 24)
        assertEquals(LiquidGlassStyle.LIGHT_SURFACE_RGB, lightClear.tint and 0xFFFFFF)
        assertEquals(0, darkClear.tint ushr 24)
        assertEquals(LiquidGlassStyle.DARK_SURFACE_RGB, darkClear.tint and 0xFFFFFF)
        assertEquals(0f, lightClear.colorBias, 0f)
        assertEquals(0f, darkClear.colorBias, 0f)

        val defaultLight = LiquidGlassStyle.params(620, 112, 2f, night = false, config = config)
        val defaultDark = LiquidGlassStyle.params(620, 112, 2f, night = true, config = config)
        assertEquals(0, defaultLight.tint ushr 24)
        assertEquals(0, defaultDark.tint ushr 24)
        // Saved 40% settings retain their grade. The new default lies 1/8 of the way from clear.
        val saved = config.copy(surfaceAlphaPercent = 40)
        val savedLight = LiquidGlassStyle.params(620, 112, 2f, night = false, config = saved)
        val savedDark = LiquidGlassStyle.params(620, 112, 2f, night = true, config = saved)
        assertEquals(248f, 243f * savedLight.colorScale + 255f * savedLight.colorBias, 0.5f)
        assertEquals(112f, 255f * savedLight.colorBias, 0.5f)
        assertEquals(34f, 255f * savedDark.colorBias, 0.5f)
        assertEquals(218f, 255f * (savedDark.colorScale + savedDark.colorBias), 0.5f)
        assertEquals(savedLight.colorBias / 8f, defaultLight.colorBias, 0.0001f)
        assertEquals(savedDark.colorBias / 8f, defaultDark.colorBias, 0.0001f)

        // 100% slider reaches the former 75% ceiling, keeping 25% glass translucency.
        val maxOverlay = config.copy(surfaceAlphaPercent = 100)
        val maxLight = LiquidGlassStyle.params(620, 112, 2f, night = false, config = maxOverlay)
        val maxDark = LiquidGlassStyle.params(620, 112, 2f, night = true, config = maxOverlay)
        assertEquals(0.1996f, maxLight.colorScale, 0.0005f)
        assertEquals(0.7996f, maxLight.colorBias, 0.0005f)
        val light = Triple(lightClear, defaultLight, maxLight)
        val dark = Triple(darkClear, defaultDark, maxDark)
        for ((clear, normal, max) in listOf(light, dark)) {
            // More tint reduces contrast without hiding the backdrop in either theme.
            assertTrue(clear.colorScale > normal.colorScale && normal.colorScale > max.colorScale)
            assertTrue(max.colorScale + max.colorBias <= 1f)
            assertTrue(max.colorScale > 0f)
            assertTrue(normal.colorBias > 0f && normal.colorBias <= max.colorBias)
            assertEquals(0, max.tint ushr 24)
        }
        assertTrue(maxLight.colorBias > maxDark.colorBias)

        val blurOnlyMid = config.copy(liquidGlassEnabled = false, surfaceAlphaPercent = 40)
        assertEquals(77, LiquidGlassStyle.params(620, 112, 2f, night = false, config = blurOnlyMid).tint ushr 24)
        assertEquals(77, LiquidGlassStyle.params(620, 112, 2f, night = true, config = blurOnlyMid).tint ushr 24)
        val blurOnlyMax = maxOverlay.copy(liquidGlassEnabled = false)
        assertEquals(191, LiquidGlassStyle.params(620, 112, 2f, night = false, config = blurOnlyMax).tint ushr 24)
        assertEquals(191, LiquidGlassStyle.params(620, 112, 2f, night = true, config = blurOnlyMax).tint ushr 24)

        val disabled = transparent.copy(blurEnabled = false, liquidGlassEnabled = false)
        assertEquals(255, LiquidGlassStyle.params(620, 112, 2f, night = false, config = disabled).tint ushr 24)
        assertEquals(255, LiquidGlassStyle.params(620, 112, 2f, night = true, config = disabled).tint ushr 24)

        val dropletResting = LiquidGlassStyle.params(620, 112, 2f, night = false, config = transparent, droplet = true, press = 0f)
        assertEquals(LiquidGlassStyle.selectionTint(night = false, progress = 0f), dropletResting.tint)
        assertEquals(0f, dropletResting.edgeShading, 0f)

        val hiddenTabBackdrop = LiquidGlassStyle.params(620, 112, 2f, night = false, config = transparent, drawHighlight = false)
        assertEquals(0f, hiddenTabBackdrop.edgeShading, 0f)
        assertEquals(0f, hiddenTabBackdrop.highlightAlpha, 0f)
    }

    @Test
    fun artworkZoomMovesContinuouslyBetweenTabsAndReturnsToNativeScale() {
        fun scale(distance: Float, press: Float = 1f) = LiquidGlassStyle.artworkScale(distance, press, 1f)
        assertEquals(1f, scale(0f, 0f), 0f)
        assertEquals(1.2f, scale(0f), 0.0001f)
        assertEquals(1f, scale(1f), 0f)
        for (step in 0..100) {
            val d = step / 100f
            assertEquals(scale(d), scale(-d), 0.0001f)
            assertEquals(2.2f, scale(d) + scale(1f - d), 0.0001f)
            assertTrue(scale(d) >= scale(d + 0.01f))
            assertTrue(scale(d) - scale(d + 0.01f) < 0.004f)
        }
        assertEquals(1.2f, 1.05f * LiquidGlassStyle.artworkScale(0f, 1f, 1.05f), 0.0001f)
        assertEquals(1f, LiquidGlassStyle.artworkScale(0f, 0f, 1.05f), 0f)
    }

    @Test
    fun releasingTheLensGraduallyRevealsNativeArtworkUnderTheRestingTint() {
        for (night in listOf(false, true)) {
            fun lens(press: Float) = LiquidGlassStyle.params(160, 112, 2f, night, config, droplet = true, press = press)
            val motion = held()
            var alpha = lens(motion.lensProgress).backdropAlpha
            assertEquals(1f, alpha, 0f)
            motion.release()
            repeat(60) {
                motion.advance(1f / 60f)
                val next = lens(motion.lensProgress).backdropAlpha
                assertTrue(next in 0f..alpha)
                if (next == 0f) assertTrue(alpha < 1f / 255f)
                alpha = next
            }
            val resting = lens(motion.lensProgress)
            assertEquals(0f, resting.backdropAlpha, 0f)
            assertEquals(LiquidGlassStyle.selectionTint(night, 0f), resting.tint)
            assertEquals(1f, LiquidGlassStyle.params(620, 112, 2f, night, config, press = 0f).backdropAlpha, 0f)
        }
    }

    @Test
    fun tapTransitionTriggersArrivalGlowWhichDecaysToRest() {
        val motion = DropletMotion(effectsEnabled = true)
        motion.setColumnWidth(100f)
        motion.moveTo(300f)
        motion.press()
        motion.release()
        var litInFlight = false
        var sawArrivalGlow = false
        repeat(180) {
            motion.advance(1f / 60f)
            if (motion.x < 250f && motion.glowProgress > 0f) litInFlight = true
            if (motion.x >= 295f && motion.glowProgress > 0.1f) sawArrivalGlow = true
        }
        assertTrue("The glow must build before arrival", litInFlight)
        assertTrue("Expected brief arrival glow after droplet lands on destination tab", sawArrivalGlow)
        assertEquals(0f, motion.glowProgress, 0f)
        assertEquals(0f, motion.pressProgress, 0f)
        assertFalse(motion.isAnimating)
    }

    @Test
    fun dragDeformsTheLensWithSignedVelocityAndRelaxesWhenHeld() {
        val left = held()
        val right = held()
        val expanded = 1.36f
        assertEquals(expanded, left.scaleX, 0.0001f)
        assertEquals(expanded, left.scaleY, 0.0001f)
        for (distance in listOf(280f, -200f, 0f)) {
            val movingRight = distance > right.targetX
            right.dragTo(distance, distance - right.targetX)
            left.dragTo(-distance, -distance - left.targetX)
            repeat(6) {
                left.advance(1f / 90f)
                right.advance(1f / 90f)
                assertEquals(-left.x, right.x, 0.001f)
                for (motion in listOf(left, right)) {
                    assertTrue(motion.scaleX in (expanded * 0.89f - 0.0001f)..(expanded * 1.165f + 0.0001f))
                    assertTrue(motion.scaleY in (expanded * 0.868f - 0.0001f)..(expanded * 1.132f + 0.0001f))
                }
            }
            val forward = if (movingRight) right else left
            val reverse = if (movingRight) left else right
            assertTrue(forward.scaleX > expanded && forward.scaleY < expanded)
            assertTrue(reverse.scaleX < expanded && reverse.scaleY > expanded)
        }
        for (motion in listOf(left, right)) {
            settle(motion)
            assertEquals(expanded, motion.scaleX, 0f)
            assertEquals(expanded, motion.scaleY, 0f)
        }
    }

    @Test
    fun fullSpeedDragRetains66PercentOfTheOriginalDeformationAfterLimiting() {
        for (direction in listOf(-1f, 1f)) {
            val motion = held()
            val base = motion.scaleX
            motion.dragTo(direction * 300f, direction * 300f)
            motion.advance(1f / 60f)
            val oldX = base / (1f - direction * 0.2f)
            val oldY = base * (1f - direction * 0.2f)
            assertEquals((oldX - base) * 0.66f, motion.scaleX - base, 0.0001f)
            assertEquals((oldY - base) * 0.66f, motion.scaleY - base, 0.0001f)
        }
    }

    @Test
    fun lensLandsOnItsOwnSpringWithoutDelayingTheBarOrClosingMidDrag() {
        val motion = held()
        motion.setColumnWidth(100f, tabCount = 4)
        motion.dragTo(300f, 300f)
        motion.advance(0.05f)
        assertTrue(motion.x > 290f)
        assertTrue(motion.lensX in 130f..150f)
        motion.touchUp()
        motion.release()
        motion.advance(0.04f)
        assertTrue(motion.pressProgress < 1f)
        assertEquals(1f, motion.lensProgress, 0f)
        settle(motion)
        assertEquals(300f, motion.lensX, 0f)
        assertEquals(0f, motion.lensProgress, 0f)
        assertEquals(1f, motion.scaleX, 0f)
        assertEquals(1f, motion.scaleY, 0f)
    }

    @Test
    fun dragTracksFasterThanATapAndOnlyTheTapOvershoots() {
        val drag = held()
        val tap = held()
        drag.dragTo(100f, 100f)
        tap.moveTo(100f)
        tap.release()
        // Direct manipulation: within two 90Hz frames (~22ms), drag already covers >70% of the step.
        repeat(2) {
            drag.advance(1f / 90f)
            tap.advance(1f / 90f)
        }
        assertTrue("Expected crisp drag tracking, got ${drag.x}", drag.x > 70f && tap.x < 20f)
        repeat(5) {
            drag.advance(0.025f)
            tap.advance(0.025f)
        }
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
    fun heldDragPreservesBarTensionUntilReleaseWithoutRequestingIdleFrames() {
        val motion = held()
        motion.setColumnWidth(100f)
        motion.dragTo(180f, 180f)
        settle(motion)
        assertFalse(motion.isAnimating)
        assertTrue("Bar pull tension should hold while finger stays down", motion.accumulatedDrag > 150f)

        // Reversing direction responds immediately instead of chewing through unbounded debt.
        motion.dragTo(120f, -60f)
        settle(motion)
        assertTrue(motion.accumulatedDrag in 100f..140f)

        motion.touchUp()
        motion.release()
        settle(motion)
        assertEquals(0f, motion.accumulatedDrag, 0f)
        assertFalse(motion.isAnimating)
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
    fun releasingAPreviewMidFlightContinuesSlidingToTheTappedTab() {
        val motion = DropletMotion()
        motion.setColumnWidth(100f)
        motion.snapTo(100f)
        motion.previewAt(300f)
        assertEquals(100f, motion.x, 0f)
        assertEquals(300f, motion.targetX, 0f)
        motion.advance(0.05f)
        val beforeRelease = motion.x
        assertTrue(beforeRelease > 100f && beforeRelease < 300f)
        assertTrue(motion.pressProgress > 0f)
        motion.touchUp()
        motion.release()
        assertEquals(beforeRelease, motion.x, 0f)
        motion.advance(0.02f)
        assertTrue(motion.x > beforeRelease && motion.x < 300f)
        settle(motion)
        assertEquals(300f, motion.x, 0f)
        assertEquals(0f, motion.pressProgress, 0f)
    }

    @Test
    fun slowPageSwitchCannotConsumeTheWholeSlideInOneFrame() {
        val motion = DropletMotion()
        motion.setColumnWidth(100f)
        motion.previewAt(100f)
        motion.advance(0.03f)
        val beforeSwitch = motion.x
        motion.touchUp()
        motion.release()
        motion.advance(0.32f)
        assertTrue(motion.x > beforeSwitch && motion.x < 100f)
        assertTrue(motion.pressProgress > 0f)
        settle(motion)
        assertEquals(100f, motion.x, 0f)
        assertEquals(0f, motion.pressProgress, 0f)
    }

    @Test
    fun stationaryReleaseStillHasIntermediateFramesAfterAStall() {
        val motion = held()
        motion.touchUp()
        motion.release()
        motion.advance(0.32f)
        assertTrue(motion.pressProgress > 0f && motion.pressProgress < 1f)
        settle(motion)
        assertEquals(0f, motion.pressProgress, 0f)
        assertEquals(1f, motion.scaleX, 0f)
        assertEquals(1f, motion.scaleY, 0f)
    }

    @Test
    fun systemAnimationScaleStillControlsTravelAfterAStall() {
        val fast = DropletMotion().apply { previewAt(100f) }
        val slow = DropletMotion().apply { previewAt(100f) }
        fast.advance(0.32f, durationScale = 0.5f)
        slow.advance(0.32f, durationScale = 2f)
        assertTrue(fast.x > slow.x && slow.x > 0f)
        assertFalse(slow.advance(0.01f, durationScale = 0f))
        assertEquals(100f, slow.x, 0f)
        assertEquals(0f, slow.pressProgress, 0f)
    }

    @Test
    fun heldPreviewSettlesAndCancellationClearsTheNextTransition() {
        val motion = DropletMotion()
        motion.setColumnWidth(100f)
        motion.previewAt(300f)
        settle(motion)
        assertEquals(300f, motion.x, 0f)
        assertEquals(1f, motion.pressProgress, 0f)
        motion.previewAt(0f)
        motion.advance(0.01f)
        assertTrue(motion.x > 0f && motion.x < 300f)
        motion.snapTo(100f)
        assertFalse(motion.isAnimating)
        assertEquals(100f, motion.x, 0f)
        assertEquals(0f, motion.pressProgress, 0f)
        assertEquals(0f, motion.glowProgress, 0f)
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
        assertEquals(0f, motion.lensX, 0f)
        assertEquals(0f, motion.lensProgress, 0f)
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
            assertEquals(0f, motion.lensProgress, 0f)
            assertEquals(motion.x, motion.lensX, 0f)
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
    fun halfResolutionAfterRasterizationKeepsTheDefaultBlurSpreadInPagePixels() {
        val material = LiquidGlassStyle.params(858, 176, 2.75f, false, BottomTabLiquidGlassConfig.DEFAULT)
        val kernel = LiquidGlassBlur.kernel(material.blurRadius, 1, bilinearHalf = true)
        assertEquals(1f, 2f * kernel.weights.sum(), 0.0001f)
        // Each bilinear tap distributes its weight over the two adjacent texels.
        var variance = 0.25f
        for (i in kernel.weights.indices) {
            val offset = kernel.offsets[i]
            val fraction = offset - offset.toInt()
            val secondMoment = offset * offset + fraction * (1f - fraction)
            variance += 2f * kernel.weights[i] * secondMoment * 4f
        }
        val sigma = material.blurRadius * 0.45f
        assertEquals(sigma * sigma, variance, 0.1f)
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
        val padding = LiquidGlassStyle.filterPadding(droplet, 1)
        assertTrue(padding >= droplet.refractionAmount * (1f + droplet.dispersion))
        val partial = LiquidGlassStyle.params(160, 140, 2.75f, false, config, droplet = true, press = 0.5f)
        assertEquals(padding, LiquidGlassStyle.filterPadding(partial, 1))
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
