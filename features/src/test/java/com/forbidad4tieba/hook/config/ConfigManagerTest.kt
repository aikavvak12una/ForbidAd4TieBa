package com.forbidad4tieba.hook.config

import com.forbidad4tieba.hook.contracts.ModuleBuildInfo
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.HookFeatureState
import com.forbidad4tieba.hook.symbol.model.HookFeatureStatus
import com.forbidad4tieba.hook.testing.setTestSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

class ConfigManagerTest {
    @get:Rule val config = ConfigManagerFixture()

    private val enabledChoices = mapOf(
        AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED to true,
        PerformancePreferences.KEY_ENABLE_PERFORMANCE_OPTIMIZATION to true,
        PerformancePreferences.KEY_BLOCK_CLOUD_HOT_UPDATE to true,
    )

    @Test
    fun earlyCloudHotUpdateGateHonorsPersistedAndPublishedLocksWithoutInitialization() {
        for ((persistedLock, publishedLock) in listOf(false to false, true to false, false to true, true to true)) {
            val user = TestPreferences(enabledChoices, readMethods = setOf("getBoolean"))
            val state = TestPreferences(
                mapOf(RemoteEnvironmentState.REMOTE_RESTRICTED_FEATURES_LOCK_ACTIVE.key to persistedLock),
                readMethods = setOf("getBoolean"),
            )
            val context = PreferencesContext.create(user.prefs, state.prefs)
            RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote = publishedLock
            assertFalse(ConfigManager.isInitialized())

            assertEquals(
                !persistedLock && !publishedLock,
                ConfigManager.readEarlyCloudHotUpdateBlockEnabled(context),
            )

            assertFalse(ConfigManager.isInitialized())
            assertEquals(publishedLock, RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote)
            assertEquals(enabledChoices, user.values)
            assertEquals(0, user.writes)
            assertEquals(0, state.writes)
        }
    }

    @Test
    fun earlyCloudHotUpdateGateRequiresEveryLocalChoiceWhenRemoteLockIsAbsent() {
        val disabledChoices = listOf(emptyMap<String, Boolean>()) + enabledChoices.keys.flatMap { key ->
            listOf(enabledChoices - key, enabledChoices + (key to false))
        }
        val state = TestPreferences(emptyMap<String, Boolean>(), readMethods = setOf("getBoolean"))
        for (choices in disabledChoices) {
            val user = TestPreferences(choices, readMethods = setOf("getBoolean"))

            val context = PreferencesContext.create(user.prefs, state.prefs)
            assertFalse(choices.toString(), ConfigManager.readEarlyCloudHotUpdateBlockEnabled(context))
            assertFalse(ConfigManager.isInitialized())
        }
    }

    @Test
    fun earlyCloudHotUpdateGateFailsClosedWhenPersistedRemoteLockCannotBeRead() {
        val user = TestPreferences(enabledChoices, readMethods = setOf("getBoolean"))
        val unreadableState = TestPreferences(emptyMap<String, Boolean>())

        val context = PreferencesContext.create(user.prefs, unreadableState.prefs)
        assertFalse(ConfigManager.readEarlyCloudHotUpdateBlockEnabled(context))
        assertFalse(ConfigManager.isInitialized())
    }

