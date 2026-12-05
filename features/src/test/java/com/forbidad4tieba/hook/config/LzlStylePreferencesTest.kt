package com.forbidad4tieba.hook.config

import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.HookInstallContext
import com.forbidad4tieba.hook.feature.ui.DefaultLzlEarliestFeature
import org.junit.Assert.*
import org.junit.Test

class LzlStylePreferencesTest {
    @Test fun earliestSortRequiresTheEnabledOldStyleAndBothCapabilities() {
        val values = mapOf<String, Any?>(LzlStylePreferences.KEY_ENABLED to true,
            LzlStylePreferences.KEY_STYLE to LzlStyle.OLD.storedValue,
            LzlStylePreferences.KEY_DEFAULT_EARLIEST to true)
        fun derive(input: Map<String, Any?>, missing: String? = null) = EffectiveSettingsPolicy.derive(
            UserSettings(input), HostCapabilities(listOf(HookFeatureKey.LZL_STYLE, HookFeatureKey.DEFAULT_LZL_EARLIEST)
                .associateWith { if (it == missing) ConfigManager.ScanFeatureAvailabilityState.DISABLED
                    else ConfigManager.ScanFeatureAvailabilityState.AVAILABLE }), RemoteSettingsPolicy(false),
        ).snapshot
        val enabled = derive(values)
        assertTrue(enabled.isDefaultLzlEarliestEnabled)
        for (input in listOf(values - LzlStylePreferences.KEY_DEFAULT_EARLIEST,
            values + (LzlStylePreferences.KEY_ENABLED to false),
            values + (LzlStylePreferences.KEY_STYLE to LzlStyle.NEW.storedValue),
            values + (LzlStylePreferences.KEY_STYLE to Int.MAX_VALUE))) {
            val disabled = derive(input)
            assertFalse(disabled.isDefaultLzlEarliestEnabled)
            assertTrue(DefaultLzlEarliestFeature.entries(HookInstallContext("com.baidu.tieba", null), disabled).isEmpty())
        }
        for (missing in listOf(HookFeatureKey.LZL_STYLE, HookFeatureKey.DEFAULT_LZL_EARLIEST)) {
            assertFalse(derive(values, missing).isDefaultLzlEarliestEnabled)
        }
        assertTrue(DefaultLzlEarliestFeature.entries(HookInstallContext("com.baidu.tieba:remote", null), enabled).isEmpty())
    }

    @Test fun savedStyleNeedsEnablementAndCompleteCapabilityAndInvalidValuesNormalize() {
        fun derive(values: Map<String, Any?>, available: Boolean = true) = EffectiveSettingsPolicy.derive(
            UserSettings(values), HostCapabilities(mapOf(HookFeatureKey.LZL_STYLE to
                if (available) ConfigManager.ScanFeatureAvailabilityState.AVAILABLE
                else ConfigManager.ScanFeatureAvailabilityState.DISABLED)), RemoteSettingsPolicy(false),
        ).snapshot.lzlStyle
        val enabled = mapOf<String, Any?>(LzlStylePreferences.KEY_ENABLED to true)
        assertNull(derive(emptyMap()))
        assertNull(derive(mapOf(LzlStylePreferences.KEY_STYLE to LzlStyle.OLD.storedValue)))
        assertEquals(LzlStyle.NEW, derive(enabled))
        assertEquals(LzlStyle.OLD, derive(enabled + (LzlStylePreferences.KEY_STYLE to LzlStyle.OLD.storedValue)))
        assertEquals(LzlStyle.NEW, derive(enabled + (LzlStylePreferences.KEY_STYLE to Int.MAX_VALUE)))
        assertNull(derive(enabled, available = false))
    }
}
