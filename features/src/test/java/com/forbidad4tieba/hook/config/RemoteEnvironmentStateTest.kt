package com.forbidad4tieba.hook.config

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import sun.misc.Unsafe

class RemoteEnvironmentStateTest {
    private val prefsField = ConfigManager::class.java.getDeclaredField("prefs").apply { isAccessible = true }
    private var previousPrefs: SharedPreferences? = null
    private var previousUnlockBlocked = false

    @Before
    fun preservePublishedState() {
        previousPrefs = prefsField.get(null) as? SharedPreferences
        previousUnlockBlocked = RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote
        RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote = false
    }

    @After
    fun restorePublishedState() {
        prefsField.set(null, previousPrefs)
        RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote = previousUnlockBlocked
    }

    @Test
    fun remoteLockBlocksRestrictedFeatureUnlockFromEitherMemoryOrStorage() {
        for (storedLock in listOf(false, true)) {
            val fixture = fixture(unlocked = true, unlockBlocked = storedLock)
            RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote = !storedLock
            assertTrue(RemoteEnvironmentState.isRestrictedFeatureUnlockBlocked(fixture.context))
            assertFalse(RemoteEnvironmentState.isRestrictedFeaturesUnlocked(fixture.context))

            RemoteEnvironmentState.setRestrictedFeaturesUnlocked(fixture.context, true)
            assertEquals(false, fixture.user.values[AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED])
        }
    }

    @Test
    fun initializeLoadsPersistedRemoteLockAndClearsExistingLocalUnlock() {
        val fixture = fixture(unlocked = true, unlockBlocked = true)
        RemoteEnvironmentState.initialize(fixture.context, fixture.user.prefs)

        assertTrue(RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote)
        assertEquals(false, fixture.user.values[AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED])
        assertFalse(RemoteEnvironmentState.isRestrictedFeaturesUnlocked(fixture.context))
    }

    @Test
    fun persistedRemoteLockIsReadableBeforeInitializationWithoutPublishingOrWritingState() {
        val fixture = fixture(unlocked = true, unlockBlocked = true)
        prefsField.set(null, null)
        assertFalse(ConfigManager.isInitialized())
        assertFalse(RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote)

        assertTrue(RemoteEnvironmentState.isRestrictedFeatureUnlockBlocked(fixture.context))

        assertFalse(ConfigManager.isInitialized())
        assertFalse(RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote)
        assertEquals(true, fixture.user.values[AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED])
        assertEquals(0, fixture.user.writes)
        assertEquals(0, fixture.state.writes)
    }

    @Test
    fun unlockedUserRemainsUnlockedWhenRemoteLockIsInactive() {
        val fixture = fixture(unlocked = false, unlockBlocked = false)
        assertFalse(RemoteEnvironmentState.isRestrictedFeatureUnlockBlocked(fixture.context))
        assertFalse(RemoteEnvironmentState.isRestrictedFeaturesUnlocked(fixture.context))

        RemoteEnvironmentState.setRestrictedFeaturesUnlocked(fixture.context, true)
        assertTrue(RemoteEnvironmentState.isRestrictedFeaturesUnlocked(fixture.context))
    }

    private fun fixture(
        unlocked: Boolean,
        unlockBlocked: Boolean = false,
    ): Fixture {
        val user = preferences(linkedMapOf(
            AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED to unlocked,
        ))
        val state = preferences(linkedMapOf(
            RemoteEnvironmentState.REMOTE_RESTRICTED_FEATURES_LOCK_ACTIVE.key to unlockBlocked,
        ))
        val unsafeField = Unsafe::class.java.getDeclaredField("theUnsafe").apply { isAccessible = true }
        val context = (unsafeField.get(null) as Unsafe).allocateInstance(PreferencesContext::class.java)
            as PreferencesContext
        context.moduleStatePrefs = state.prefs
        prefsField.set(null, user.prefs)
        return Fixture(context, user, state)
    }

    private fun preferences(values: MutableMap<String, Any>) = TestPreferences(
        values,
        readMethods = setOf("getBoolean"),
        editorMethods = setOf("putBoolean", "apply"),
    )

    private class PreferencesContext : ContextWrapper(null) {
        lateinit var moduleStatePrefs: SharedPreferences

        override fun getApplicationContext(): Context = this

        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            check(name == ConfigManager.MODULE_STATE_PREFS_NAME) { "Unexpected preferences: $name" }
            return moduleStatePrefs
        }
    }

    private data class Fixture(
        val context: Context,
        val user: TestPreferences<Any>,
        val state: TestPreferences<Any>,
    )
}
