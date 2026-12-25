package com.forbidad4tieba.hook.config

import com.forbidad4tieba.hook.config.TabPreferences.FixedHomeTopTab
import com.forbidad4tieba.hook.config.TabPreferences.HomeTopTabCatalogEntry
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsMigrationTest {
    @Test
    fun commentLevelChoiceInheritsTheOldMasterOnlyOnce() {
        val master = CommentFilterPreferences.KEY_ENABLE
        val level = CommentFilterPreferences.KEY_LEVEL_ENABLE
        for (previous in listOf(null, true)) {
            val values = mutableMapOf<String, Any>()
            if (previous != null) values[master] = previous
            val store = preferences(values)
            CommentFilterPreferences.initializeLevelFilter(store.prefs)
            values[master] = previous != true
            CommentFilterPreferences.initializeLevelFilter(store.prefs)
            assertEquals(previous == true, values[level])
            assertEquals(1, store.writes)
        }
    }

    @Test
    fun tabCustomizationMigrationRunsOnceAndNeverDerivesTheMasterFromNewGlassChildren() {
        for (key in listOf(
            TabPreferences.KEY_CUSTOM_HOME_TOP_TABS,
            TabPreferences.KEY_CUSTOM_BOTTOM_TABS,
            TabPreferences.KEY_AUTO_HIDE_HOME_TAB,
        )) {
            val values = mutableMapOf<String, Any>(key to true, "unrelated" to false)
            val store = preferences(values)
            TabCustomizationPreferences.ensureInitialized(store.prefs)
            assertEquals(true, values[TabPreferences.KEY_ENABLE_TAB_CUSTOMIZATION])
            val migrated = values.toMap()
            TabCustomizationPreferences.ensureInitialized(store.prefs)
            assertEquals(migrated, values)
            assertEquals(1, store.applies)
        }

        val values = mutableMapOf<String, Any>()
        val store = preferences(values)
        TabCustomizationPreferences.ensureInitialized(store.prefs)
        assertEquals(false, values[TabPreferences.KEY_ENABLE_TAB_CUSTOMIZATION])
        values[BottomTabLiquidGlassPreferences.POST_REPLY_BAR] = true
        TabCustomizationPreferences.ensureInitialized(store.prefs)
        assertFalse(TabCustomizationPreferences.isEnabled(store.prefs))
        assertEquals(1, store.applies)
    }

    @Test
    fun floatingBarMigrationPreservesEitherLegacyChoiceAndCopiesTheOldWidthOnce() {
        for (legacy in listOf(
            TabPreferences.KEY_BOTTOM_TAB_LIQUID_GLASS,
            BottomTabLiquidGlassPreferences.POST_REPLY_BAR,
        )) {
            val values = mutableMapOf<String, Any>(legacy to true, "unrelated" to 42)
            val store = preferences(values)
            BottomTabLiquidGlassPreferences.ensureInitialized(store.prefs)
            assertEquals(true, values[BottomTabLiquidGlassPreferences.ENABLED])
            assertEquals(42, values["unrelated"])
            BottomTabLiquidGlassPreferences.ensureInitialized(store.prefs)
            assertEquals(1, store.applies)
        }

        val explicitlyDisabled = mutableMapOf<String, Any>(
            BottomTabLiquidGlassPreferences.ENABLED to false,
            TabPreferences.KEY_BOTTOM_TAB_LIQUID_GLASS to true,
            BottomTabLiquidGlassPreferences.POST_REPLY_BAR to true,
            BottomTabLiquidGlassPreferences.SURFACE_ALPHA_RECALIBRATED to true,
        )
        val disabledStore = preferences(explicitlyDisabled)
        BottomTabLiquidGlassPreferences.ensureInitialized(disabledStore.prefs)
        assertFalse(BottomTabLiquidGlassPreferences.isEnabled(disabledStore.prefs.readOnlyValues()))
        assertEquals(0, disabledStore.writes)

        val widths = mutableMapOf<String, Any>(
            BottomTabLiquidGlassPreferences.HOME_WIDTH_ADJUSTMENT to -70,
            "unrelated" to 9,
        )
        val widthStore = preferences(widths)
        BottomTabLiquidGlassPreferences.ensureInitialized(widthStore.prefs)
        assertEquals(-70, widths[BottomTabLiquidGlassPreferences.REPLY_WIDTH_ADJUSTMENT])
        widths[BottomTabLiquidGlassPreferences.HOME_WIDTH_ADJUSTMENT] = 60
        BottomTabLiquidGlassPreferences.ensureInitialized(widthStore.prefs)
        assertEquals(-70, BottomTabLiquidGlassPreferences.read(widthStore.prefs).replyWidthAdjustment)
        assertEquals(9, widths["unrelated"])

        for (previousDefault in listOf(4, 30, 10)) {
            val oldMarker = if (previousDefault == 10) "floating_bottom_bar_surface_alpha_recalibrated_v2"
                else "floating_bottom_bar_surface_alpha_recalibrated"
            val legacyDefaultAlpha = mutableMapOf<String, Any>(
                BottomTabLiquidGlassPreferences.ENABLED to true,
                BottomTabLiquidGlassPreferences.SURFACE_ALPHA_PERCENT to previousDefault,
                oldMarker to true,
            )
            val alphaStore = TestPreferences(
                legacyDefaultAlpha,
                readMethods = setOf("getBoolean", "getInt"),
                editorMethods = setOf("putBoolean", "putInt", "remove", "apply"),
            )
            BottomTabLiquidGlassPreferences.ensureInitialized(alphaStore.prefs)
            assertEquals(BottomTabLiquidGlassConfig.DEFAULT_SURFACE_ALPHA_PERCENT,
                BottomTabLiquidGlassPreferences.read(alphaStore.prefs).surfaceAlphaPercent)
            assertFalse(legacyDefaultAlpha.containsKey(oldMarker))
            legacyDefaultAlpha[BottomTabLiquidGlassPreferences.SURFACE_ALPHA_PERCENT] = previousDefault
            BottomTabLiquidGlassPreferences.ensureInitialized(alphaStore.prefs)
            assertEquals(previousDefault, BottomTabLiquidGlassPreferences.read(alphaStore.prefs).surfaceAlphaPercent)
            assertEquals(1, alphaStore.applies)
        }

        val defaultAlpha = BottomTabLiquidGlassConfig.DEFAULT_SURFACE_ALPHA_PERCENT
        for ((stored, expected) in listOf(4 to defaultAlpha, 30 to defaultAlpha, 10 to 10, 18 to 18, 40 to 40)) {
            val unmarked = preferences(mutableMapOf(
                BottomTabLiquidGlassPreferences.ENABLED to true,
                BottomTabLiquidGlassPreferences.SURFACE_ALPHA_PERCENT to stored,
            ))
            repeat(2) { BottomTabLiquidGlassPreferences.ensureInitialized(unmarked.prefs) }
            assertEquals(expected, BottomTabLiquidGlassPreferences.read(unmarked.prefs).surfaceAlphaPercent)
            assertEquals(1, unmarked.applies)
        }
        for (custom in listOf(0, 4, 30, 40)) {
            val v2 = TestPreferences(
                mutableMapOf(
                    BottomTabLiquidGlassPreferences.ENABLED to true,
                    BottomTabLiquidGlassPreferences.SURFACE_ALPHA_PERCENT to custom,
                    "floating_bottom_bar_surface_alpha_recalibrated_v2" to true,
                ),
                readMethods = setOf("getBoolean", "getInt"),
                editorMethods = setOf("putBoolean", "remove", "apply"),
            )
            BottomTabLiquidGlassPreferences.ensureInitialized(v2.prefs)
            assertEquals(custom, BottomTabLiquidGlassPreferences.read(v2.prefs).surfaceAlphaPercent)
            BottomTabLiquidGlassPreferences.ensureInitialized(v2.prefs)
            assertEquals(1, v2.applies)
        }
    }

    @Test
    fun retiredPerformanceKeysAreRemovedInOneWriteWhileRetainedChoicesSurvive() {
        val retired = listOf(
            "force_pb_preload",
            "disable_ai_components",
            "disable_monitor_sync_components",
            "enable_pb_performance_mode",
            "enable_pb_scroll_coalesce",
            "disable_host_slide_animation",
            "force_host_feed_cold_opt",
            "disable_apsaras_schedule",
            "disable_flutter_preinit",
            "force_low_end_device_config",
            "block_titan_patch",
        )
        val retained = mutableMapOf<String, Any>(
            PerformancePreferences.KEY_COOKIE_SYNC_DEDUP to false,
            PerformancePreferences.KEY_DISABLE_AD_SDK_COMPONENTS to true,
            PerformancePreferences.KEY_DISABLE_VIDEO_COMPONENTS to false,
            PerformancePreferences.KEY_DISABLE_YY_BACKGROUND to true,
            PerformancePreferences.KEY_DISABLE_SWAN_PRELOAD to true,
            PerformancePreferences.KEY_DISABLE_SMALL_APP_PRELOAD to true,
            "unrelated" to 3,
        )
        val stale = mutableMapOf<String, Any>().apply {
            putAll(retained)
            retired.forEach { put(it, true) }
        }
        val store = TestPreferences(
            stale,
            editorMethods = setOf("remove", "apply"),
        )
        PerformancePreferences.removeRetiredSettings(store.prefs)
        PerformancePreferences.removeRetiredSettings(store.prefs)
        assertEquals(retained, store.values)
        assertEquals(1, store.edits)
        assertEquals(1, store.applies)
    }

    @Test
    fun performanceFloorPresetImportsTheSharedChoiceOnceAndRemainsIndependent() {
        val uiKey = ExtensionPreferences.KEY_DISABLE_PB_FLOOR_DECORATIONS
        val performanceKey = PerformancePreferences.KEY_DISABLE_PB_FLOOR_DECORATIONS
        for (old in listOf(null, false, true)) {
            val values = mutableMapOf<String, Any>()
            if (old != null) values[uiKey] = old
            val store = preferences(values)
            PerformancePreferences.initializeFloorDecorations(store.prefs)
            assertEquals(old ?: true, values[performanceKey])
            assertEquals(old, values[uiKey])
            values[uiKey] = !(old ?: true)
            PerformancePreferences.initializeFloorDecorations(store.prefs)
            assertEquals(old ?: true, values[performanceKey])
            assertEquals(1, store.writes)
        }
    }

    @Test
    fun fixedTabSaveIsOneAtomicChoiceAndDisablingItRetainsKnownSelections() {
        val choices = mutableMapOf<String, Any>(
            TabPreferences.KEY_ENABLE_TAB_CUSTOMIZATION to true,
            TabPreferences.KEY_CUSTOM_HOME_TOP_TABS to true,
            TabPreferences.KEY_HOME_TOP_TAB_FIXED_ENABLED to true,
        )
        val store = preferences(choices, readString = true)
        val catalog = listOf(
            HomeTopTabCatalogEntry("type:1", "推荐"),
            HomeTopTabCatalogEntry("code:live", "直播"),
            HomeTopTabCatalogEntry("code:new", "新项"),
            TabPreferences.followedHomeTopTabCatalogEntry(),
        )
        val selected = listOf(
            FixedHomeTopTab(TabPreferences.HOME_TOP_TAB_KEY_RECOMMEND, "推荐"),
            FixedHomeTopTab(TabPreferences.HOME_TOP_TAB_KEY_FOLLOWED, "关注"),
        )

        TabPreferences.saveHomeTopTabSelection(store.prefs, catalog, selected, true)
        assertEquals(1, store.edits)
        assertEquals(1, store.applies)
        assertEquals(
            setOf("code:live", "type:6", "code:new"),
            TabPreferences.readHomeTopTabDisabledKeys(store.prefs),
        )
        val available = HostCapabilities(mapOf(
            HookFeatureKey.SIMPLIFY_HOME_TOP_TABS to ConfigManager.ScanFeatureAvailabilityState.AVAILABLE,
            HookFeatureKey.FIXED_HOME_TOP_TABS to ConfigManager.ScanFeatureAvailabilityState.AVAILABLE,
        ))
        assertTrue(EffectiveSettingsPolicy.derive(UserSettings(store.values), available,
            RemoteSettingsPolicy(false)).snapshot.isHomeTopTabFixedEnabled)

        TabPreferences.saveHomeTopTabSelection(store.prefs, catalog, selected, false)
        val state = EffectiveSettingsPolicy.derive(UserSettings(store.values), available,
            RemoteSettingsPolicy(false)).snapshot
        assertFalse(state.isHomeTopTabFixedEnabled)
        val runtime = TabPreferences.resolveHomeTopTabSelection(state)
        assertTrue(runtime.isTabKeyEnabled("type:1"))
        assertTrue(runtime.isTabKeyEnabled("code:future"))
        assertEquals(selected, TabPreferences.readFixedHomeTopTabs(store.prefs))
    }

    private fun preferences(
        values: MutableMap<String, Any>,
        readString: Boolean = false,
    ): TestPreferences<Any> = TestPreferences(
        values,
        readMethods = if (readString) setOf("getBoolean", "getInt", "getString")
        else setOf("getBoolean", "getInt"),
        editorMethods = setOf("putBoolean", "putInt", "putString", "apply"),
    )

}
