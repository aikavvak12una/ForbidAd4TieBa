package com.forbidad4tieba.hook.config

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class RemoteEnvironmentStateTest {
    @get:Rule val config = ConfigManagerFixture()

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
        config.usePreferences(null)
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
        val context = PreferencesContext.create(user = null, state = state.prefs)
        config.usePreferences(user.prefs)
        return Fixture(context, user, state)
    }

    private fun preferences(values: MutableMap<String, Any>) = TestPreferences(
        values,
        readMethods = setOf("getBoolean"),
        editorMethods = setOf("putBoolean", "apply"),
    )

    private data class Fixture(
        val context: Context,
        val user: TestPreferences<Any>,
        val state: TestPreferences<Any>,
    )
}
