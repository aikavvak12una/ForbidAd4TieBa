package com.forbidad4tieba.hook.config

import com.forbidad4tieba.hook.config.RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote
import android.content.Context
import android.content.SharedPreferences
import com.forbidad4tieba.hook.contracts.BuildIdentity
import com.forbidad4tieba.hook.contracts.ModuleDataPaths
import com.forbidad4tieba.hook.symbol.model.HookFeatureState
import com.forbidad4tieba.hook.symbol.model.HookFeatureStatus
import com.forbidad4tieba.hook.contracts.Diagnostics

object ConfigManager {
    enum class ScanFeatureAvailabilityState {
        UNKNOWN,
        AVAILABLE,
        PARTIAL,
        DISABLED,
    }

    const val USER_SETTINGS_PREFS_NAME = ModuleDataPaths.USER_SETTINGS

    const val MODULE_STATE_PREFS_NAME = ModuleDataPaths.MODULE_STATE

    const val SYMBOL_CACHE_PREFS_NAME = ModuleDataPaths.SYMBOL_CACHE

    const val LEGACY_MIXED_PREFS_NAME = ModuleDataPaths.LEGACY_SETTINGS

    const val PREFS_NAME = USER_SETTINGS_PREFS_NAME

    private const val KEY_USER_SETTINGS_VERSION_CODE = "user_settings_version_code"

    @Volatile private var prefs: SharedPreferences? = null

    @Volatile private var appContext: Context? = null

    @Volatile private var scanFeatureAvailability: Map<String, ScanFeatureAvailabilityState> = emptyMap()

    @Volatile private var settingsSnapshot: SettingsSnapshot = SettingsSnapshot.bootstrap()

    @Volatile private var settingsSnapshotVersion: Long = 0L

    @Volatile private var prefsListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    private var cachedUserSettings: UserSettings? = null

    @Synchronized
    internal fun updateRuntimeSettings(update: (SettingsSnapshot) -> SettingsSnapshot) {
        replaceSettingsSnapshot(update(settingsSnapshot))
    }

