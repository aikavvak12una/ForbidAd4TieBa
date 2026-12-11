package com.forbidad4tieba.hook

import com.forbidad4tieba.hook.config.SettingsCatalog
import com.forbidad4tieba.hook.config.SimpleToggle
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.ui.SettingsMenuGroupActions
import com.forbidad4tieba.hook.ui.SettingsMenuGroupBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SimpleToggleIntegrationTest {
    @Test
    fun everyIndependentToggleHasOneMenuRowInstallerAndCapabilityOwner() {
        val declared = SimpleToggle.entries
        assertEquals(declared.size, declared.map { it.prefKey }.distinct().size)
        val bound = FeatureCatalog.definitions.mapNotNull { it.toggle }
        assertEquals(declared.toSet(), bound.toSet())
        assertEquals(declared.size, bound.size)

        val menu = SettingsMenuGroupBuilder.build(false, noActions).flatMap { it.items }
        declared.forEach { toggle ->
            val row = menu.single { it.prefKey == toggle.prefKey }
            assertTrue(toggle.capabilityKey in HookFeatureKey.orderedKeys)
            assertEquals(toggle.capabilityKey, SettingsCatalog.capabilityFor(row.prefKey))
        }
    }

    @Test
    fun favoriteArchiveToggleOpensTheExistingOfflineArchiveActions() {
        val row = SettingsMenuGroupBuilder.build(false, noActions).flatMap { it.items }
            .single { it.prefKey == SimpleToggle.ARCHIVE_THREAD_ON_FAVORITE.prefKey }

        assertEquals(com.forbidad4tieba.hook.ui.UiText.Settings.ACTION_ICON_SETTINGS, row.actionIcon)
        assertTrue(row.onActionClick != null)
        row.onActionClick?.invoke()
        assertEquals(1, nativeOfflineActions)
    }

    private var nativeOfflineActions = 0
    private val noActions = SettingsMenuGroupActions(
        onAdBlock = {},
        onCustomPostFilter = {},
        onCustomPostModelScore = {},
        onCustomPostFilterKeyword = {},
        onCustomPostFilterContentKeyword = {},
        onCustomPostFilterUserId = {},
        onCommentFilterKeyword = {},
        onCommentLevelFilter = {},
        onPbLikeAutoReply = {},
        onLzlStyle = {},
        onFreeCopy = {},
        onPerformanceOptimization = {},
        onAutoSignIn = {},
        onReplyVisibilityProbe = {},
        onDetailedLogSave = {},
        onTabCustomization = {},
        onHomeTopTab = {},
        onBottomTab = {},
        onBottomTabLiquidGlass = {},
        onNativeOfflineTrial = { nativeOfflineActions++ },
    )
}
