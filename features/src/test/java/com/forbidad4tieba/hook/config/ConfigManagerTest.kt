package com.forbidad4tieba.hook.config

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.forbidad4tieba.hook.contracts.BuildIdentity
import com.forbidad4tieba.hook.contracts.ModuleBuildInfo
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.HookFeatureState
import com.forbidad4tieba.hook.symbol.model.HookFeatureStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import sun.misc.Unsafe
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

class ConfigManagerTest {
    private val prefsField = ConfigManager::class.java.getDeclaredField("prefs").apply { isAccessible = true }
    private val contextField = ConfigManager::class.java.getDeclaredField("appContext").apply { isAccessible = true }
    private val listenerField = ConfigManager::class.java.getDeclaredField("prefsListener").apply { isAccessible = true }
    private val snapshotField = ConfigManager::class.java.getDeclaredField("settingsSnapshot").apply {
        isAccessible = true
    }
    private val versionField = ConfigManager::class.java.getDeclaredField("settingsSnapshotVersion").apply {
        isAccessible = true
    }
    private val availabilityField = ConfigManager::class.java.getDeclaredField("scanFeatureAvailability").apply {
        isAccessible = true
    }
    private val buildIdentityField = BuildIdentity::class.java
        .getDeclaredField("installed").apply { isAccessible = true }

    @Test
    fun earlyCloudHotUpdateGateHonorsPersistedAndPublishedLocksWithoutInitialization() {
        val previousPrefs = prefsField.get(null)
        val previousRemoteLock = RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote
        val choices = mapOf(
            AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED to true,
            PerformancePreferences.KEY_ENABLE_PERFORMANCE_OPTIMIZATION to true,
            PerformancePreferences.KEY_BLOCK_CLOUD_HOT_UPDATE to true,
        )
        try {
            prefsField.set(null, null)
            for ((persistedLock, publishedLock) in listOf(false to false, true to false, false to true, true to true)) {
                val user = TestPreferences(choices, readMethods = setOf("getAll"))
                val state = TestPreferences(
                    mapOf(RemoteEnvironmentState.REMOTE_RESTRICTED_FEATURES_LOCK_ACTIVE.key to persistedLock),
                    readMethods = setOf("getBoolean"),
                )
                val context = earlyGateContext(user.prefs, state.prefs)
                RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote = publishedLock
                assertFalse(ConfigManager.isInitialized())

                assertEquals(
                    !persistedLock && !publishedLock,
                    ConfigManager.readEarlyCloudHotUpdateBlockEnabled(context),
                )

                assertFalse(ConfigManager.isInitialized())
                assertEquals(publishedLock, RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote)
                assertEquals(choices, user.values)
                assertEquals(0, user.writes)
                assertEquals(0, state.writes)
            }
        } finally {
            prefsField.set(null, previousPrefs)
            RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote = previousRemoteLock
        }
    }

    @Test
    fun earlyCloudHotUpdateGateRequiresEveryLocalChoiceWhenRemoteLockIsAbsent() {
        val previousPrefs = prefsField.get(null)
        val previousRemoteLock = RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote
        val enabledChoices = mapOf(
            AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED to true,
            PerformancePreferences.KEY_ENABLE_PERFORMANCE_OPTIMIZATION to true,
            PerformancePreferences.KEY_BLOCK_CLOUD_HOT_UPDATE to true,
        )
        val disabledChoices = listOf(
            emptyMap(),
            enabledChoices - AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED,
            enabledChoices - PerformancePreferences.KEY_ENABLE_PERFORMANCE_OPTIMIZATION,
            enabledChoices - PerformancePreferences.KEY_BLOCK_CLOUD_HOT_UPDATE,
            enabledChoices + (AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED to false),
            enabledChoices + (PerformancePreferences.KEY_ENABLE_PERFORMANCE_OPTIMIZATION to false),
            enabledChoices + (PerformancePreferences.KEY_BLOCK_CLOUD_HOT_UPDATE to false),
        )
        val state = TestPreferences(emptyMap<String, Boolean>(), readMethods = setOf("getBoolean"))
        try {
            prefsField.set(null, null)
            RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote = false
            for (choices in disabledChoices) {
                val user = TestPreferences(choices, readMethods = setOf("getAll"))

                assertFalse(ConfigManager.readEarlyCloudHotUpdateBlockEnabled(earlyGateContext(user.prefs, state.prefs)))
                assertFalse(ConfigManager.isInitialized())
            }
        } finally {
            prefsField.set(null, previousPrefs)
            RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote = previousRemoteLock
        }
    }

    @Test
    fun earlyCloudHotUpdateGateFailsClosedWhenPersistedRemoteLockCannotBeRead() {
        val previousPrefs = prefsField.get(null)
        val previousRemoteLock = RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote
        val user = TestPreferences(
            mapOf(
                AccountPreferences.KEY_RESTRICTED_FEATURES_UNLOCKED to true,
                PerformancePreferences.KEY_ENABLE_PERFORMANCE_OPTIMIZATION to true,
                PerformancePreferences.KEY_BLOCK_CLOUD_HOT_UPDATE to true,
            ),
            readMethods = setOf("getAll"),
        )
        val unreadableState = TestPreferences(emptyMap<String, Boolean>())
        try {
            prefsField.set(null, null)
            RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote = false

            assertFalse(ConfigManager.readEarlyCloudHotUpdateBlockEnabled(earlyGateContext(user.prefs, unreadableState.prefs)))
            assertFalse(ConfigManager.isInitialized())
        } finally {
            prefsField.set(null, previousPrefs)
            RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote = previousRemoteLock
        }
    }

