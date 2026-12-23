package com.forbidad4tieba.hook.config

import android.content.SharedPreferences
import com.forbidad4tieba.hook.config.ConfigManager.ScanFeatureAvailabilityState
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageMediaPreferencesTest {
    @Test
    fun defaultsAreAllDisabled() {
        val snapshot = EffectiveSettingsPolicy.derive(
            UserSettings(emptyMap<String, Any>()),
            allAvailable(),
            RemoteSettingsPolicy(false),
        ).snapshot
        assertFalse(snapshot.isImageMediaEnabled)
        assertFalse(snapshot.isDefaultOriginalImageEnabled)
        assertFalse(snapshot.isPreferHighQualityImageEnabled)
        assertFalse(snapshot.isPreferOriginalUploadEnabled)
        assertFalse(snapshot.isSafeUploadStripMetadataEnabled)
    }

    @Test
    fun masterSwitchGatesAllFourChildrenAndSafeUploadWorksIndependentlyOfPreferOriginalUpload() {
        val gatedOff = EffectiveSettingsPolicy.derive(
            UserSettings(
                mapOf(
                    ImageMediaPreferences.KEY_ENABLE_IMAGE_MEDIA to false,
                    ImageMediaPreferences.KEY_DEFAULT_ORIGINAL_IMAGE to true,
                    ImageMediaPreferences.KEY_PREFER_HIGH_QUALITY_IMAGE to true,
                    ImageMediaPreferences.KEY_PREFER_ORIGINAL_UPLOAD to true,
                    ImageMediaPreferences.KEY_SAFE_UPLOAD_STRIP_METADATA to true,
                ),
            ),
            allAvailable(),
            RemoteSettingsPolicy(false),
        ).snapshot
        assertFalse(gatedOff.isImageMediaEnabled)
        assertFalse(gatedOff.isDefaultOriginalImageEnabled)
        assertFalse(gatedOff.isPreferHighQualityImageEnabled)
        assertFalse(gatedOff.isPreferOriginalUploadEnabled)
        assertFalse(gatedOff.isSafeUploadStripMetadataEnabled)

        val safeOnly = EffectiveSettingsPolicy.derive(
            UserSettings(
                mapOf(
                    ImageMediaPreferences.KEY_ENABLE_IMAGE_MEDIA to true,
                    ImageMediaPreferences.KEY_PREFER_ORIGINAL_UPLOAD to false,
                    ImageMediaPreferences.KEY_SAFE_UPLOAD_STRIP_METADATA to true,
                ),
            ),
            allAvailable(),
            RemoteSettingsPolicy(false),
        ).snapshot
        assertTrue(safeOnly.isImageMediaEnabled)
        assertFalse(safeOnly.isPreferOriginalUploadEnabled)
        assertTrue(safeOnly.isSafeUploadStripMetadataEnabled)
    }

    @Test
    fun unavailableSafetyNeverSilentlyTurnsRequestedProtectionIntoOriginalOnly() {
        val settings = mapOf(
            ImageMediaPreferences.KEY_ENABLE_IMAGE_MEDIA to true,
            ImageMediaPreferences.KEY_PREFER_ORIGINAL_UPLOAD to true,
        )
        fun derive(safe: Boolean, state: ScanFeatureAvailabilityState) = EffectiveSettingsPolicy.derive(
            UserSettings(settings + (ImageMediaPreferences.KEY_SAFE_UPLOAD_STRIP_METADATA to safe)),
            HostCapabilities(HookFeatureKey.orderedKeys.associateWith {
                if (it == HookFeatureKey.SAFE_UPLOAD_STRIP_METADATA) state else ScanFeatureAvailabilityState.AVAILABLE
            }),
            RemoteSettingsPolicy(false),
        ).snapshot
        val unavailable = derive(true, ScanFeatureAvailabilityState.DISABLED)
        assertFalse(unavailable.isSafeUploadStripMetadataEnabled)
        assertFalse(unavailable.isPreferOriginalUploadEnabled)
        assertTrue(derive(false, ScanFeatureAvailabilityState.DISABLED).isPreferOriginalUploadEnabled)
        val optionalLimitMissing = derive(true, ScanFeatureAvailabilityState.PARTIAL)
        assertTrue(optionalLimitMissing.isSafeUploadStripMetadataEnabled)
        assertTrue(optionalLimitMissing.isPreferOriginalUploadEnabled)
    }

    @Test
    fun legacyDefaultOriginalImageMigratesMasterSwitchOnUpgrade() {
        val legacyValues = linkedMapOf<String, Any>(
            ImageMediaPreferences.KEY_DEFAULT_ORIGINAL_IMAGE to true,
        )
        val store = InMemorySharedPreferences(legacyValues)
        assertTrue(ImageMediaPreferences.isMasterConfigured(store.readOnlyValues()))

        ImageMediaPreferences.ensureInitialized(store)
        assertEquals(true, legacyValues[ImageMediaPreferences.KEY_ENABLE_IMAGE_MEDIA])

        val snapshot = EffectiveSettingsPolicy.derive(
            UserSettings(legacyValues),
            allAvailable(),
            RemoteSettingsPolicy(false),
        ).snapshot
        assertTrue(snapshot.isImageMediaEnabled)
        assertTrue(snapshot.isDefaultOriginalImageEnabled)
    }

    private fun allAvailable(): HostCapabilities {
        return HostCapabilities(
            HookFeatureKey.orderedKeys.associateWith { ScanFeatureAvailabilityState.AVAILABLE },
        )
    }

    private class InMemorySharedPreferences(private val values: MutableMap<String, Any>) : SharedPreferences {
        override fun getAll(): MutableMap<String, *> = values
        override fun getString(key: String?, defValue: String?): String? = values[key] as? String ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = values[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = values[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = values.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = linkedMapOf<String, Any?>()
            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, value: MutableSet<String>?) = apply { if (key != null) pending[key] = value }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) pending[key] = null }
            override fun clear() = apply { values.clear() }
            override fun apply() { commit() }
            override fun commit(): Boolean {
                pending.forEach { (key, value) ->
                    if (value == null) values.remove(key) else values[key] = value
                }
                return true
            }
        }
    }
}
