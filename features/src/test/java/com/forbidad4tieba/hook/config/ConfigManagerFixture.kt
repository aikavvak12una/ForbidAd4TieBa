package com.forbidad4tieba.hook.config

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.forbidad4tieba.hook.contracts.BuildIdentity
import com.forbidad4tieba.hook.contracts.ModuleBuildInfo
import com.forbidad4tieba.hook.testing.setTestSettings
import org.junit.rules.ExternalResource
import sun.misc.Unsafe

/** Restore process-wide configuration even if initialization or a worker assertion fails. */
class ConfigManagerFixture : ExternalResource() {
    private fun field(name: String) = ConfigManager::class.java.getDeclaredField(name).apply { isAccessible = true }
    private val prefs = field("prefs")
    private val context = field("appContext")
    private val listener = field("prefsListener")
    private val cache = field("cachedUserSettings")
    private val version = field("settingsSnapshotVersion")
    private val availability = field("scanFeatureAvailability")
    private val build = BuildIdentity::class.java.getDeclaredField("installed").apply { isAccessible = true }
    private val saved = listOf(prefs, context, listener, cache, version, availability, build).associateWith { it.get(null) }
    private val snapshot = ConfigManager.snapshot()
    private val remoteLock = RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote

    override fun before() = reset()

    override fun after() {
        saved.forEach { (field, value) -> field.set(null, value) }
        setTestSettings(snapshot)
        RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote = remoteLock
        FeatureFailureStore.resetForTest()
    }

    internal fun installBuild(info: ModuleBuildInfo) = build.set(null, info)
    internal fun usePreferences(user: SharedPreferences?) = prefs.set(null, user)

    internal fun reset(initial: SettingsSnapshot = SettingsSnapshot.bootstrap(), initialVersion: Long = 0L) {
        usePreferences(null)
        context.set(null, null)
        listener.set(null, null)
        cache.set(null, null)
        version.setLong(null, initialVersion)
        availability.set(null, emptyMap<String, ConfigManager.ScanFeatureAvailabilityState>())
        setTestSettings(initial)
        RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote = false
    }
}

internal class PreferencesContext private constructor() : ContextWrapper(null) {
    lateinit var user: SharedPreferences
    private lateinit var moduleState: SharedPreferences

    override fun getApplicationContext(): Context = this

    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = when (name) {
        ConfigManager.USER_SETTINGS_PREFS_NAME -> {
            check(::user.isInitialized) { "Unexpected user preference read" }
            user
        }
        ConfigManager.MODULE_STATE_PREFS_NAME -> moduleState
        else -> error("Unexpected preferences: $name")
    }

    companion object {
        fun create(user: SharedPreferences?, state: SharedPreferences): PreferencesContext {
            val field = Unsafe::class.java.getDeclaredField("theUnsafe").apply { isAccessible = true }
            val context = (field.get(null) as Unsafe).allocateInstance(PreferencesContext::class.java) as PreferencesContext
            if (user != null) context.user = user
            context.moduleState = state
            return context
        }
    }
}
