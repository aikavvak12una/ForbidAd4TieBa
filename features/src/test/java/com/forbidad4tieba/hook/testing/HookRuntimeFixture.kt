package com.forbidad4tieba.hook.testing

import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.config.SettingsSnapshot
import com.forbidad4tieba.hook.core.OwnedHookSet
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import io.github.libxposed.api.XposedModule
import org.junit.Assert.assertTrue

// Replace just the test snapshot, without triggering publication or advancing the version.
private val snapshotField = ConfigManager::class.java.getDeclaredField("settingsSnapshot").apply { isAccessible = true }
private val moduleField = XposedCompat::class.java.getDeclaredField("module").apply { isAccessible = true }

internal fun setTestSettings(settings: SettingsSnapshot) = snapshotField.set(null, settings)

internal fun releaseRuntimeHooks() {
    val hooks = RuntimeHooks::class.java.getDeclaredField("hooks").apply { isAccessible = true }
        .get(null) as OwnedHookSet<*, *>
    val failures = hooks.rollback()
    assertTrue("Failed to release runtime hooks: $failures", failures.isEmpty())
}

internal fun withHookRuntime(test: (FakeHookApi) -> Unit) {
    val settings = ConfigManager.snapshot()
    val module = XposedCompat.module
    val api = FakeHookApi(allowLog = true)
    try {
        XposedCompat.attachModule(object : XposedModule() {}.apply { attachFramework(api.value) {} })
        test(api)
    } finally {
        try {
            releaseRuntimeHooks()
        } finally {
            moduleField.set(null, module)
            setTestSettings(settings)
        }
    }
}
