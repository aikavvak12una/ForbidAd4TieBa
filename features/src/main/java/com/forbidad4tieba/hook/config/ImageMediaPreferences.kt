package com.forbidad4tieba.hook.config

import android.content.SharedPreferences
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.ui.UiText

object ImageMediaPreferences {
    const val KEY_ENABLE_IMAGE_MEDIA = "enable_image_media"
    const val KEY_DEFAULT_ORIGINAL_IMAGE = "enable_default_original_image"
    const val KEY_PREFER_HIGH_QUALITY_IMAGE = "prefer_high_quality_image"
    const val KEY_PREFER_ORIGINAL_UPLOAD = "prefer_original_upload"
    const val KEY_SAFE_UPLOAD_STRIP_METADATA = "safe_upload_strip_metadata"

    internal val ENABLE_IMAGE_MEDIA = BooleanPreference(
        KEY_ENABLE_IMAGE_MEDIA,
        false,
        PreferenceUse.SWITCH,
        HookFeatureKey.IMAGE_MEDIA,
        SwitchPresentation(UiText.Settings.IMAGE_MEDIA_LABEL, UiText.Settings.IMAGE_MEDIA_DESC),
    )
    internal val DEFAULT_ORIGINAL_IMAGE = BooleanPreference(
        KEY_DEFAULT_ORIGINAL_IMAGE,
        false,
        PreferenceUse.SWITCH,
        HookFeatureKey.DEFAULT_ORIGINAL_IMAGE,
        SwitchPresentation(UiText.Settings.DEFAULT_ORIGINAL_IMAGE_LABEL, UiText.Settings.DEFAULT_ORIGINAL_IMAGE_DESC),
    )
    internal val PREFER_HIGH_QUALITY_IMAGE = BooleanPreference(
        KEY_PREFER_HIGH_QUALITY_IMAGE,
        false,
        PreferenceUse.SWITCH,
        HookFeatureKey.PREFER_HIGH_QUALITY_IMAGE,
        SwitchPresentation(UiText.Settings.PREFER_HIGH_QUALITY_IMAGE_LABEL, UiText.Settings.PREFER_HIGH_QUALITY_IMAGE_DESC),
    )
    internal val PREFER_ORIGINAL_UPLOAD = BooleanPreference(
        KEY_PREFER_ORIGINAL_UPLOAD,
        false,
        PreferenceUse.SWITCH,
        HookFeatureKey.PREFER_ORIGINAL_UPLOAD,
        SwitchPresentation(UiText.Settings.PREFER_ORIGINAL_UPLOAD_LABEL, UiText.Settings.PREFER_ORIGINAL_UPLOAD_DESC),
    )
    internal val SAFE_UPLOAD_STRIP_METADATA = BooleanPreference(
        KEY_SAFE_UPLOAD_STRIP_METADATA,
        false,
        PreferenceUse.SWITCH,
        HookFeatureKey.SAFE_UPLOAD_STRIP_METADATA,
        SwitchPresentation(UiText.Settings.SAFE_UPLOAD_STRIP_METADATA_LABEL, UiText.Settings.SAFE_UPLOAD_STRIP_METADATA_DESC),
    )

    internal val preferences: List<Preference<*>> = listOf(
        ENABLE_IMAGE_MEDIA,
        DEFAULT_ORIGINAL_IMAGE,
        PREFER_HIGH_QUALITY_IMAGE,
        PREFER_ORIGINAL_UPLOAD,
        SAFE_UPLOAD_STRIP_METADATA,
    )

    internal fun isMasterConfigured(prefs: SettingsValues): Boolean {
        if (prefs.contains(KEY_ENABLE_IMAGE_MEDIA)) {
            return ENABLE_IMAGE_MEDIA.read(prefs)
        }
        return DEFAULT_ORIGINAL_IMAGE.read(prefs)
    }

    internal fun prepareRestore(replacement: MutableMap<String, Any?>, stored: Map<String, *>) {
        if (replacement[KEY_DEFAULT_ORIGINAL_IMAGE] != true || KEY_ENABLE_IMAGE_MEDIA in replacement) return
        // The legacy switch stood alone. A partial modern restore must not wake unrelated saved choices.
        for (choice in preferences) {
            if (choice === ENABLE_IMAGE_MEDIA || choice === DEFAULT_ORIGINAL_IMAGE) continue
            if (choice.key in replacement || stored[choice.key] == true) return
        }
        replacement[KEY_ENABLE_IMAGE_MEDIA] = true
    }

    fun ensureInitialized(prefs: SharedPreferences) {
        if (prefs.contains(KEY_ENABLE_IMAGE_MEDIA)) return
        prefs.edit()
            .putBoolean(KEY_ENABLE_IMAGE_MEDIA, DEFAULT_ORIGINAL_IMAGE.read(prefs.readOnlyValues()))
            .apply()
    }
}