    @Test
    fun concurrentRuntimeUpdatesPreserveEveryChangeAndPublicationVersion() {
        val previousSnapshot = snapshotField.get(null)
        val previousVersion = versionField.getLong(null)
        val workers = Executors.newFixedThreadPool(4)
        val ready = CountDownLatch(4)
        val start = CountDownLatch(1)
        try {
            snapshotField.set(null, SettingsSnapshot.bootstrap().copy(postModelScoreStatsPostLimit = 0))
            versionField.setLong(null, 0L)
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
            snapshotField.set(null, previousSnapshot)
            versionField.setLong(null, previousVersion)
        }
    }

    @Test
    fun restartFlushReportsCommitFailureWithoutChangingUserSettings() {
        val previousPrefs = prefsField.get(null)
        var commitSucceeded = false
        val user = TestPreferences(
            mutableMapOf(AccountPreferences.KEY_ENABLE_AUTO_SIGN_IN to false),
            editorMethods = setOf("commit"),
            onCommit = { commitSucceeded },
        )
        try {
            prefsField.set(null, user.prefs)
            assertFalse(ConfigManager.flushUserSettings())
            commitSucceeded = true
            assertTrue(ConfigManager.flushUserSettings())
            assertEquals(2, user.commits)
            assertEquals(mapOf(AccountPreferences.KEY_ENABLE_AUTO_SIGN_IN to false), user.values)
        } finally {
            prefsField.set(null, previousPrefs)
        }
    }

    @Test
    fun initializationRegistersOneListenerAndRefreshUsesTheCurrentPreferencesAtPublication() {
        val previousPrefs = prefsField.get(null)
        val previousContext = contextField.get(null)
        val cachedSettings = ConfigManager::class.java.getDeclaredField("cachedUserSettings").apply { isAccessible = true }
        val previousSettings = cachedSettings.get(null)
        val previousListener = listenerField.get(null)
        val previousSnapshot = snapshotField.get(null)
        val previousVersion = versionField.getLong(null)
        val previousAvailability = availabilityField.get(null)
        val previousRemoteLock = RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote
        val previousBuildIdentity = buildIdentityField.get(null)
        val build = ModuleBuildInfo("test", 1, 1, debug = true)
        buildIdentityField.set(null, build)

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
        val unsafe = Unsafe::class.java.getDeclaredField("theUnsafe").apply { isAccessible = true }
        val context = (unsafe.get(null) as Unsafe).allocateInstance(PreferencesContext::class.java)
            as PreferencesContext
        context.user = user.prefs
        context.moduleState = state.prefs
        try {
            prefsField.set(null, null)
            contextField.set(null, null)
            listenerField.set(null, null)
            snapshotField.set(ConfigManager, SettingsSnapshot.bootstrap().copy(isAutoSignInEnabled = true))
            versionField.setLong(ConfigManager, 7L)
            availabilityField.set(ConfigManager, emptyMap<String, ConfigManager.ScanFeatureAvailabilityState>())
            RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote = false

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
                    prefsField.set(null, context.user)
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
        } finally {
            prefsField.set(null, previousPrefs)
            contextField.set(null, previousContext)
            cachedSettings.set(null, previousSettings)
            listenerField.set(null, previousListener)
            snapshotField.set(null, previousSnapshot)
            versionField.setLong(null, previousVersion)
            availabilityField.set(null, previousAvailability)
            RemoteEnvironmentState.restrictedFeatureUnlockBlockedByRemote = previousRemoteLock
            buildIdentityField.set(null, previousBuildIdentity)
        }
    }

    private fun earlyGateContext(user: SharedPreferences, moduleState: SharedPreferences): PreferencesContext {
        val unsafe = Unsafe::class.java.getDeclaredField("theUnsafe").apply { isAccessible = true }
        val context = (unsafe.get(null) as Unsafe).allocateInstance(PreferencesContext::class.java)
            as PreferencesContext
        context.user = user
        context.moduleState = moduleState
        return context
    }

    private fun preferences(values: MutableMap<String, Any>): TestPreferences<Any> = TestPreferences(
        values,
        readMethods = setOf("getBoolean", "getInt", "getString", "getAll"),
        editorMethods = setOf("putBoolean", "putInt", "remove", "apply"),
    )

    private class PreferencesContext : ContextWrapper(null) {
        lateinit var user: SharedPreferences
        lateinit var moduleState: SharedPreferences

        override fun getApplicationContext(): Context = this

        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = when (name) {
            ConfigManager.USER_SETTINGS_PREFS_NAME -> user
            ConfigManager.MODULE_STATE_PREFS_NAME -> moduleState
            else -> error("Unexpected preferences: $name")
        }
    }
}
