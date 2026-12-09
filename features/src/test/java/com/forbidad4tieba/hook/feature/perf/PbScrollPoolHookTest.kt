package com.forbidad4tieba.hook.feature.perf

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.forbidad4tieba.hook.core.OwnedHookSet
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.contract.PbFloorPoolApi
import com.forbidad4tieba.hook.symbol.contract.PbScrollPoolTargets
import com.forbidad4tieba.hook.testing.FakeHookApi
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import java.util.WeakHashMap

@Suppress("UNUSED_PARAMETER")
class PbScrollPoolHookTest {
    @Test
    fun textViewNullFixReplacesNullOnlyWhenEnabledAndShortCircuitsWhenDisabled() = withRuntime { api ->
        val setText = TextFixture::class.java.getDeclaredMethod(
            "setText",
            CharSequence::class.java,
            TextView.BufferType::class.java,
        )
        val targets = PbScrollPoolTargets(tbListTextViewSetText = setText)

        var enabled = false
        PbScrollPoolHook.install(api.value, targets) { enabled }
        assertTrue(api.callbacks.isEmpty())

        enabled = true
        PbScrollPoolHook.install(api.value, targets) { enabled }
        assertEquals(setOf(setText), api.callbacks.keys)

        var observedArgs: Array<Any?>? = null
        api.callbacks.getValue(setText).call(args = arrayOf(null, TextView.BufferType.NORMAL)) { passed ->
            observedArgs = passed
            Unit
        }
        assertEquals("", observedArgs?.get(0))
        assertEquals(TextView.BufferType.NORMAL, observedArgs?.get(1))

        var nonNullOverride: Array<Any?>? = arrayOf("sentinel")
        api.callbacks.getValue(setText).call(args = arrayOf("hello", TextView.BufferType.NORMAL)) { passed ->
            nonNullOverride = passed
            Unit
        }
        assertNull(nonNullOverride)

        enabled = false
        var disabledOverride: Array<Any?>? = arrayOf("sentinel")
        api.callbacks.getValue(setText).call(args = arrayOf(null, TextView.BufferType.NORMAL)) { passed ->
            disabledOverride = passed
            Unit
        }
        assertNull(disabledOverride)
    }

    @Test
    fun sharedPoolRetriesLateTemplatesAndOnlyAppliesEachReadyCapOnce() {
        val pool = FakeRecycledPool()
        val templates = mutableMapOf<String, Int>()
        val adapter = FakeTemplateAdapter(templates)
        val rv = FakeRecyclerView(pool, adapter)
        val floor1 = FakeCommentFloorView(rv)
        val floor2 = FakeCommentFloorView(rv)
        val floorPool = PbFloorPoolApi(
            commentFloorCtor = FakeCommentFloorView::class.java.getDeclaredConstructor(
                Context::class.java,
                AttributeSet::class.java,
            ),
            recyclerViewClass = FakeRecyclerView::class.java,
            getRecycledViewPool = FakeRecyclerView::class.java.getMethod("getRecycledViewPool"),
            getAdapter = FakeRecyclerView::class.java.getMethod("getAdapter"),
            setMaxRecycledViews = FakeRecycledPool::class.java.getMethod(
                "setMaxRecycledViews",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            ),
            templateAdapterClass = FakeTemplateAdapter::class.java,
            resolveViewType = FakeTemplateAdapter::class.java.getDeclaredMethod("resolveType", String::class.java),
        )
        val seenPools = WeakHashMap<Any, Int>()

        assertEquals(0, PbScrollPoolHook.applyFloorPoolCaps(floor1, floorPool, seenPools))
        templates["floor_user"] = 10
        assertEquals(1, PbScrollPoolHook.applyFloorPoolCaps(floor2, floorPool, seenPools))
        assertEquals(mapOf(10 to 20), pool.caps)
        pool.caps.clear()
        templates["floor_sub"] = 12
        assertEquals(1, PbScrollPoolHook.applyFloorPoolCaps(floor1, floorPool, seenPools))
        assertEquals(mapOf(12 to 28), pool.caps)
        pool.caps.clear()
        assertEquals(0, PbScrollPoolHook.applyFloorPoolCaps(floor2, floorPool, seenPools))
        assertTrue(pool.caps.isEmpty())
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

    class TextFixture {
        fun setText(text: CharSequence?, type: TextView.BufferType?) = Unit
    }

    class FakeRecycledPool {
        val caps = linkedMapOf<Int, Int>()
        fun setMaxRecycledViews(viewType: Int, max: Int) {
            caps[viewType] = max
        }
    }

    class FakeTemplateAdapter(private val types: Map<String, Int>) {
        fun resolveType(name: String): Int = types[name] ?: -1
    }

    class FakeRecyclerView(
        private val pool: FakeRecycledPool,
        private val adapter: FakeTemplateAdapter,
    ) : View(null) {
        fun getRecycledViewPool(): FakeRecycledPool = pool
        fun getAdapter(): FakeTemplateAdapter = adapter
    }

    class FakeCommentFloorView private constructor(
        private val firstChild: View?,
        context: Context?,
        attrs: AttributeSet?,
    ) : ViewGroup(context, attrs) {
        constructor(context: Context, attrs: AttributeSet?) : this(null, context, attrs)
        constructor(child: View?) : this(child, null, null)

        override fun getChildCount(): Int = if (firstChild != null) 1 else 0
        override fun getChildAt(index: Int): View? = if (index == 0) firstChild else null
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) = Unit
    }
}
