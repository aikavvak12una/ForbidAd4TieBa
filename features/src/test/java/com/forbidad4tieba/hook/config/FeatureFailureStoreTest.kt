package com.forbidad4tieba.hook.config

import com.forbidad4tieba.hook.FeatureFailureReporter
import com.forbidad4tieba.hook.HookInstallContext
import com.forbidad4tieba.hook.HookInstaller
import com.forbidad4tieba.hook.InstallState
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.feature.ui.RecommendSearchBoxFeature
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.HookFeatureState
import com.forbidad4tieba.hook.symbol.model.HookFeatureStatus
import com.forbidad4tieba.hook.symbol.model.HookSymbols
import com.forbidad4tieba.hook.testing.FakeHookApi
import com.forbidad4tieba.hook.ui.SettingsSwitchSupportResolver
import com.forbidad4tieba.hook.ui.UiText
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Proxy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FeatureFailureStoreTest {
    @Before
    fun setUp() {
        FeatureFailureStore.resetForTest()
    }

    @After
    fun tearDown() {
        FeatureFailureStore.resetForTest()
    }

    @Test
    fun scanFailuresMarkUnavailableDisableCapabilityAndClearBeforeRescan() {
        val statusMap = mapOf(
            HookFeatureKey.BLOCK_AD_FEED to HookFeatureStatus(
                state = HookFeatureState.DISABLED,
                missingCritical = listOf("FeedAdHook.Feed"),
            ),
            HookFeatureKey.BLOCK_AD_POST_PAGE to HookFeatureStatus(
                state = HookFeatureState.PARTIAL,
                missingOptional = listOf("PbAdRequestBlockHook.AdBid.PageBrowser"),
            ),
        )
        val symbols = requireNotNull(HookSymbols.fromJson("""{"scanErrors":["dex scan warning"]}"""))

        FeatureFailureStore.recordScanFailures(
            context = null,
            symbols = symbols,
            featureStatusMap = statusMap,
        )

        assertTrue(FeatureFailureStore.isUnavailable(HookFeatureKey.BLOCK_AD_FEED))
        assertFalse(FeatureFailureStore.isUnavailable(HookFeatureKey.BLOCK_AD_POST_PAGE))
        assertEquals(3, FeatureFailureStore.snapshot().size)

        // HostCapabilities disables the unavailable key without mutating user preferences.
        val user = UserSettings(mapOf(
            AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED to true,
            AdPreferences.KEY_BLOCK_AD to true,
            AdPreferences.KEY_BLOCK_AD_FEED to true,
        ))
        val host = HostCapabilities(mapOf(
            HookFeatureKey.BLOCK_AD to ConfigManager.ScanFeatureAvailabilityState.AVAILABLE,
            HookFeatureKey.BLOCK_AD_FEED to ConfigManager.ScanFeatureAvailabilityState.AVAILABLE,
        ))
        val derived = EffectiveSettingsPolicy.derive(user, host, RemoteSettingsPolicy(false)).snapshot
        assertFalse(derived.isFeedAdBlockEnabled)
        assertTrue(user.getBoolean(AdPreferences.KEY_BLOCK_AD_FEED, false))

        // Clearing before a re-scan restores availability and drops old failures.
        FeatureFailureStore.clear()
        assertFalse(FeatureFailureStore.isUnavailable(HookFeatureKey.BLOCK_AD_FEED))
        assertTrue(FeatureFailureStore.snapshot().isEmpty())
        val restored = EffectiveSettingsPolicy.derive(user, host, RemoteSettingsPolicy(false)).snapshot
        assertTrue(restored.isFeedAdBlockEnabled)
    }

    @Test
    fun runtimeFailureDeduplicatesAndMarksSwitchAndParentWarning() {
        FeatureFailureStore.recordRuntimeFailure(
            source = "runtime",
            owner = "FeedAdHook",
            prefKey = AdPreferences.KEY_BLOCK_AD_FEED,
            message = "NoSuchFieldError: missing",
            showToast = false,
        )
        FeatureFailureStore.recordRuntimeFailure(
            source = "runtime",
            owner = "FeedAdHook",
            prefKey = AdPreferences.KEY_BLOCK_AD_FEED,
            message = "NoSuchFieldError: missing",
            showToast = false,
        )

        assertEquals(1, FeatureFailureStore.snapshot().size)
        val json = FeatureFailureStore.toJsonArray()
        assertEquals(1, json.length())
        assertEquals("runtime", json.getJSONObject(0).getString("source"))
        assertEquals("FeedAdHook", json.getJSONObject(0).getString("owner"))

        val childSupport = SettingsSwitchSupportResolver.resolve(
            prefKey = AdPreferences.KEY_BLOCK_AD_FEED,
            supported = true,
            featureStatusMap = emptyMap(),
        )
        assertFalse(childSupport.supported)
        assertEquals(UiText.Settings.FEATURE_UNAVAILABLE_CURRENT_VERSION, childSupport.statusWarning)

        val parentWarning = SettingsSwitchSupportResolver.resolveParentWarning(
            childPrefKeys = listOf(AdPreferences.KEY_BLOCK_AD_FEED, AdPreferences.KEY_BLOCK_AD_POST_PAGE),
            featureStatusMap = emptyMap(),
        )
        assertEquals(UiText.Settings.PARENT_PARTIAL_UNAVAILABLE, parentWarning)

        FeatureFailureStore.clear()
        val clearedParentWarning = SettingsSwitchSupportResolver.resolveParentWarning(
            childPrefKeys = listOf(AdPreferences.KEY_BLOCK_AD_FEED),
            featureStatusMap = mapOf(
                HookFeatureKey.BLOCK_AD_FEED to HookFeatureStatus(state = HookFeatureState.FULL),
            ),
        )
        assertNull(clearedParentWarning)
    }

    @Test
    fun onlyModuleFailuresDisableTheIndependentToggleThroughTheInstalledCallback() {
        val api = FakeHookApi()
        val feature = RecommendSearchBoxFeature
        val toggle = checkNotNull(feature.toggle)
        val symbols = requireNotNull(HookSymbols.fromJson("""{
            "searchBoxViewClass":"Box", "homeSearchBoxOwnerClass":"Owner",
            "homeSearchBoxInitMethod":"init", "homeSearchBoxGetterMethod":"getBox"
        }"""))
        val planned = feature.entries(
            HookInstallContext("com.baidu.tieba", symbols),
            SettingsSnapshot.bootstrap().copy(simpleToggles = setOf(toggle)),
        ).single()
        val method = String::class.java.getMethod("trim")
        val user = UserSettings(mapOf(toggle.prefKey to true))
        val host = HostCapabilities(mapOf(toggle.capabilityKey to ConfigManager.ScanFeatureAvailabilityState.AVAILABLE))
        fun enabled() = EffectiveSettingsPolicy.derive(user, host, RemoteSettingsPolicy(false)).snapshot[toggle]
        val original = IllegalStateException("host failure")
        val module = IllegalStateException("module failure")
        var failHost = true
        val chain = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(XposedInterface.Chain::class.java)) { _, call, _ ->
            check(call.name == "proceed")
            if (failHost) throw original
            "ok"
        } as XposedInterface.Chain
        val handles = mutableListOf<XposedInterface.HookHandle>()
        val previousInstall = HookInstaller.onInstallFailure
        val previousCallback = RuntimeHooks.onCallbackFailure
        try {
            FeatureFailureReporter.install()
            val entry = planned.copy(install = {
                handles += RuntimeHooks.builder(api.value, method, feature.id, "test").intercept {
                    it.proceed()
                    throw module
                }
                handles += RuntimeHooks.builder(api.value, method, "FeedAdHook", "shared").intercept {
                    assertSame(chain, it)
                    throw module
                }
                null
            })
            val result = HookInstaller.installEntry("test", "test", entry, javaClass.classLoader!!)
            assertEquals(InstallState.INSTALLED, result.outcome.state)
            val callback = api.snapshots.first()
            assertSame(original, assertThrows(IllegalStateException::class.java) { callback.intercept(chain) })
            assertNull(FeatureFailureStore.snapshot().single().prefKey)
            assertSame(module, assertThrows(IllegalStateException::class.java) { api.snapshots.last().intercept(chain) })
            assertTrue(FeatureFailureStore.unavailableKeySnapshot().isEmpty())
            assertTrue(enabled())
            failHost = false
            assertSame(module, assertThrows(IllegalStateException::class.java) { callback.intercept(chain) })
            assertEquals(setOf(toggle.prefKey), FeatureFailureStore.unavailableKeySnapshot())
            assertFalse(enabled())
            assertTrue(user.getBoolean(toggle.prefKey, false))
        } finally {
            RuntimeHooks.onCallbackFailure = previousCallback
            HookInstaller.onInstallFailure = previousInstall
            handles.forEach { it.unhook() }
        }
    }
}
