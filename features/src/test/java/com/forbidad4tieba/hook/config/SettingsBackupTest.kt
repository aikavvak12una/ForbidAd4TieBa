package com.forbidad4tieba.hook.config

import com.forbidad4tieba.hook.config.backup.SettingsBackup
import com.forbidad4tieba.hook.config.backup.SettingsBackupDocument
import com.forbidad4tieba.hook.feature.ad.BlockCountStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsBackupTest {
    @Test fun portableChoicesAndAggregateCountsRoundTripWithoutHostMetadata() {
        val unlock = AccountPreferences.RESTRICTED_FEATURES_UNLOCKED.key
        val warning = RemoteEnvironmentState.ENVIRONMENT_WARNING_ACKNOWLEDGED.key
        val remoteLock = RemoteEnvironmentState.REMOTE_RESTRICTED_FEATURES_LOCK_ACTIVE.key
        val stored = UserSettings(mapOf(
            unlock to true,
            warning to true,
            remoteLock to true,
            "user_settings_version_code" to 51,
            "account_cookie" to "not a module setting",
        ))
        val portable = BackupPreferences.collect(stored)
        val counts = BlockCountStats.Snapshot(3_000_000_000L, 14L)
        val encoded = SettingsBackupDocument(portable, counts).encode()
        val decoded = SettingsBackupDocument.read(encoded.byteInputStream(Charsets.UTF_8))

        assertEquals(portable, decoded.settings)
        assertEquals(true, decoded.settings[unlock])
        assertEquals(true, decoded.settings[warning])
        assertEquals(counts, decoded.blockCounts)
        assertFalse(encoded.contains(remoteLock))
        assertFalse(encoded.contains("user_settings_version_code"))
        assertFalse(encoded.contains("account_cookie"))
    }

    @Test fun legacyTopTabChoiceAndIndependentBarWidthsSurviveBackup() {
        val source = UserSettings(mapOf(
            TabPreferences.KEY_HOME_TOP_TAB_RECOMMEND to false,
            BottomTabLiquidGlassPreferences.HOME_WIDTH_ADJUSTMENT to 25,
            BottomTabLiquidGlassPreferences.REPLY_WIDTH_ADJUSTMENT to -12,
        ))
        val portable = BackupPreferences.collect(source)
        val restored = UserSettings(portable.filterValues { it != null })

        assertFalse(TabPreferences.KEY_HOME_TOP_TAB_RECOMMEND in portable)
        assertEquals(TabPreferences.readHomeTopTabDisabledKeys(source), TabPreferences.readHomeTopTabDisabledKeys(restored))
        assertEquals(25, BottomTabLiquidGlassPreferences.read(restored).homeWidthAdjustment)
        assertEquals(-12, BottomTabLiquidGlassPreferences.read(restored).replyWidthAdjustment)
    }

    @Test fun automaticModelScoreRulesDoNotCarryTheirPreviouslyComputedThreshold() {
        val thresholds = PostFilterPreferences.FILTER_POST_MODEL_SCORE_THRESHOLDS.key
        val percentiles = PostFilterPreferences.FILTER_POST_MODEL_SCORE_AUTO_PERCENTILES.key
        val stored = mapOf(thresholds to "manual=0.25\nautomatic=0.9", percentiles to "automatic=10")

        val exported = BackupPreferences.collect(UserSettings(stored))
        val imported = SettingsBackupDocument.decode(SettingsBackupDocument(stored, null).encode()).settings

        assertEquals("manual=0.25", exported[thresholds])
        assertEquals("manual=0.25", imported[thresholds])
        assertEquals("automatic=10", imported[percentiles])
    }

    @Test fun importIgnoresUnknownKeysAndOnlyOverwritesSettingsRepresentedInTheBackup() {
        val warning = RemoteEnvironmentState.ENVIRONMENT_WARNING_ACKNOWLEDGED.key
        val unlock = AccountPreferences.RESTRICTED_FEATURES_UNLOCKED.key
        val stored = TestPreferences(
            mutableMapOf<String, Any>(warning to true, unlock to true, "unrecognized" to "local"),
            readMethods = setOf("getAll"),
            editorMethods = setOf("putBoolean", "remove", "commit"),
        )
        val document = SettingsBackupDocument.decode(
            """{"format":"FA4TB","settings":{"$warning":null,"unrecognized":{"unexpected":true}}}""",
        )
        val (replacement, previous) = BackupPreferences.prepareReplace(stored.prefs, document.settings)

        assertNull(document.blockCounts)
        assertTrue(replacement.commit())
        assertEquals(mapOf(unlock to true, "unrecognized" to "local"), stored.values)
        assertTrue(previous.commit())
        assertEquals(true, stored.values[warning])
    }

    @Test fun malformedBackupNeverProducesAnApplicableDocument() {
        val unlock = AccountPreferences.RESTRICTED_FEATURES_UNLOCKED.key
        val invalid = listOf(
            """{"format":"FA4TB","settings":{"$unlock":"true"}}""",
            """{"format":"FA4TB","settings":{"obsolete":true}}""",
            """{"format":"FA4TB","settings":{"$unlock":true},"blockCounts":{"ad":-1,"customPost":0}}""",
            """{"format":"FA4TB","settings":{"$unlock":true}} trailing""",
        )
        for (text in invalid) {
            assertThrows(Exception::class.java) { SettingsBackupDocument.decode(text) }
        }
    }

    @Test fun secondStoreCommitFailureRollsBackBothStoresAndDoesNotInvalidateSymbols() {
        val enabled = AccountPreferences.RESTRICTED_FEATURES_UNLOCKED.key
        val settings = TestPreferences(
            mutableMapOf(enabled to false), readMethods = setOf("getAll"),
            editorMethods = setOf("putBoolean", "remove", "commit"),
        )
        var firstCountCommit = true
        val counts = TestPreferences(
            mutableMapOf("total" to 9L), editorMethods = setOf("putLong", "commit"),
            onCommit = { (!firstCountCommit).also { firstCountCommit = false } },
        )
        val result = SettingsBackup.commitRestore(listOf(
            BackupPreferences.prepareReplace(settings.prefs, mapOf(enabled to true)),
            counts.prefs.edit().putLong("total", 150L) to counts.prefs.edit().putLong("total", 9L),
        )) { throw AssertionError("The symbol cache must not be invalidated after a failed data write") }

        assertEquals(SettingsBackup.RestoreResult.FAILED, result)
        assertEquals(false, settings.values[enabled])
        assertEquals(9L, counts.values["total"])
    }

    @Test fun cacheIsInvalidatedOnlyAfterTheRestoredDataIsCommitted() {
        val warning = RemoteEnvironmentState.ENVIRONMENT_WARNING_ACKNOWLEDGED.key
        val settings = TestPreferences(
            mutableMapOf(warning to false), readMethods = setOf("getAll"),
            editorMethods = setOf("putBoolean", "remove", "commit"),
        )
        val result = SettingsBackup.commitRestore(
            listOf(BackupPreferences.prepareReplace(settings.prefs, mapOf(warning to true))),
        ) {
            assertEquals(true, settings.values[warning])
            true
        }

        assertEquals(SettingsBackup.RestoreResult.APPLIED, result)
    }
}
