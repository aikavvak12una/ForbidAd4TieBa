package com.forbidad4tieba.hook.config

import com.forbidad4tieba.hook.config.ConfigManager.ScanFeatureAvailabilityState

internal class HostCapabilities(states: Map<String, ScanFeatureAvailabilityState>) {
    private val states = states.toMap()

    fun isAvailable(key: String): Boolean = when (availabilityOf(states, key)) {
        ScanFeatureAvailabilityState.AVAILABLE, ScanFeatureAvailabilityState.PARTIAL -> true
        ScanFeatureAvailabilityState.UNKNOWN, ScanFeatureAvailabilityState.DISABLED -> false
    }

    companion object {
        fun availabilityOf(states: Map<String, ScanFeatureAvailabilityState>, key: String): ScanFeatureAvailabilityState {
            if (FeatureFailureStore.isUnavailable(key)) return ScanFeatureAvailabilityState.DISABLED
            val feature = SettingsCatalog.capabilityFor(key)
                ?: return ScanFeatureAvailabilityState.AVAILABLE
            if (FeatureFailureStore.isUnavailable(feature)) return ScanFeatureAvailabilityState.DISABLED
            return states[feature] ?: ScanFeatureAvailabilityState.UNKNOWN
        }
    }
}
