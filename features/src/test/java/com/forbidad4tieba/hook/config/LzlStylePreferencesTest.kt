package com.forbidad4tieba.hook.config

import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import org.junit.Assert.*
import org.junit.Test

class LzlStylePreferencesTest {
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
