package com.forbidad4tieba.hook.config

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.forbidad4tieba.hook.contracts.BuildIdentity
import com.forbidad4tieba.hook.contracts.ModuleBuildInfo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import sun.misc.Unsafe

class FirstInstallWarningStateTest {
    private val prefsField = ConfigManager::class.java.getDeclaredField("prefs").apply { isAccessible = true }
    private val contextField = ConfigManager::class.java.getDeclaredField("appContext").apply { isAccessible = true }
    private val listenerField = ConfigManager::class.java.getDeclaredField("prefsListener").apply { isAccessible = true }
    private val snapshotField = ConfigManager::class.java.getDeclaredField("settingsSnapshot").apply { isAccessible = true }
    private val versionField = ConfigManager::class.java.getDeclaredField("settingsSnapshotVersion").apply { isAccessible = true }
    private val availabilityField = ConfigManager::class.java.getDeclaredField("scanFeatureAvailability").apply { isAccessible = true }
    private val buildIdentityField = BuildIdentity::class.java.getDeclaredField("installed").apply { isAccessible = true }

    private var previousPrefs: Any? = null
    private var previousContext: Any? = null
    private var previousListener: Any? = null
    private var previousSnapshot: Any? = null
    private var previousVersion: Long = 0L
    private var previousAvailability: Any? = null
    private var previousRemoteLock: Boolean = false
    private var previousBuildIdentity: Any? = null

    @Before
    fun saveState() {
        previousPrefs = prefsField.get(null)
        previousContext = contextField.get(null)
        previousListener = listenerField.get(null)
        previousSnapshot = snapshotField.get(null)
        previousVersion = versionField.getLong(null)
        previousAvailability = availabilityField.get(null)
        previousRemoteLock = RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote
        previousBuildIdentity = buildIdentityField.get(null)
    }

    @After
    fun restoreState() {
        prefsField.set(null, previousPrefs)
        contextField.set(null, previousContext)
        listenerField.set(null, previousListener)
        snapshotField.set(null, previousSnapshot)
        versionField.setLong(null, previousVersion)
        availabilityField.set(null, previousAvailability)
        RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote = previousRemoteLock
        buildIdentityField.set(null, previousBuildIdentity)
    }

    @Test
    fun freshInstallRemainsPendingAcrossRestartsUntilAcknowledged() {
        buildIdentityField.set(null, ModuleBuildInfo("test", 51, 20, debug = true))
        val user = preferences(mutableMapOf())
        val context = contextWith(user)

        reinitConfigManager(context)
        assertEquals(false, user.values[FirstInstallWarningState.KEY_FIRST_INSTALL_WARNING_ACKNOWLEDGED])
        assertTrue(FirstInstallWarningState.isPending(context))
        assertFalse(FirstInstallWarningState.isAcknowledged(context))

        // Second launch (e.g., after initial symbol scan restart) must keep warning pending.
        reinitConfigManager(context)
        assertTrue(FirstInstallWarningState.isPending(context))

        FirstInstallWarningState.markAcknowledged(context)
        assertEquals(1, user.commits)
        assertTrue(FirstInstallWarningState.isAcknowledged(context))
        assertFalse(FirstInstallWarningState.isPending(context))

        // Subsequent launch and future module upgrade must never re-arm the warning.
        buildIdentityField.set(null, ModuleBuildInfo("test", 52, 20, debug = true))
        reinitConfigManager(context)
        assertFalse(FirstInstallWarningState.isPending(context))
        assertTrue(FirstInstallWarningState.isAcknowledged(context))
    }

    @Test
    fun upgradingExistingUserSeedsAcknowledgedSoWarningDoesNotAppear() {
        buildIdentityField.set(null, ModuleBuildInfo("test", 51, 20, debug = true))
        val user = preferences(mutableMapOf("user_settings_version_code" to 50))
        val context = contextWith(user)

        reinitConfigManager(context)

        assertEquals(51, user.values["user_settings_version_code"])
        assertEquals(true, user.values[FirstInstallWarningState.KEY_FIRST_INSTALL_WARNING_ACKNOWLEDGED])
        assertTrue(FirstInstallWarningState.isAcknowledged(context))
        assertFalse(FirstInstallWarningState.isPending(context))
    }

    @Test
    fun acknowledgementIsExcludedFromPortableBackups() {
        val key = FirstInstallWarningState.KEY_FIRST_INSTALL_WARNING_ACKNOWLEDGED
        val portable = BackupPreferences.collect(UserSettings(mapOf(key to true)))
        assertFalse(key in portable)
    }

    private fun reinitConfigManager(context: Context) {
        prefsField.set(null, null)
        contextField.set(null, null)
        listenerField.set(null, null)
        snapshotField.set(ConfigManager, SettingsSnapshot.bootstrap())
        versionField.setLong(ConfigManager, 0L)
        availabilityField.set(ConfigManager, emptyMap<String, ConfigManager.ScanFeatureAvailabilityState>())
        RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote = false
        ConfigManager.init(context)
    }

    private fun contextWith(user: TestPreferences<Any>): PreferencesContext {
        val state = TestPreferences(
            mutableMapOf<String, Any>(
                RemoteEnvironmentState.REMOTE_RESTRICTED_FEATURES_LOCK_ACTIVE.key to false,
            ),
            readMethods = setOf("getBoolean"),
        )
        val unsafe = Unsafe::class.java.getDeclaredField("theUnsafe").apply { isAccessible = true }
        return ((unsafe.get(null) as Unsafe).allocateInstance(PreferencesContext::class.java) as PreferencesContext)
            .apply {
                this.user = user.prefs
                this.moduleState = state.prefs
            }
    }

    private fun preferences(values: MutableMap<String, Any>): TestPreferences<Any> = TestPreferences(
        values,
        readMethods = setOf("getBoolean", "getInt", "getString", "getAll"),
        editorMethods = setOf("putBoolean", "putInt", "remove", "clear", "apply", "commit"),
    )

    private class PreferencesContext : ContextWrapper(null) {
        lateinit var user: SharedPreferences
        lateinit var moduleState: SharedPreferences

        override fun getApplicationContext(): Context = this

        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = when (name) {
            ConfigManager.PREFS_NAME -> user
            ConfigManager.MODULE_STATE_PREFS_NAME -> moduleState
            else -> error("Unexpected preferences: $name")
        }
    }
}
