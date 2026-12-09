package com.forbidad4tieba.hook.feature.perf

import com.forbidad4tieba.hook.core.OwnedHookSet
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.feature.ad.PbSimilarRecommendHook
import com.forbidad4tieba.hook.feature.ui.PbFloorDecorationsHook
import com.forbidad4tieba.hook.symbol.contract.PbFloorDecorationsTargets
import com.forbidad4tieba.hook.testing.FakeHookApi
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

@Suppress("UNUSED_PARAMETER")
class PbSimilarAndFloorDecorationsHookTest {
    @Test
    fun similarRecommendHookShortCircuitsWhenEnabledAndProceedsWhenDisabled() = withRuntime { api ->
        val insert = Fixture::class.java.getDeclaredMethod("insertSimilar", Any::class.java, ArrayList::class.java, Int::class.javaPrimitiveType, Any::class.java)
        var enabled = false
        PbSimilarRecommendHook.install(api.value, insert) { enabled }
        assertTrue(api.callbacks.isEmpty())

        enabled = true
        PbSimilarRecommendHook.install(api.value, insert) { enabled }
        assertEquals(setOf(insert), api.callbacks.keys)

        var originalCalls = 0
        val skipped = api.callbacks.getValue(insert).call(args = arrayOf(Any(), ArrayList<Any>(), 7, Any())) {
            originalCalls++
            8
        }
        assertEquals(7, skipped)
        assertEquals(0, originalCalls)

        enabled = false
        val passed = api.callbacks.getValue(insert).call(args = arrayOf(Any(), ArrayList<Any>(), 7, Any())) {
            originalCalls++
            8
        }
        assertEquals(8, passed)
        assertEquals(1, originalCalls)
    }

    @Test
    fun floorDecorationsHookScopesPendantSuppressionAndLiveRingOverride() = withRuntime { api ->
        val dispatch = Fixture::class.java.getDeclaredMethod("dispatchAvatar")
        val getter = Fixture::class.java.getDeclaredMethod("getPendantData")
        val liveRing = Fixture::class.java.getDeclaredMethod("handleLive", Boolean::class.javaPrimitiveType)
        val bubbleV2 = Fixture::class.java.getDeclaredMethod("getBubbleV2")
        val floorBubble = Fixture::class.java.getDeclaredMethod(
            "applyBubble",
            Any::class.java,
            Any::class.java,
            Boolean::class.javaPrimitiveType,
        )
        val threadSkin = Fixture::class.java.getDeclaredMethod(
            "setData",
            Any::class.java,
            Any::class.java,
            Any::class.java,
        )
        val targets = PbFloorDecorationsTargets(
            pendantDispatch = dispatch to getter,
            liveRingLottie = liveRing,
            themeBubbleV2 = bubbleV2,
            commentFloorBubble = floorBubble,
            threadSkin = threadSkin,
        )

        var enabled = true
        PbFloorDecorationsHook.install(api.value, targets) { enabled }
        assertEquals(setOf(dispatch, getter, liveRing, bubbleV2, floorBubble, threadSkin), api.callbacks.keys)

        // Outside dispatch, MetaData.getPendantData() is preserved.
        assertEquals("pendant", api.callbacks.getValue(getter).call { "pendant" })

        // Inside dispatch, MetaData.getPendantData() returns null and restores afterward even on throw.
        var insideResult: Any? = "unset"
        api.callbacks.getValue(dispatch).call {
            insideResult = api.callbacks.getValue(getter).call { "pendant" }
            Unit
        }
        assertNull(insideResult)
        assertEquals("pendant", api.callbacks.getValue(getter).call { "pendant" })

        try {
            api.callbacks.getValue(dispatch).call { throw IllegalStateException("boom") }
        } catch (_: IllegalStateException) {
        }
        assertEquals("pendant", api.callbacks.getValue(getter).call { "pendant" })

        // Live-ring Lottie forces true -> false while enabled, and passes through when disabled.
        var observedArg: Any? = null
        api.callbacks.getValue(liveRing).call(args = arrayOf(true)) { passedArgs ->
            observedArg = passedArgs?.firstOrNull()
            Unit
        }
        assertEquals(false, observedArg)

        // BubbleV2 getter returns null, CommentFloorBubble forces arg[2]=false, ThreadSkin clears arg[1]=null when enabled.
        assertNull(api.callbacks.getValue(bubbleV2).call { "bubbleV2" })

        var observedBubbleFlag: Any? = null
        api.callbacks.getValue(floorBubble).call(args = arrayOf("afx", "bg", true)) { passedArgs ->
            observedBubbleFlag = passedArgs?.getOrNull(2)
            Unit
        }
        assertEquals(false, observedBubbleFlag)

        var observedSkinInfo: Any? = "unset"
        api.callbacks.getValue(threadSkin).call(args = arrayOf("ctx", "skinInfo", "cb")) { passedArgs ->
            observedSkinInfo = passedArgs?.getOrNull(1)
            Unit
        }
        assertNull(observedSkinInfo)

        enabled = false
        observedArg = null
        api.callbacks.getValue(liveRing).call(args = arrayOf(true)) { passedArgs ->
            observedArg = passedArgs?.firstOrNull() ?: true
            Unit
        }
        assertEquals(true, observedArg)
        assertEquals("bubbleV2", api.callbacks.getValue(bubbleV2).call { "bubbleV2" })
        var passedBubbleArgs: Array<Any?>? = arrayOf("sent")
        api.callbacks.getValue(floorBubble).call(args = arrayOf("afx", "bg", true)) { passedArgs ->
            passedBubbleArgs = passedArgs
            Unit
        }
        assertNull(passedBubbleArgs)
        var passedSkinArgs: Array<Any?>? = arrayOf("sent")
        api.callbacks.getValue(threadSkin).call(args = arrayOf("ctx", "skinInfo", "cb")) { passedArgs ->
            passedSkinArgs = passedArgs
            Unit
        }
        assertNull(passedSkinArgs)
    }