    fun init(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val appCtx = context.applicationContext ?: context
            val localPrefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            appContext = appCtx
            prefs = localPrefs
            FeatureFailureStore.init(appCtx)
            ensureUserSettingsVersion(localPrefs)
            PerformancePreferences.removeRetiredSettings(localPrefs)
            PerformancePreferences.initializeFloorDecorations(localPrefs)
            CommentFilterPreferences.initializeLevelFilter(localPrefs)
            BottomTabLiquidGlassPreferences.ensureInitialized(localPrefs)
            TabCustomizationPreferences.ensureInitialized(localPrefs)

            RemoteEnvironmentState.initialize(appCtx, localPrefs)
            refreshUserSettingsSnapshot(localPrefs, reloadUserSettings = true)
            ensurePrefsListener(localPrefs)
        }
    }

    internal fun isInitialized(): Boolean = prefs != null

    /**
     * Reads the persisted cloud hot-update block choice before Application.attach completes,
     * so early Titan patch loading in attachBaseContext can honor the user's setting without
     * performing disk I/O inside the hook callback.
     */
    internal fun readEarlyCloudHotUpdateBlockEnabled(context: Context): Boolean = runCatching {
        val localPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val userSettings = UserSettingsReader.read(localPrefs)
        !RemoteEnvironmentState.isRestrictedFeatureUnlockBlocked(context) &&
            AccountPreferences.RESTRICTED_FEATURES_UNLOCKED.read(userSettings) &&
            PerformancePreferences.ENABLE_PERFORMANCE_OPTIMIZATION.read(userSettings) &&
            PerformancePreferences.BLOCK_CLOUD_HOT_UPDATE.read(userSettings)
    }.getOrDefault(false)

    internal fun currentValues(): SettingsValues? = prefs?.readOnlyValues()

    fun snapshot(): SettingsSnapshot = settingsSnapshot

    fun snapshotVersion(): Long = settingsSnapshotVersion

    fun refreshRuntimeSettings(context: Context? = null) {
        if (prefs == null && context != null) init(context)
        synchronized(this) {
            val p = prefs ?: return
            refreshUserSettingsSnapshot(p, reloadUserSettings = true)
        }
    }

    private fun replaceSettingsSnapshot(snapshot: SettingsSnapshot) {
        settingsSnapshot = snapshot
        settingsSnapshotVersion++
    }

    private fun ensurePrefsListener(p: SharedPreferences) {
        if (prefsListener != null) return
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { sharedPrefs, _ ->
            synchronized(this@ConfigManager) {
                if (prefs !== sharedPrefs) return@OnSharedPreferenceChangeListener
                replaceSettingsSnapshot(buildSettingsSnapshot(sharedPrefs, reloadUserSettings = true))
            }
        }
        prefsListener = listener
        p.registerOnSharedPreferenceChangeListener(listener)
    }

    private fun ensureUserSettingsVersion(p: SharedPreferences) {
        val currentVersion = BuildIdentity.current.versionCode
        val minSupportedVersion = BuildIdentity.current.minSupportedSettingsVersionCode
            .coerceAtMost(currentVersion)
        val storedVersion = p.getInt(KEY_USER_SETTINGS_VERSION_CODE, 0)

        if (storedVersion < minSupportedVersion) {
            val editor = p.edit()
                .clear()
                .putInt(KEY_USER_SETTINGS_VERSION_CODE, currentVersion)
            FirstInstallWarningState.markFreshInstallPending(editor)
            editor.apply()
            Diagnostics.log(
                "[ConfigManager] user settings reset: " +
                    "storedVersion=$storedVersion, minSupportedVersion=$minSupportedVersion, " +
                    "currentVersion=$currentVersion"
            )
            return
        }

        val needsVersionUpdate = storedVersion != currentVersion
        val needsFirstInstallSeed = FirstInstallWarningState.needsExistingUserSeed(p)
        if (needsVersionUpdate || needsFirstInstallSeed) {
            val editor = p.edit()
            if (needsVersionUpdate) {
                editor.putInt(KEY_USER_SETTINGS_VERSION_CODE, currentVersion)
            }
            if (needsFirstInstallSeed) {
                FirstInstallWarningState.seedExistingUserAcknowledged(editor)
            }
            editor.apply()
        }
    }

    fun getPrefs(context: Context): SharedPreferences {
        prefs?.let { return it }
        init(context)
        return prefs ?: (context.applicationContext ?: context).getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    internal fun flushUserSettings(): Boolean = prefs?.edit()?.commit() == true

    internal fun prepareBackupRestore(
        context: Context,
        values: Map<String, Any?>,
    ): Pair<SharedPreferences.Editor, SharedPreferences.Editor> {
        check(prefs == null) { "Settings must be restored before initialization" }
        val stored = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val (replacement, previous) = BackupPreferences.prepareReplace(stored, values)
        if (stored.contains(KEY_USER_SETTINGS_VERSION_CODE)) {
            previous.putInt(KEY_USER_SETTINGS_VERSION_CODE, stored.getInt(KEY_USER_SETTINGS_VERSION_CODE, 0))
        } else {
            previous.remove(KEY_USER_SETTINGS_VERSION_CODE)
        }
        return replacement.putInt(KEY_USER_SETTINGS_VERSION_CODE, BuildIdentity.current.versionCode) to previous
    }

    fun getModuleStatePrefs(context: Context): SharedPreferences {
        val appCtx = context.applicationContext ?: context
        return appCtx.getSharedPreferences(MODULE_STATE_PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun getAppContext(): Context? = appContext

    fun resetRuntimeAfterUserDataClear(context: Context) {
        synchronized(this) {
            prefsListener?.let { listener ->
                prefs?.unregisterOnSharedPreferenceChangeListener(listener)
            }
            prefsListener = null
            prefs = null
            appContext = null
            cachedUserSettings = null
            settingsSnapshot = SettingsSnapshot.bootstrap()
            settingsSnapshotVersion++
        }
        init(context.applicationContext ?: context)
    }

    private fun refreshUserSettingsSnapshot(p: SharedPreferences, reloadUserSettings: Boolean) {
        replaceSettingsSnapshot(buildSettingsSnapshot(p, reloadUserSettings))
    }

    private fun buildSettingsSnapshot(p: SharedPreferences, reloadUserSettings: Boolean): SettingsSnapshot {
        val userSettings = if (!reloadUserSettings) {
            cachedUserSettings ?: UserSettingsReader.read(p).also { cachedUserSettings = it }
        } else {
            UserSettingsReader.read(p).also { cachedUserSettings = it }
        }
        val evaluation = EffectiveSettingsPolicy.derive(
            userSettings,
            HostCapabilities(scanFeatureAvailability),
            RemoteSettingsPolicy(restrictedFeatureUnlockBlockedByRemote),
            previous = settingsSnapshot,
        )
        evaluation.normalizedBottomTabs?.let { normalized ->
            TabPreferences.saveBottomTabSelection(p, normalized)
            cachedUserSettings = null
        }
        return evaluation.snapshot
    }

    fun getScanFeatureAvailabilityState(prefOrFeatureKey: String): ScanFeatureAvailabilityState {
        return HostCapabilities.availabilityOf(scanFeatureAvailability, prefOrFeatureKey)
    }

    fun isScanFeatureAvailable(prefOrFeatureKey: String): Boolean {
        return when (getScanFeatureAvailabilityState(prefOrFeatureKey)) {
            ScanFeatureAvailabilityState.AVAILABLE,
            ScanFeatureAvailabilityState.PARTIAL,
            -> true
            ScanFeatureAvailabilityState.UNKNOWN,
            ScanFeatureAvailabilityState.DISABLED,
            -> false
        }
    }

    fun applyScanAvailability(
        context: Context,
        featureStatusMap: Map<String, HookFeatureStatus>,
        refreshRuntime: Boolean = false,
    ) {
        if (featureStatusMap.isEmpty()) return
        val nextAvailability = featureStatusMap.mapValues { (_, status) ->
            when (status.state) {
                HookFeatureState.FULL,
                HookFeatureState.HARD_CODED,
                -> ScanFeatureAvailabilityState.AVAILABLE
                HookFeatureState.PARTIAL -> ScanFeatureAvailabilityState.PARTIAL
                HookFeatureState.DISABLED -> ScanFeatureAvailabilityState.DISABLED
                else -> ScanFeatureAvailabilityState.UNKNOWN
            }
        }
        scanFeatureAvailability = nextAvailability

        if (refreshRuntime) {
            val initializedNow = prefs == null
            if (initializedNow) {
                init(context)
            } else {
                synchronized(this) {
                    val p = prefs ?: return
                    refreshUserSettingsSnapshot(p, reloadUserSettings = false)
                }
            }
        }
    }

    internal fun refreshAvailabilityFromFailures() {
        val p = prefs ?: return
        synchronized(this) {
            val currentPrefs = prefs ?: return
            if (currentPrefs !== p) return
            refreshUserSettingsSnapshot(currentPrefs, reloadUserSettings = false)
        }
    }


}
