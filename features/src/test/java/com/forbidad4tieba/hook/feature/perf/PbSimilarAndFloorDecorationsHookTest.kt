package com.forbidad4tieba.hook.feature.perf

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Paint
import android.view.View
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
import org.junit.Assert.assertThrows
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
    fun onlyPostPageBindingsOverrideSharedDecorationMethods() = withRuntime { api ->
        val type = Fixture::class.java
        val dispatch = type.getDeclaredMethod("dispatchAvatar", View::class.java)
        val pendant = type.getDeclaredMethod("getPendantData")
        val bubble = type.getDeclaredMethod("getBubbleV2")
        val floor = type.getDeclaredMethod("applyBubble", Any::class.java, View::class.java, Boolean::class.javaPrimitiveType)
        val live = type.getDeclaredMethod("handleLive", Boolean::class.javaPrimitiveType)
        val skin = type.getDeclaredMethod("setData", Any::class.java, Any::class.java, Any::class.java)
        val head = type.getDeclaredMethod("initHead", Context::class.java)
        val targets = PbFloorDecorationsTargets(pendantDispatch = dispatch to pendant, liveRingLottie = live,
            customHeadInit = head, themeBubbleV2 = bubble, commentFloorBubble = floor, threadSkin = skin,
            pbActivityClasses = listOf(PostContext::class.java))
        var enabled = true
        PbFloorDecorationsHook.install(api.value, targets, viewContext = { (it as TestView).owner }) { enabled }
        val post = TestView(WrappedContext(PostContext()))
        val other = TestView(WrappedContext())
        fun read(method: java.lang.reflect.Method) = api.callbacks.getValue(method).call { "original" }
        fun bind(view: View, show: Boolean, body: (Boolean) -> Any?) =
            api.callbacks.getValue(floor).call(view, arrayOf("data", view, show)) { body(it?.get(2) as? Boolean ?: show) }

        assertEquals("original", read(bubble))
        assertEquals("original", read(pendant))
        for (view in listOf(other, post)) {
            val inPost = view === post
            api.callbacks.getValue(head).call(view, arrayOf(view.owner)) {
                view.layer = View.LAYER_TYPE_SOFTWARE
            }
            assertEquals(if (inPost) View.LAYER_TYPE_NONE else View.LAYER_TYPE_SOFTWARE, view.layer)
            api.callbacks.getValue(live).call(view, arrayOf(true)) { assertEquals(!inPost, it?.get(0) ?: true) }
            api.callbacks.getValue(skin).call(view, arrayOf("ctx", "skin", null)) {
                if (inPost) assertNull(requireNotNull(it)[1]) else assertNull(it)
            }
            api.callbacks.getValue(dispatch).call(args = arrayOf(view)) {
                assertEquals(if (inPost) null else "original", read(pendant))
            }
            bind(view, true) { flag ->
                assertEquals(!inPost, flag)
                assertEquals(if (inPost) null else "original", read(bubble))
            }
        }
        assertThrows(IllegalStateException::class.java) {
            bind(post, false) {
                assertNull(read(bubble))
                bind(other, true) { assertEquals("original", read(bubble)) }
                assertNull(read(bubble))
                error("binding failed")
            }
        }
        assertEquals("original", read(bubble))
        assertEquals("original", read(pendant))
        enabled = false
        bind(post, true) { flag -> assertTrue(flag); assertEquals("original", read(bubble)) }
        api.callbacks.getValue(live).call(post, arrayOf(true)) { assertNull(it) }
        api.callbacks.getValue(skin).call(post, arrayOf("ctx", "skin", null)) { assertNull(it) }
    }

    private open class WrappedContext(private val parent: Context? = null) : ContextWrapper(null) {
        override fun getBaseContext(): Context? = parent
    }
    private class PostContext : WrappedContext()
    private class TestView(val owner: Context) : View(null) {
        var layer = View.LAYER_TYPE_NONE
        override fun getLayerType(): Int = layer
        override fun setLayerType(layerType: Int, paint: Paint?) { layer = layerType }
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
        fun dispatchAvatar(head: View) = Unit
        fun initHead(ctx: Context) = Unit
        fun getPendantData(): Any = "pendant"
        fun handleLive(active: Boolean) = Unit
        fun getBubbleV2(): Any = "bubbleV2"
        fun applyBubble(afx: Any?, view: View?, show: Boolean) = Unit
        fun setData(ctx: Any?, skinInfo: Any?, cb: Any?) = Unit

        companion object {
            @JvmStatic
            fun insertSimilar(data: Any, list: ArrayList<Any>, index: Int, frag: Any): Int = index + 1
        }
    }
}
