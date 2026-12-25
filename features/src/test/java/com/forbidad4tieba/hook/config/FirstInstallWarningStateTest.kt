package com.forbidad4tieba.hook.config

import android.content.Context
import com.forbidad4tieba.hook.contracts.ModuleBuildInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class FirstInstallWarningStateTest {
    @get:Rule val config = ConfigManagerFixture()

    @Test
    fun freshInstallRemainsPendingAcrossRestartsUntilAcknowledged() {
        config.installBuild(ModuleBuildInfo("test", 51, 20, debug = true))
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
        config.installBuild(ModuleBuildInfo("test", 52, 20, debug = true))
        reinitConfigManager(context)
        assertFalse(FirstInstallWarningState.isPending(context))
        assertTrue(FirstInstallWarningState.isAcknowledged(context))
    }

    @Test
    fun failedAcknowledgementDoesNotDismissTheWarningInMemory() {
        config.installBuild(ModuleBuildInfo("test", 52, 20, debug = true))
        val user = TestPreferences(
            mutableMapOf<String, Any>(),
            readMethods = setOf("getBoolean", "getInt", "getString", "getAll"),
            editorMethods = setOf("putBoolean", "putInt", "remove", "clear", "apply", "commit"),
            onCommit = { false },
        )
        val context = contextWith(user)
        reinitConfigManager(context)
        FirstInstallWarningState.markAcknowledged(context)
        assertTrue(FirstInstallWarningState.isPending(context))
    }

    @Test
    fun upgradingExistingUserSeedsAcknowledgedSoWarningDoesNotAppear() {
        config.installBuild(ModuleBuildInfo("test", 51, 20, debug = true))
        val user = preferences(mutableMapOf("user_settings_version_code" to 50))
        val context = contextWith(user)

        reinitConfigManager(context)

        assertEquals(51, user.values["user_settings_version_code"])
        assertEquals(true, user.values[FirstInstallWarningState.KEY_FIRST_INSTALL_WARNING_ACKNOWLEDGED])
        assertTrue(FirstInstallWarningState.isAcknowledged(context))
        assertFalse(FirstInstallWarningState.isPending(context))
    }

    private fun reinitConfigManager(context: Context) {
        config.reset()
        ConfigManager.init(context)
    }

    private fun contextWith(user: TestPreferences<Any>): PreferencesContext {
        val state = TestPreferences(
            mutableMapOf<String, Any>(
                RemoteEnvironmentState.REMOTE_RESTRICTED_FEATURES_LOCK_ACTIVE.key to false,
            ),
            readMethods = setOf("getBoolean"),
        )
        return PreferencesContext.create(user.prefs, state.prefs)
    }

    private fun preferences(values: MutableMap<String, Any>): TestPreferences<Any> = TestPreferences(
        values,
        readMethods = setOf("getBoolean", "getInt", "getString", "getAll"),
        editorMethods = setOf("putBoolean", "putInt", "remove", "clear", "apply", "commit"),
    )
}
