package com.forbidad4tieba.hook.config

import com.forbidad4tieba.hook.config.AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED
import android.content.Context
import android.content.SharedPreferences

object RemoteEnvironmentState {
    private const val KEY_REMOTE_RESTRICTED_FEATURES_LOCK_ACTIVE = "remote_restricted_features_lock_active"

    @Volatile internal var restrictedFeatureUnlockBlockedByRemote: Boolean = false

    internal fun initialize(context: Context, localPrefs: SharedPreferences) {
        restrictedFeatureUnlockBlockedByRemote = REMOTE_RESTRICTED_FEATURES_LOCK_ACTIVE.read(ConfigManager.getModuleStatePrefs(context))
        if (restrictedFeatureUnlockBlockedByRemote && AccountPreferences.RESTRICTED_FEATURES_UNLOCKED.read(localPrefs)) {
            localPrefs.edit().putBoolean(KEY_RESTRICTED_FEATURES_UNLOCKED, false).apply()
        }
    }

    fun isRestrictedFeaturesUnlocked(context: Context): Boolean {
        return AccountPreferences.RESTRICTED_FEATURES_UNLOCKED.read(ConfigManager.getPrefs(context)) &&
            !isRestrictedFeatureUnlockBlocked(context)
    }

    fun setRestrictedFeaturesUnlocked(context: Context, unlocked: Boolean) {
        val p = ConfigManager.getPrefs(context)
        val finalUnlocked = unlocked && !isRestrictedFeatureUnlockBlocked(context)
        p.edit()
            .putBoolean(KEY_RESTRICTED_FEATURES_UNLOCKED, finalUnlocked)
            .apply()
    }

    fun isRestrictedFeatureUnlockBlocked(context: Context): Boolean {
        if (restrictedFeatureUnlockBlockedByRemote) return true
        return REMOTE_RESTRICTED_FEATURES_LOCK_ACTIVE.read(ConfigManager.getModuleStatePrefs(context))
    }

    fun applyRemoteEnvironmentControls(
        context: Context,
        lockHiddenFeatures: Boolean,
    ) {
        val appCtx = context.applicationContext ?: context
        ConfigManager.getModuleStatePrefs(appCtx).edit()
            .putBoolean(KEY_REMOTE_RESTRICTED_FEATURES_LOCK_ACTIVE, lockHiddenFeatures)
            .apply()

        val p = ConfigManager.getPrefs(appCtx)
        restrictedFeatureUnlockBlockedByRemote = lockHiddenFeatures
        if (lockHiddenFeatures && AccountPreferences.RESTRICTED_FEATURES_UNLOCKED.read(p)) {
            p.edit().putBoolean(KEY_RESTRICTED_FEATURES_UNLOCKED, false).apply()
        }
        ConfigManager.refreshRuntimeSettings(appCtx)
    }

    internal val REMOTE_RESTRICTED_FEATURES_LOCK_ACTIVE = BooleanPreference(
        KEY_REMOTE_RESTRICTED_FEATURES_LOCK_ACTIVE, false, PreferenceUse.MODULE_STATE, null,
    )

    internal val preferences: List<Preference<*>> = listOf(
        REMOTE_RESTRICTED_FEATURES_LOCK_ACTIVE,
    )

}