    @Test
    fun concurrentRuntimeUpdatesPreserveEveryChangeAndPublicationVersion() {
        val workers = Executors.newFixedThreadPool(4)
        val ready = CountDownLatch(4)
        val start = CountDownLatch(1)
        try {
            setTestSettings(SettingsSnapshot.bootstrap().copy(postModelScoreStatsPostLimit = 0))
            val updates = (1..4).map {
                workers.submit {
                    ready.countDown()
                    check(start.await(10, TimeUnit.SECONDS))
                    repeat(2000) {
                        ConfigManager.updateRuntimeSettings { current ->
                            current.copy(postModelScoreStatsPostLimit = current.postModelScoreStatsPostLimit + 1)
                        }
                    }
                }
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS))
            start.countDown()
            updates.forEach { it.get(10, TimeUnit.SECONDS) }
            assertEquals(8000, ConfigManager.snapshot().postModelScoreStatsPostLimit)
            assertEquals(8000L, ConfigManager.snapshotVersion())
        } finally {
            start.countDown()
            workers.shutdownNow()
            check(workers.awaitTermination(10, TimeUnit.SECONDS))
        }
    }

    @Test
    fun restartFlushReportsCommitFailureWithoutChangingUserSettings() {
        var commitSucceeded = false
        val user = TestPreferences(
            mutableMapOf(AccountPreferences.KEY_ENABLE_AUTO_SIGN_IN to false),
            editorMethods = setOf("commit"),
            onCommit = { commitSucceeded },
        )
        config.usePreferences(user.prefs)
        assertFalse(ConfigManager.flushUserSettings())
        commitSucceeded = true
        assertTrue(ConfigManager.flushUserSettings())
        assertEquals(2, user.commits)
        assertEquals(mapOf(AccountPreferences.KEY_ENABLE_AUTO_SIGN_IN to false), user.values)
    }

    @Test
    fun initializationRegistersOneListenerAndRefreshUsesTheCurrentPreferencesAtPublication() {
        val build = ModuleBuildInfo("test", 1, 1, debug = true)
        config.installBuild(build)

        val user = preferences(
            mutableMapOf(
                "user_settings_version_code" to build.versionCode,
                BottomTabLiquidGlassPreferences.ENABLED to false,
                TabPreferences.KEY_ENABLE_TAB_CUSTOMIZATION to false,
                AccountPreferences.KEY_ENABLE_AUTO_SIGN_IN to true,
                AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED to true,
            ),
        )
        val state = TestPreferences(
            mutableMapOf(
                RemoteEnvironmentState.REMOTE_RESTRICTED_FEATURES_LOCK_ACTIVE.key to false,
            ),
            readMethods = setOf("getBoolean"),
        )
        val context = PreferencesContext.create(user.prefs, state.prefs)
        config.reset(SettingsSnapshot.bootstrap().copy(isAutoSignInEnabled = true), initialVersion = 7L)
        ConfigManager.init(context)
        ConfigManager.init(context)

        assertTrue(ConfigManager.snapshotVersion() > 7L)
        assertFalse(ConfigManager.snapshot().isAutoSignInEnabled)
        assertFalse(ConfigManager.isScanFeatureAvailable(AccountPreferences.KEY_ENABLE_AUTO_SIGN_IN))
        assertEquals(1, user.listenerCount)
        assertSame(context, ConfigManager.getAppContext())

        ConfigManager.applyScanAvailability(
            context,
            mapOf(HookFeatureKey.AUTO_SIGN_IN to HookFeatureStatus(state = HookFeatureState.PARTIAL)),
            refreshRuntime = true,
        )
        assertEquals(
            ConfigManager.ScanFeatureAvailabilityState.PARTIAL,
            ConfigManager.getScanFeatureAvailabilityState(AccountPreferences.KEY_ENABLE_AUTO_SIGN_IN),
        )
        assertTrue(ConfigManager.snapshot().isAutoSignInEnabled)

        val published = ConfigManager.snapshot()
        val publishedVersion = ConfigManager.snapshotVersion()
        user.prefs.edit().putBoolean(AccountPreferences.KEY_ENABLE_AUTO_SIGN_IN, false).apply()
        assertSame(published, ConfigManager.snapshot())
        assertEquals(publishedVersion, ConfigManager.snapshotVersion())

        user.notifyChanged(AccountPreferences.KEY_ENABLE_AUTO_SIGN_IN)
        assertNotSame(published, ConfigManager.snapshot())
        assertFalse(ConfigManager.snapshot().isAutoSignInEnabled)
        assertEquals(publishedVersion + 1, ConfigManager.snapshotVersion())

        ConfigManager.applyScanAvailability(
            context,
            mapOf(HookFeatureKey.AUTO_SIGN_IN to HookFeatureStatus(state = HookFeatureState.DISABLED)),
            refreshRuntime = true,
        )
        assertFalse(ConfigManager.isScanFeatureAvailable(AccountPreferences.KEY_ENABLE_AUTO_SIGN_IN))
        assertFalse(ConfigManager.snapshot().isAutoSignInEnabled)

        // A refresh waiting for publication must read the owner selected inside the lock.
        user.prefs.edit().putBoolean(ReplyPreferences.KEY_VERIFY_REPLY_AFTER_POST, true).apply()
        context.user = preferences(mutableMapOf(
            "user_settings_version_code" to build.versionCode,
            ReplyPreferences.KEY_VERIFY_REPLY_AFTER_POST to false,
            AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED to true,
        )).prefs
        val refresh = FutureTask<Unit> { ConfigManager.refreshRuntimeSettings() }
        val refresher = Thread(refresh, "test-settings-refresh")
        try {
            synchronized(ConfigManager) {
                refresher.start()
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
                while (refresher.state != Thread.State.BLOCKED && !refresh.isDone && System.nanoTime() < deadline) {
                    Thread.yield()
                }
                assertEquals(Thread.State.BLOCKED, refresher.state)
                config.usePreferences(context.user)
            }
            refresh.get(10, TimeUnit.SECONDS)
            assertFalse(ConfigManager.snapshot().isReplyVisibilityProbeEnabled)
            val current = ConfigManager.snapshot()
            user.notifyChanged(ReplyPreferences.KEY_VERIFY_REPLY_AFTER_POST)
            assertSame(current, ConfigManager.snapshot())
        } finally {
            refresher.join(10000)
            check(!refresher.isAlive)
        }
    }

    private fun preferences(values: MutableMap<String, Any>): TestPreferences<Any> = TestPreferences(
        values,
        readMethods = setOf("getBoolean", "getInt", "getString", "getAll"),
        editorMethods = setOf("putBoolean", "putInt", "remove", "apply"),
    )
}
