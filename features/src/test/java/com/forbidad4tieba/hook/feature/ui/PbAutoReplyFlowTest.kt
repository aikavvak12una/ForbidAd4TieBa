package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.core.OwnedHookSet
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.model.PbAutoReplyFlowTargets
import com.forbidad4tieba.hook.testing.FakeHookApi
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

class PbAutoReplyFlowTest {
    @Test fun failedUnhookDoesNotStopOtherCleanupAndOldCallbacksStayInert() = withFlow { api, flow ->
        flow.install()
        val failed = targets.transientPost
        api.failUnhook += failed
        assertEquals(1, flow.close().size)
        assertEquals(setOf(failed), api.callbacks.keys)
        api.snapshots.forEach(::assertInert)
        val oldCallbacks = api.snapshots.toList()
        assertThrows(IllegalStateException::class.java) { flow.install() }
        assertEquals(setOf(failed), api.callbacks.keys)
        api.failUnhook.clear()
        flow.close()
        assertTrue(api.callbacks.isEmpty())
        flow.install()
        assertEquals(setOf(targets.send, targets.setWriteData, targets.upload, targets.callback, targets.transientPost), api.callbacks.keys)
        oldCallbacks.forEach(::assertInert)
    }

    @Test fun installedFlowPreservesNativeSendUploadAndUnownedCallbacks() = withFlow { api, flow ->
        flow.install()
        for (method in listOf(targets.send, targets.setWriteData, targets.upload, targets.callback, targets.transientPost)) {
            var proceeds = 0
            val chain = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(XposedInterface.Chain::class.java)) { _, called, _ ->
                when (called.name) {
                    "getArgs" -> listOf(false, null, null, Any())
                    "proceed" -> { proceeds++; "native" }
                    else -> error("Unexpected call ${called.name}")
                }
            } as XposedInterface.Chain
            assertEquals("native", api.callbacks.getValue(method).intercept(chain))
            assertEquals(1, proceeds)
        }
    }

    @Test fun failedInstallationRetainsOnlyTheUnreleasedHandleAndCanRetry() = withFlow { api, flow ->
        api.failInstall += targets.upload
        api.failUnhook += targets.setWriteData
        assertThrows(IllegalStateException::class.java) { flow.install() }
        assertEquals(setOf(targets.setWriteData), api.callbacks.keys)
        api.snapshots.forEach(::assertInert)
        api.failInstall.clear()
        api.failUnhook.clear()
        flow.install()
        assertEquals(setOf(targets.send, targets.setWriteData, targets.upload, targets.callback, targets.transientPost), api.callbacks.keys)
    }

    private fun assertInert(callback: XposedInterface.Hooker) {
        var proceeds = 0
        val chain = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(XposedInterface.Chain::class.java)) { _, method, _ ->
            when (method.name) {
                "proceed" -> { proceeds++; "native" }
                else -> error("Inactive flow accessed ${method.name}")
            }
        } as XposedInterface.Chain
        assertEquals("native", callback.intercept(chain))
        assertEquals(1, proceeds)
    }

    private fun withFlow(test: (FakeHookApi, PbAutoReplyFlow) -> Unit) {
        val module = XposedCompat::class.java.getDeclaredField("module").apply { isAccessible = true }
        val previous = module.get(null)
        val api = FakeHookApi(allowLog = true)
        val flow = PbAutoReplyFlow(targets)
        try {
            XposedCompat.attachModule(object : XposedModule() {}.apply { attachFramework(api.value) {} })
            test(api, flow)
        } finally {
            api.failInstall.clear(); api.failUnhook.clear()
            try { flow.close() } finally {
                val hooks = RuntimeHooks::class.java.getDeclaredField("hooks").apply { isAccessible = true }.get(null) as OwnedHookSet<*, *>
                try { assertTrue(hooks.rollback().isEmpty()) } finally { module.set(null, previous) }
            }
        }
    }

    class Host {
        @JvmField var model: Any? = null
        @JvmField var write: Any? = null
        fun send() = Unit
        fun setWriteData() = Unit
        fun upload() = Unit
        fun callback() = Unit
        fun transientPost() = Unit
        fun getType() = 1
        fun getFloor(): Any? = null
        fun getSubPostId(): Any? = null
        fun getErrorCode() = 0
    }

    private companion object {
        private val host = Host::class.java
        private fun method(name: String) = host.getMethod(name)
        val targets = PbAutoReplyFlowTargets(method("send"), host.getField("model"), host.getField("write"),
            method("upload"), method("callback"), method("transientPost"), method("getType"),
            method("getFloor"), method("getSubPostId"), method("setWriteData"), method("getErrorCode"))
    }
}