    private fun withRuntime(test: (FakeHookApi) -> Unit) {
        val moduleField = XposedCompat::class.java.getDeclaredField("module").apply { isAccessible = true }
        val oldModule = moduleField.get(XposedCompat)
        val api = FakeHookApi(allowLog = true)
        try {
            XposedCompat.attachModule(object : XposedModule() {}.apply { attachFramework(api.value) {} })
            test(api)
        } finally {
            moduleField.set(XposedCompat, oldModule)
            val hooks = RuntimeHooks::class.java.getDeclaredField("hooks")
                .apply { isAccessible = true }.get(null) as OwnedHookSet<*, *>
            assertTrue(hooks.rollback().isEmpty())
        }
    }

    private fun XposedInterface.Hooker.call(
        thisObject: Any? = null,
        args: Array<Any?> = emptyArray(),
        original: (Array<Any?>?) -> Any?,
    ): Any? = intercept(
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(XposedInterface.Chain::class.java)) { _, method, callArgs ->
            when (method.name) {
                "getThisObject" -> thisObject
                "getArgs" -> args.toList()
                "proceed" -> {
                    @Suppress("UNCHECKED_CAST")
                    val overrideArgs = callArgs?.firstOrNull() as? Array<Any?>
                    original(overrideArgs)
                }
                else -> error("Unexpected chain method: ${method.name}")
            }
        } as XposedInterface.Chain,
    )

    class Fixture {
        fun dispatchAvatar() = Unit
        fun getPendantData(): Any = "pendant"
        fun handleLive(active: Boolean) = Unit
        fun getBubbleV2(): Any = "bubbleV2"
        fun applyBubble(afx: Any?, view: Any?, show: Boolean) = Unit
        fun setData(ctx: Any?, skinInfo: Any?, cb: Any?) = Unit

        companion object {
            @JvmStatic
            fun insertSimilar(data: Any, list: ArrayList<Any>, index: Int, frag: Any): Int = index + 1
        }
    }
}
