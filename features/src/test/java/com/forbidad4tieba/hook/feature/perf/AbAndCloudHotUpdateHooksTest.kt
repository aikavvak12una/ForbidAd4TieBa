package com.forbidad4tieba.hook.feature.perf

import com.forbidad4tieba.hook.config.AccountPreferences
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.config.EffectiveSettingsPolicy
import com.forbidad4tieba.hook.config.HostCapabilities
import com.forbidad4tieba.hook.config.PerformancePreferences
import com.forbidad4tieba.hook.config.RemoteSettingsPolicy
import com.forbidad4tieba.hook.config.UserSettings
import com.forbidad4tieba.hook.core.OwnedHookSet
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.feature.privacy.MsaoaidsecBlockHook
import com.forbidad4tieba.hook.symbol.contract.CloudHotUpdateTargets
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.testing.FakeHookApi
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.io.File
import java.lang.reflect.Proxy
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AbAndCloudHotUpdateHooksTest {
    @Test
    fun abTestOptOverridesConfiguredSidsAndControlSuffixesAndPassesThroughUnknown() = withRuntime { api ->
        val isExistSid = FakeHost::class.java.getDeclaredMethod("isExistSid", String::class.java)
        var enabled = false
        AbTestOptHook.install(api.value, isExistSid) { enabled }
        assertTrue(api.callbacks.isEmpty())

        enabled = true
        AbTestOptHook.install(api.value, isExistSid) { enabled }
        val callback = api.callbacks.getValue(isExistSid)

        var hostCalls = 0
        assertEquals(true, callback.call(args = arrayOf("22_15_home_scroll_opt")) { hostCalls++; false })
        assertEquals(false, callback.call(args = arrayOf("22_15_home_scroll_opt_origin")) { hostCalls++; true })
        assertEquals(false, callback.call(args = arrayOf("22_15_home_scroll_opt_original")) { hostCalls++; true })
        assertEquals(false, callback.call(args = arrayOf("22_15_home_scroll_opt_reverse")) { hostCalls++; true })
        assertEquals(false, callback.call(args = arrayOf("12.81_splash_interact_twist_a")) { hostCalls++; true })
        assertEquals(0, hostCalls)

        // Unmatched SID and null pass through to the host implementation.
        assertEquals(true, callback.call(args = arrayOf("unmatched_host_sid")) { hostCalls++; true })
        assertEquals(false, callback.call(args = arrayOf<Any?>(null)) { hostCalls++; false })
        assertEquals(2, hostCalls)

        // Disabling restores host behavior on the hot path.
        enabled = false
        assertEquals(false, callback.call(args = arrayOf("22_15_home_scroll_opt")) { hostCalls++; false })
        assertEquals(3, hostCalls)
    }

    @Test
    fun cloudHotUpdateBlocksTitanLoadAndRuntimeChannelsOnlyWhenEnabled() = withRuntime { api ->
        val load = FakeHost::class.java.getDeclaredMethod("load")
        val pmsPost = FakeHost::class.java.getDeclaredMethod("pmsPost")
        val h5Fetch = FakeHost::class.java.getDeclaredMethod("h5Fetch")
        var enabled = false

        CloudHotUpdateBlockHook.installTitanLoad(api.value, listOf(load)) { enabled }
        val loadCallback = api.callbacks.getValue(load)
        var loadCalls = 0
        assertEquals(0, loadCallback.call { loadCalls++; 0 })
        assertEquals(1, loadCalls)

        enabled = true
        assertEquals(
            CloudHotUpdateBlockHook.TITAN_LOAD_STATE_ERROR_NOPATCH,
            loadCallback.call { loadCalls++; 0 },
        )
        assertEquals(1, loadCalls)

        val targets = CloudHotUpdateTargets(pmsGetPostData = pmsPost, h5OfflineFetch = h5Fetch)
        CloudHotUpdateBlockHook.installRuntime(api.value, targets) { enabled }
        var pmsCalls = 0
        var h5Calls = 0
        assertNull(api.callbacks.getValue(pmsPost).call { pmsCalls++; "post" })
        assertNull(api.callbacks.getValue(h5Fetch).call { h5Calls++; Unit })
        assertEquals(0, pmsCalls)
        assertEquals(0, h5Calls)

        enabled = false
        assertEquals("post", api.callbacks.getValue(pmsPost).call { pmsCalls++; "post" })
        assertEquals(Unit, api.callbacks.getValue(h5Fetch).call { h5Calls++; Unit })
        assertEquals(1, pmsCalls)
        assertEquals(1, h5Calls)
    }

    @Test
    fun cloudHotUpdateCleanerRemovesTitanAndPmsArtifactsIdempotently() {
        val root = Files.createTempDirectory("tbhook-hotupdate-test").toFile()
        try {
            val dataDir = File(root, "data").apply { mkdirs() }
            val filesDir = File(dataDir, "files").apply { mkdirs() }
            val titanHead = File(dataDir, "titan/head").apply { parentFile!!.mkdirs(); writeText("{}") }
            val titanPatch = File(dataDir, "titan/patches/abc/patch.apk").apply { parentFile!!.mkdirs(); writeText("x") }
            val pmsPkg = File(filesDir, "pms/pkg1/data.zip").apply { parentFile!!.mkdirs(); writeText("y") }
            val unrelated = File(filesDir, "offlinepackage/keep.txt").apply { parentFile!!.mkdirs(); writeText("z") }

            val firstRemoved = CloudHotUpdateCleaner.cleanDirectories(dataDir, filesDir)
            assertEquals(3, firstRemoved)
            assertFalse(titanHead.exists())
            assertFalse(titanPatch.exists())
            assertFalse(pmsPkg.exists())
            assertTrue(unrelated.exists())

            assertEquals(0, CloudHotUpdateCleaner.cleanDirectories(dataDir, filesDir))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun msaoaidsecBlockInterceptsTargetLibraryOnly() = withRuntime { api ->
        val loadLibrary = FakeHost::class.java.getDeclaredMethod(
            "loadLibrary0",
            ClassLoader::class.java,
            Class::class.java,
            String::class.java,
        )
        val load = FakeHost::class.java.getDeclaredMethod("load0", Class::class.java, String::class.java)

        MsaoaidsecBlockHook.installMethods(api.value, listOf(loadLibrary to 2), listOf(load to 1))
        val loadLibCb = api.callbacks.getValue(loadLibrary)
        val loadPathCb = api.callbacks.getValue(load)

        var hostCalls = 0
        assertNull(loadLibCb.call(args = arrayOf(null, FakeHost::class.java, "msaoaidsec")) { hostCalls++; "loaded" })
        assertNull(loadLibCb.call(args = arrayOf(null, FakeHost::class.java, "MSAOAIDSEC")) { hostCalls++; "loaded" })
        assertNull(loadPathCb.call(args = arrayOf(FakeHost::class.java, "/data/app/com.baidu.tieba/lib/arm64/libmsaoaidsec.so")) { hostCalls++; "loaded" })
        assertEquals(0, hostCalls)

        assertEquals("loaded", loadLibCb.call(args = arrayOf(null, FakeHost::class.java, "tieba_native")) { hostCalls++; "loaded" })
        assertEquals("loaded", loadPathCb.call(args = arrayOf(FakeHost::class.java, "/data/app/lib/arm64/libother.so")) { hostCalls++; "loaded" })
        assertEquals(2, hostCalls)
    }

    @Test
    fun performancePolicyRespectsDefaultOnForAbOptAndDefaultOffForCloudHotUpdate() {
        val baseValues = mapOf(
            AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED to true,
            PerformancePreferences.KEY_ENABLE_PERFORMANCE_OPTIMIZATION to true,
        )
        val capabilities = HostCapabilities(
            mapOf(
                HookFeatureKey.OPTIMIZE_AB_FLAGS to ConfigManager.ScanFeatureAvailabilityState.AVAILABLE,
                HookFeatureKey.BLOCK_CLOUD_HOT_UPDATE to ConfigManager.ScanFeatureAvailabilityState.PARTIAL,
            ),
        )

        val defaultEval = EffectiveSettingsPolicy.derive(
            UserSettings(baseValues),
            capabilities,
            RemoteSettingsPolicy(restrictedFeaturesLocked = false),
        ).snapshot
        assertTrue(defaultEval.isAbFlagsOptimized)
        assertFalse(defaultEval.isCloudHotUpdateBlocked)

        val toggledEval = EffectiveSettingsPolicy.derive(
            UserSettings(
                baseValues + mapOf(
                    PerformancePreferences.KEY_OPTIMIZE_AB_FLAGS to false,
                    PerformancePreferences.KEY_BLOCK_CLOUD_HOT_UPDATE to true,
                ),
            ),
            capabilities,
            RemoteSettingsPolicy(restrictedFeaturesLocked = false),
        ).snapshot
        assertFalse(toggledEval.isAbFlagsOptimized)
        assertTrue(toggledEval.isCloudHotUpdateBlocked)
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
        args: Array<Any?> = emptyArray(),
        original: () -> Any?,
    ): Any? = intercept(
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(XposedInterface.Chain::class.java)) { _, method, _ ->
            when (method.name) {
                "getArgs" -> args.toList()
                "proceed" -> original()
                else -> error("Unexpected callback work: ${method.name}")
            }
        } as XposedInterface.Chain,
    )

    private class FakeHost {
        fun isExistSid(sid: String?): Boolean = false
        fun load(): Int = 0
        fun pmsPost(): String = "post"
        fun h5Fetch() = Unit
        fun loadLibrary0(cl: ClassLoader?, caller: Class<*>?, name: String) = Unit
        fun load0(caller: Class<*>?, path: String) = Unit
    }
}
