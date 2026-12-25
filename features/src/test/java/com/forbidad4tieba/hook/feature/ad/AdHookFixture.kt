package com.forbidad4tieba.hook.feature.ad

import com.forbidad4tieba.hook.core.OwnedHookSet
import com.forbidad4tieba.hook.testing.FakeHookApi
import com.forbidad4tieba.hook.testing.withHookRuntime
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Proxy
import org.junit.Assert.assertTrue

internal fun withAdRuntime(owner: Any, test: (FakeHookApi) -> Unit) = withHookRuntime { api ->
    try {
        test(api)
    } finally {
        releaseAdHooks(owner)
    }
}

internal fun releaseAdHooks(owner: Any) {
    val installed = owner.javaClass.getDeclaredField("installedMethods\$delegate")
        .apply { isAccessible = true }.get(null) as Lazy<*>
    assertTrue((installed.value as OwnedHookSet<*, *>).rollback().isEmpty())
}

internal fun XposedInterface.Hooker.call(args: List<Any?>?, host: () -> Any?): Any? = intercept(
    Proxy.newProxyInstance(javaClass.classLoader, arrayOf(XposedInterface.Chain::class.java)) { _, method, _ ->
        when (method.name) {
            "getArgs" -> checkNotNull(args) { "Disabled callback read host arguments" }
            "proceed" -> host()
            else -> error("Unexpected callback work: ${method.name}")
        }
    } as XposedInterface.Chain,
)
