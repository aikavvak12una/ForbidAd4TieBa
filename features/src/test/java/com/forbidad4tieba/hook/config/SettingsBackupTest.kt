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
    @Test fun portableRulesTextsDynamicTabsAndCountsRoundTripWithoutLocalStateOrHostMetadata() {
        val rules = listOf(
            ReplyPreferences.PB_LIKE_AUTO_REPLY_TEXT to "+3",
            PostFilterPreferences.FILTER_POST_USER_ID_LIST to "1001,1002",
            PostFilterPreferences.FILTER_POST_FORUM_KEYWORD_LIST to "水吧",
            PostFilterPreferences.FILTER_POST_FORUM_REGEX_LIST to "^广告.*",
            PostFilterPreferences.FILTER_POST_CONTENT_KEYWORD_LIST to "推广",
            PostFilterPreferences.FILTER_POST_CONTENT_REGEX_LIST to "vx\\d+",
            CommentFilterPreferences.CONTENT_KEYWORD_LIST to "代刷",
            CommentFilterPreferences.CONTENT_REGEX_LIST to "qq\\d+",
            PostFilterPreferences.FILTER_POST_MODEL_SCORE_THRESHOLDS to "manual=0.25",
            PostFilterPreferences.FILTER_POST_MODEL_SCORE_AUTO_PERCENTILES to "automatic=10",
            TabPreferences.HOME_TOP_TAB_FIXED_SELECTION_JSON to """[{"key":"code:tab_a","label":"动态A"}]""",
            TabPreferences.HOME_TOP_TAB_DISABLED_KEYS to "recommend,code:dynamic_hidden",
        )
        val stored = rules.associate { (pref, value) -> pref.key to value as Any }.toMutableMap()
        stored[AccountPreferences.RESTRICTED_FEATURES_UNLOCKED.key] = true
        stored[FirstInstallWarningState.KEY_FIRST_INSTALL_WARNING_ACKNOWLEDGED] = true
        stored[TabPreferences.HOME_TOP_TAB_CATALOG_JSON.key] = """[{"key":"code:tab_a"}]"""
        val remoteLock = RemoteEnvironmentState.REMOTE_RESTRICTED_FEATURES_LOCK_ACTIVE.key
        stored[remoteLock] = true
        stored["user_settings_version_code"] = 51
        stored["account_cookie"] = "not a module setting"
        val portable = BackupPreferences.collect(UserSettings(stored))
        assertFalse(FirstInstallWarningState.KEY_FIRST_INSTALL_WARNING_ACKNOWLEDGED in portable)
        val counts = BlockCountStats.Snapshot(3_000_000_000L, 14L)
        val encoded = SettingsBackupDocument(portable, counts).encode()
        val decoded = SettingsBackupDocument.read(encoded.byteInputStream(Charsets.UTF_8))

        assertEquals(portable, decoded.settings)
        rules.forEach { (pref, expected) ->
            assertEquals("Expected ${pref.key} to survive export", expected, decoded.settings[pref.key])
        }
        assertFalse(AccountPreferences.RESTRICTED_FEATURES_UNLOCKED.key in decoded.settings)
        assertFalse(TabPreferences.HOME_TOP_TAB_CATALOG_JSON.key in decoded.settings)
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
            BottomTabLiquidGlassPreferences.SURFACE_ALPHA_PERCENT to 15,
        ))
        val portable = BackupPreferences.collect(source)
        val restored = UserSettings(portable.filterValues { it != null })

        assertFalse(TabPreferences.KEY_HOME_TOP_TAB_RECOMMEND in portable)
        assertEquals(TabPreferences.readHomeTopTabDisabledKeys(source), TabPreferences.readHomeTopTabDisabledKeys(restored))
        assertEquals(25, BottomTabLiquidGlassPreferences.read(restored).homeWidthAdjustment)
        assertEquals(-12, BottomTabLiquidGlassPreferences.read(restored).replyWidthAdjustment)
        assertEquals(15, BottomTabLiquidGlassPreferences.read(restored).surfaceAlphaPercent)
    }

    @Test fun fullBackupRestoresExplicitGlassTintAndDefaultAcrossRepeatedInitialization() {
        val glass = BottomTabLiquidGlassPreferences
        val choices = listOf(0, 4, 10, 30, 40, null)
        val restored = choices.map { choice ->
            val source = glassStore(mapOf(glass.ENABLED to true))
            glass.ensureInitialized(source.prefs)
            if (choice != null) glass.save(source.prefs, BottomTabLiquidGlassConfig(surfaceAlphaPercent = choice))
            val settings = BackupPreferences.collect(UserSettingsReader.read(source.prefs))
            val document = SettingsBackupDocument.read(SettingsBackupDocument(settings, null).encodeBytes().inputStream())
            assertFalse(glass.SURFACE_ALPHA_RECALIBRATED in document.settings)
            val target = glassStore(mapOf(glass.SURFACE_ALPHA_PERCENT to 18, glass.SURFACE_ALPHA_RECALIBRATED to true))
            val edits = BackupPreferences.prepareReplace(target.prefs, document.settings)
            assertEquals(SettingsBackup.RestoreResult.APPLIED, SettingsBackup.commitRestore(listOf(edits)) { true })
            assertEquals(choice, target.values[glass.SURFACE_ALPHA_PERCENT])
            glass.ensureInitialized(target.prefs)
            val writes = target.writes
            val result = glass.read(target.prefs).surfaceAlphaPercent
            glass.ensureInitialized(target.prefs)
            assertEquals(result, glass.read(target.prefs).surfaceAlphaPercent)
            assertEquals(writes, target.writes)
            result
        }
        assertEquals(choices.map { it ?: BottomTabLiquidGlassConfig.DEFAULT_SURFACE_ALPHA_PERCENT }, restored)
    }

    @Test fun partialGlassRestoreKeepsTintMigrationIndependentOfEnablementAndRollsBackMarkers() {
        val glass = BottomTabLiquidGlassPreferences
        val original = mapOf(glass.SURFACE_ALPHA_PERCENT to 4, glass.SURFACE_ALPHA_RECALIBRATED to true)
        val target = glassStore(original)
        val (enable, _) = BackupPreferences.prepareReplace(target.prefs, mapOf(glass.ENABLED to true))
        assertTrue(enable.commit())
        glass.ensureInitialized(target.prefs)
        assertEquals(4, glass.read(target.prefs).surfaceAlphaPercent)

        val v2 = "floating_bottom_bar_surface_alpha_recalibrated_v2"
        val previous = mapOf(glass.ENABLED to true, glass.SURFACE_ALPHA_PERCENT to 0, v2 to true)
        val legacy = glassStore(previous)
        val (replace, rollback) = BackupPreferences.prepareReplace(legacy.prefs, mapOf(glass.SURFACE_ALPHA_PERCENT to 10))
        assertTrue(replace.commit())
        glass.ensureInitialized(legacy.prefs)
        assertEquals(10, glass.read(legacy.prefs).surfaceAlphaPercent)
        assertFalse(legacy.prefs.contains(v2))
        assertTrue(rollback.commit())
        assertEquals(previous, legacy.values)
    }

    private fun glassStore(values: Map<String, Any>) = TestPreferences(
        values.toMutableMap(), readMethods = setOf("getAll", "getBoolean", "getInt"),
        editorMethods = setOf("putBoolean", "putInt", "putString", "remove", "apply", "commit"),
    )

    @Test fun automaticModelScoreRulesDoNotCarryTheirPreviouslyComputedThreshold() {
        val thresholds = PostFilterPreferences.FILTER_POST_MODEL_SCORE_THRESHOLDS.key
        val percentiles = PostFilterPreferences.FILTER_POST_MODEL_SCORE_AUTO_PERCENTILES.key
        val stored = mapOf(thresholds to "manual=0.25\nautomatic=0.9", percentiles to "automatic=10")

        val exported = BackupPreferences.collect(UserSettings(stored))
        val imported = SettingsBackupDocument.decode(SettingsBackupDocument(exported, null).encode()).settings

        assertEquals("manual=0.25", exported[thresholds])
        assertEquals("automatic=10", exported[percentiles])
        assertEquals("manual=0.25", imported[thresholds])
        assertEquals("automatic=10", imported[percentiles])
    }

    @Test fun percentileOnlyRestoreInvalidatesChangedThresholdsAndRollsBackBothValues() {
        val thresholds = PostFilterPreferences.FILTER_POST_MODEL_SCORE_THRESHOLDS.key
        val percentiles = PostFilterPreferences.FILTER_POST_MODEL_SCORE_AUTO_PERCENTILES.key
        val original = mapOf(
            thresholds to "manual=0.25\nremoved=0.9\nchanged=0.8\nunchanged=0.7\nadded=0.6",
            percentiles to "removed=5\nchanged=5\nunchanged=5",
        )
        val stored = TestPreferences(
            original.toMutableMap(), readMethods = setOf("getAll"),
            editorMethods = setOf("putString", "remove", "commit"),
        )
        val updated = "changed=10\nunchanged=5\nadded=15"
        val document = SettingsBackupDocument.decode(SettingsBackupDocument(mapOf(percentiles to updated), null).encode())
        val (replacement, previous) = BackupPreferences.prepareReplace(stored.prefs, document.settings)

        assertTrue(replacement.commit())
        assertEquals(mapOf(thresholds to "manual=0.25\nunchanged=0.7", percentiles to updated), stored.values)
        assertTrue(previous.commit())
        assertEquals(original, stored.values)
    }

    @Test fun manualThresholdOnlyRestoreDoesNotInstallAValueForALocalAutomaticRule() {
        val thresholds = PostFilterPreferences.FILTER_POST_MODEL_SCORE_THRESHOLDS.key
        val percentiles = PostFilterPreferences.FILTER_POST_MODEL_SCORE_AUTO_PERCENTILES.key
        val stored = TestPreferences(
            mutableMapOf(thresholds to "old=0.3\nautomatic=0.7", percentiles to "automatic=10"),
            readMethods = setOf("getAll"), editorMethods = setOf("putString", "remove", "commit"),
        )
        val document = SettingsBackupDocument.decode(
            SettingsBackupDocument(mapOf(thresholds to "manual=0.25\nautomatic=0.9"), null).encode(),
        )
        val (replacement, _) = BackupPreferences.prepareReplace(stored.prefs, document.settings)

        assertTrue(replacement.commit())
        assertEquals(mapOf(thresholds to "manual=0.25", percentiles to "automatic=10"), stored.values)
    }

    @Test fun importIgnoresUnknownKeysAndOnlyOverwritesSettingsRepresentedInTheBackup() {
        val autoSignIn = AccountPreferences.ENABLE_AUTO_SIGN_IN.key
        val unlock = AccountPreferences.RESTRICTED_FEATURES_UNLOCKED.key
        val stored = TestPreferences(
            mutableMapOf<String, Any>(autoSignIn to true, unlock to true, "unrecognized" to "local"),
            readMethods = setOf("getAll"),
            editorMethods = setOf("putBoolean", "remove", "commit"),
        )
        val document = SettingsBackupDocument.decode(
            """{"format":"FA4TB","settings":{"$autoSignIn":null,"unrecognized":{"unexpected":true}}}""",
        )
        val (replacement, previous) = BackupPreferences.prepareReplace(stored.prefs, document.settings)

        assertNull(document.blockCounts)
        assertTrue(replacement.commit())
        assertEquals(mapOf(unlock to true, "unrecognized" to "local"), stored.values)
        assertTrue(previous.commit())
        assertEquals(true, stored.values[autoSignIn])
    }

    @Test fun legacyOriginalImageRestoreSurvivesInitializationWithoutEnablingOtherMediaChoices() {
        val master = ImageMediaPreferences.KEY_ENABLE_IMAGE_MEDIA
        val original = ImageMediaPreferences.KEY_DEFAULT_ORIGINAL_IMAGE
        val upload = ImageMediaPreferences.KEY_PREFER_ORIGINAL_UPLOAD
        val legacy = BackupPreferences.collect(UserSettings(mapOf(original to true))) -
            ImageMediaPreferences.preferences.map { it.key }.filter { it != original }.toSet()
        val store = TestPreferences(mutableMapOf<String, Any>(), readMethods = setOf("getAll", "getBoolean"),
            editorMethods = setOf("putBoolean", "putInt", "putString", "remove", "commit", "apply"))
        ImageMediaPreferences.ensureInitialized(store.prefs)
        fun restoredMaster(settings: Map<String, Any?>): Boolean {
            val before = store.values.toMap()
            val document = SettingsBackupDocument.read(SettingsBackupDocument(settings, null).encodeBytes().inputStream())
            val (apply, rollback) = BackupPreferences.prepareReplace(store.prefs, document.settings)
            assertTrue(apply.commit())
            ImageMediaPreferences.ensureInitialized(store.prefs)
            val enabled = ImageMediaPreferences.isMasterConfigured(UserSettings(store.values))
            assertTrue(store.prefs.getBoolean(original, false))
            assertTrue(rollback.commit())
            assertEquals(before, store.values)
            return enabled
        }
        assertTrue(restoredMaster(legacy))
        assertFalse(restoredMaster(legacy + (master to false)))
        assertFalse(restoredMaster(mapOf(original to true, upload to true)))
        store.prefs.edit().putBoolean(upload, true).apply()
        assertFalse(restoredMaster(mapOf(original to true)))
    }

    @Test fun commentRestoreDistinguishesOldMasterFromExplicitLevelChoiceAndRollsBackBoth() {
        val master = CommentFilterPreferences.KEY_ENABLE
        val level = CommentFilterPreferences.KEY_LEVEL_ENABLE
        val original = mapOf(master to false, level to false)
        val store = TestPreferences(original.toMutableMap(), readMethods = setOf("getAll"),
            editorMethods = setOf("putBoolean", "remove", "commit"))
        for (backup in listOf(mapOf(master to true), mapOf(master to true, level to false))) {
            val (replacement, rollback) = BackupPreferences.prepareReplace(store.prefs, backup)
            assertTrue(replacement.commit())
            assertEquals(mapOf(master to true, level to (level !in backup)), store.values)
            assertTrue(rollback.commit())
            assertEquals(original, store.values)
        }
    }

    @Test fun sharedAndIndependentFloorChoicesRestoreOverExistingSettingsAndRollBackTogether() {
        val ui = ExtensionPreferences.KEY_DISABLE_PB_FLOOR_DECORATIONS
        val performance = PerformancePreferences.KEY_DISABLE_PB_FLOOR_DECORATIONS
        val original = mapOf(ui to true, performance to true)
        val store = TestPreferences(original.toMutableMap(), readMethods = setOf("getAll"),
            editorMethods = setOf("putBoolean", "remove", "commit"))
        for ((backup, expected) in listOf(
            mapOf(ui to false) to mapOf(ui to false, performance to false),
            mapOf(ui to true, performance to false) to mapOf(ui to true, performance to false),
            mapOf(ui to false, performance to null) to mapOf(ui to false, performance to true),
        )) {
            val (replacement, rollback) = BackupPreferences.prepareReplace(store.prefs, backup)
            assertTrue(replacement.commit())
            assertEquals(expected, store.values)
            assertTrue(rollback.commit())
            assertEquals(original, store.values)
        }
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
        val autoSignIn = AccountPreferences.ENABLE_AUTO_SIGN_IN.key
        val settings = TestPreferences(
            mutableMapOf(autoSignIn to false), readMethods = setOf("getAll"),
            editorMethods = setOf("putBoolean", "remove", "commit"),
        )
        val result = SettingsBackup.commitRestore(
            listOf(BackupPreferences.prepareReplace(settings.prefs, mapOf(autoSignIn to true))),
        ) {
            assertEquals(true, settings.values[autoSignIn])
            true
        }

        assertEquals(SettingsBackup.RestoreResult.APPLIED, result)
    }
}
