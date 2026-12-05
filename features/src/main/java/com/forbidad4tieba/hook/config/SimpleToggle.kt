package com.forbidad4tieba.hook.config

import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.ui.UiText

/** Independent switches. Complex parent/child and restricted policies stay with their owners. */
enum class SimpleToggle(
    val prefKey: String,
    val capabilityKey: String,
    val defaultValue: Boolean,
    val label: String,
    val description: String,
    val group: Group = Group.EXTENSION,
) {
    DEFAULT_ORIGINAL_IMAGE(
        "enable_default_original_image", HookFeatureKey.DEFAULT_ORIGINAL_IMAGE, false,
        UiText.Settings.DEFAULT_ORIGINAL_IMAGE_LABEL, UiText.Settings.DEFAULT_ORIGINAL_IMAGE_DESC,
    ),
    DEFAULT_LZL_EARLIEST(
        "default_lzl_earliest", HookFeatureKey.DEFAULT_LZL_EARLIEST, false,
        UiText.Settings.DEFAULT_LZL_EARLIEST_LABEL, UiText.Settings.DEFAULT_LZL_EARLIEST_DESC,
    ),
    ARCHIVE_THREAD_ON_FAVORITE(
        "archive_thread_on_favorite", HookFeatureKey.ARCHIVE_THREAD_ON_FAVORITE, false,
        UiText.NativeOfflineTrial.AUTO_ARCHIVE_ON_FAVORITE_LABEL,
        UiText.NativeOfflineTrial.AUTO_ARCHIVE_ON_FAVORITE_DESC,
    ),
    HIDE_RECOMMEND_SEARCH_BOX(
        "hide_recommend_search_box", HookFeatureKey.HIDE_RECOMMEND_SEARCH_BOX, false,
        UiText.Settings.HIDE_RECOMMEND_SEARCH_BOX_LABEL, UiText.Settings.HIDE_RECOMMEND_SEARCH_BOX_DESC,
        Group.UI_OPTIMIZE,
    );

    enum class Group { EXTENSION, UI_OPTIMIZE }

    internal val preference = BooleanPreference(
        prefKey, defaultValue, PreferenceUse.SWITCH, capabilityKey,
        SwitchPresentation(label, description),
    )

    companion object {
        internal fun forPrefKey(key: String): SimpleToggle? = entries.find { it.prefKey == key }

        internal fun enabledBy(user: UserSettings, host: HostCapabilities): Set<SimpleToggle> =
            entries.filterTo(linkedSetOf()) {
                it.preference.read(user) && host.isAvailable(it.capabilityKey)
            }
    }
}
