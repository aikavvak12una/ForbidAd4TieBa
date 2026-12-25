package com.forbidad4tieba.hook.feature.perf

import com.forbidad4tieba.hook.config.SettingsSnapshot
import com.forbidad4tieba.hook.symbol.model.PerformanceAbTarget
import com.forbidad4tieba.hook.testing.setTestSettings
import com.forbidad4tieba.hook.testing.withHookRuntime
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerformanceRuntimeHooksTest {
    @Test
    fun cookieHooksOnlyVerifiedAbAndDisablingRestoresTheHostCallback() = withHookRuntime { api ->
        val cookie = method("cookie")
        val abMethods = mapOf(
            PerformanceAbTarget.COOKIE_REPEATED.methodName to cookie,
            "isPbCommentFunAdABTest" to method("unrelatedAdAb"),
        )
        setEnabled(false)
        CookieSyncDedupHook.hook(abMethods)
        assertTrue(api.callbacks.isEmpty())

        setEnabled(true)
        CookieSyncDedupHook.hook(emptyMap())
        assertTrue(api.callbacks.isEmpty())
        CookieSyncDedupHook.hook(abMethods)
        assertEquals(setOf(cookie), api.callbacks.keys)

        var originalCalls = 0
        assertEquals(true, api.callbacks.getValue(cookie).call { originalCalls++; false })
        assertEquals(0, originalCalls)
        setEnabled(false)
        assertEquals(false, api.callbacks.getValue(cookie).call { originalCalls++; false })
        assertEquals(1, originalCalls)
    }

    @Test
    fun swanPreloadSuppressesTargetWhileEnabledAndProceedsWhenDisabled() = withHookRuntime { api ->
        val execute = method("execute")
        var enabled = false
        SwanPreloadHook.install(api.value, listOf(execute)) { enabled }
        assertTrue(api.callbacks.isEmpty())

        enabled = true
        SwanPreloadHook.install(api.value, listOf(execute)) { enabled }
        assertEquals(setOf(execute), api.callbacks.keys)

        var originalCalls = 0
        assertEquals(null, api.callbacks.getValue(execute).call { originalCalls++; "ran" })
        assertEquals(0, originalCalls)

        enabled = false
        assertEquals("ran", api.callbacks.getValue(execute).call { originalCalls++; "ran" })
        assertEquals(1, originalCalls)
    }

    private fun setEnabled(enabled: Boolean) {
        setTestSettings(SettingsSnapshot.bootstrap().copy(isCookieSyncDedupEnabled = enabled))
    }

    private fun method(name: String): Method = Fixture::class.java.getDeclaredMethod(name)

    private fun XposedInterface.Hooker.call(original: () -> Any?): Any? =
        intercept(Proxy.newProxyInstance(javaClass.classLoader, arrayOf(XposedInterface.Chain::class.java)) { _, method, _ ->
            when (method.name) {
                "proceed" -> original()
                else -> error("Unexpected callback work: ${method.name}")
            }
        } as XposedInterface.Chain)

    class Fixture {
        fun cookie() = false
        fun unrelatedAdAb() = true
        fun execute() = Unit
    }
}
