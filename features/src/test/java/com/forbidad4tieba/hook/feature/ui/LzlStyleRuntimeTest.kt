package com.forbidad4tieba.hook.feature.ui

import com.baidu.tbadk.abtest.UbsABTestHelper
import com.forbidad4tieba.hook.InstallState
import com.forbidad4tieba.hook.config.LzlStyle
import com.forbidad4tieba.hook.symbol.model.LzlStyleExperiment
import com.forbidad4tieba.hook.symbol.model.LzlStyleTargets
import com.forbidad4tieba.hook.testing.FakeHookApi
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

class LzlStyleRuntimeTest {
    private val targets = LzlStyleTargets(LzlStyleExperiment.entries.associateWith {
        UbsABTestHelper::class.java.getDeclaredMethod(it.methodName)
    })

    @Test fun selectedStyleEnablesOnlyItsExperimentAndDisabledCallbacksPreserveHostResult() {
        var style: LzlStyle? = null
        val api = FakeHookApi()
        val runtime = LzlStyleRuntime(api.value, targets) { style }
        try {
            assertEquals(InstallState.SKIPPED, runtime.install().state)
            assertTrue(api.callbacks.isEmpty())
            style = LzlStyle.NEW
            assertEquals(InstallState.INSTALLED, runtime.install().state)
            for (choice in LzlStyle.entries) {
                style = choice
                targets.methods.forEach { (role, method) ->
                    assertEquals(choice.experiment == role, call(api.callbacks.getValue(method)) {
                        error("Enabled override executed host flag")
                    })
                }
            }
            style = null
            api.callbacks.values.forEach { callback ->
                assertEquals(true, call(callback) { true })
                assertEquals(false, call(callback) { false })
            }
        } finally { runtime.release() }
    }

    @Test fun failedCooperatingInstallationRollsBackAndFailedUnhooksLeaveEveryCallbackInert() {
        val api = FakeHookApi()
        val runtime = LzlStyleRuntime(api.value, targets) { LzlStyle.NEW }
        try {
            api.failInstall += targets.methods.getValue(LzlStyleExperiment.D)
            api.failUnhook += targets.methods.getValue(LzlStyleExperiment.A)
            assertEquals(InstallState.ROLLBACK_FAILED, runtime.install().state)
            assertFalse(runtime.active)
            api.snapshots.forEach { assertEquals("host", call(it) { "host" }) }
            api.failUnhook.clear()
            assertTrue(runtime.release().isEmpty())
            assertEquals(0, runtime.handleCount)
        } finally { api.failUnhook.clear(); runtime.release() }
    }

    private fun call(callback: XposedInterface.Hooker, original: () -> Any?): Any? = callback.intercept(
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(XposedInterface.Chain::class.java)) { _, method, _ ->
            if (method.name == "proceed") original() else error("Flag callback read ${method.name}")
        } as XposedInterface.Chain,
    )
}
