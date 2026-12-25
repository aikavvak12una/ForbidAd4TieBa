package com.forbidad4tieba.hook.config

import android.content.Context
import android.content.SharedPreferences

/**
 * Persists first-install disclaimer acknowledgement in user settings.
 *
 * Fresh installs (`storedVersion < minSupportedVersion`) explicitly record `false` atomically with
 * `user_settings_version_code`, while existing users upgrading from an older version without this
 * key are seeded to `true` so the warning only appears on first installation.
 */
object FirstInstallWarningState {
    const val KEY_FIRST_INSTALL_WARNING_ACKNOWLEDGED = "first_install_warning_acknowledged"

    internal val FIRST_INSTALL_WARNING_ACKNOWLEDGED = BooleanPreference(
        KEY_FIRST_INSTALL_WARNING_ACKNOWLEDGED,
        false,
        PreferenceUse.LOCAL_CONFIRMATION,
        null,
    )

    internal val preferences: List<Preference<*>> = listOf(
        FIRST_INSTALL_WARNING_ACKNOWLEDGED,
    )

    internal fun markFreshInstallPending(editor: SharedPreferences.Editor) {
        editor.putBoolean(KEY_FIRST_INSTALL_WARNING_ACKNOWLEDGED, false)
    }

    internal fun needsExistingUserSeed(prefs: SharedPreferences): Boolean {
        return !prefs.contains(KEY_FIRST_INSTALL_WARNING_ACKNOWLEDGED)
    }

    internal fun seedExistingUserAcknowledged(editor: SharedPreferences.Editor) {
        editor.putBoolean(KEY_FIRST_INSTALL_WARNING_ACKNOWLEDGED, true)
    }

    fun isAcknowledged(context: Context): Boolean {
        return FIRST_INSTALL_WARNING_ACKNOWLEDGED.read(ConfigManager.getPrefs(context))
    }

    fun isPending(context: Context): Boolean = !isAcknowledged(context)

    fun markAcknowledged(context: Context): Boolean {
        val appCtx = context.applicationContext ?: context
        val prefs = ConfigManager.getPrefs(appCtx)
        val saved = prefs.edit().putBoolean(KEY_FIRST_INSTALL_WARNING_ACKNOWLEDGED, true).commit()
        // SharedPreferences publishes to memory even if the disk write fails.
        if (!saved) prefs.edit().putBoolean(KEY_FIRST_INSTALL_WARNING_ACKNOWLEDGED, false).apply()
        return saved
    }
}
