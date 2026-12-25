package com.forbidad4tieba.hook.config

import android.content.SharedPreferences
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.ui.UiText

object CommentFilterPreferences {
    const val KEY_ENABLE = "enable_comment_level_filter"
    const val KEY_LEVEL_ENABLE = "comment_filter_level_enabled"
    const val KEY_MINIMUM_LEVEL = "comment_filter_minimum_level"
    const val KEY_KEEP_WITH_REPLIES = "comment_filter_keep_with_replies"
    const val KEY_SKIP_NESTED = "comment_filter_skip_nested"
    const val KEY_SHORTCUT = "comment_filter_shortcut"
    const val KEY_CONTENT_KEYWORD_ENABLE = "comment_filter_content_keyword"
    const val KEY_CONTENT_KEYWORD_LIST = "comment_filter_content_keyword_list"
    const val KEY_CONTENT_REGEX_LIST = "comment_filter_content_regex_list"
    const val DEFAULT_MINIMUM_LEVEL = 5
    const val MIN_LEVEL = 1
    const val MAX_LEVEL = 18

    internal val ENABLE = BooleanPreference(
        KEY_ENABLE, false, PreferenceUse.SWITCH, HookFeatureKey.COMMENT_LEVEL_FILTER,
        SwitchPresentation(UiText.Settings.COMMENT_FILTER_LABEL, UiText.Settings.COMMENT_FILTER_DESC),
    )
    internal val LEVEL_ENABLE = BooleanPreference(
        KEY_LEVEL_ENABLE, false, PreferenceUse.SWITCH, HookFeatureKey.COMMENT_LEVEL_FILTER,
        SwitchPresentation(UiText.Settings.COMMENT_LEVEL_FILTER_LABEL, UiText.Settings.COMMENT_LEVEL_FILTER_DESC),
    )
    internal val MINIMUM_LEVEL = IntPreference(
        KEY_MINIMUM_LEVEL, DEFAULT_MINIMUM_LEVEL, PreferenceUse.FORM,
    )
    internal val KEEP_WITH_REPLIES = BooleanPreference(
        KEY_KEEP_WITH_REPLIES, false, PreferenceUse.SWITCH, HookFeatureKey.COMMENT_LEVEL_FILTER,
        SwitchPresentation(UiText.Settings.COMMENT_KEEP_REPLIES_LABEL, UiText.Settings.COMMENT_KEEP_REPLIES_DESC),
    )
    internal val SKIP_NESTED = BooleanPreference(
        KEY_SKIP_NESTED, false, PreferenceUse.SWITCH, HookFeatureKey.COMMENT_LEVEL_FILTER,
        SwitchPresentation(UiText.Settings.COMMENT_SKIP_NESTED_LABEL, UiText.Settings.COMMENT_SKIP_NESTED_DESC),
    )
    internal val SHORTCUT = BooleanPreference(
        KEY_SHORTCUT, false, PreferenceUse.SWITCH, HookFeatureKey.COMMENT_SHORTCUT,
        SwitchPresentation(UiText.Settings.COMMENT_SHORTCUT_LABEL, UiText.Settings.COMMENT_SHORTCUT_DESC),
    )
    internal val CONTENT_KEYWORD_ENABLE = BooleanPreference(
        KEY_CONTENT_KEYWORD_ENABLE, false, PreferenceUse.SWITCH, HookFeatureKey.COMMENT_LEVEL_FILTER,
        SwitchPresentation(UiText.Settings.COMMENT_KEYWORD_FILTER_LABEL, UiText.Settings.COMMENT_KEYWORD_FILTER_DESC),
    )
    internal val CONTENT_KEYWORD_LIST = StringPreference(
        KEY_CONTENT_KEYWORD_LIST, "", PreferenceUse.FORM,
    )
    internal val CONTENT_REGEX_LIST = StringPreference(
        KEY_CONTENT_REGEX_LIST, "", PreferenceUse.FORM,
    )
    internal val contentRules = KeywordRulePreferences(CONTENT_KEYWORD_LIST, CONTENT_REGEX_LIST)
    internal val preferences: List<Preference<*>> = listOf(
        ENABLE,
        LEVEL_ENABLE,
        MINIMUM_LEVEL,
        KEEP_WITH_REPLIES,
        SKIP_NESTED,
        SHORTCUT,
        CONTENT_KEYWORD_ENABLE,
        CONTENT_KEYWORD_LIST,
        CONTENT_REGEX_LIST,
    )

    internal fun initializeLevelFilter(prefs: SharedPreferences) {
        if (prefs.contains(KEY_LEVEL_ENABLE)) return
        prefs.edit().putBoolean(KEY_LEVEL_ENABLE, ENABLE.read(prefs)).apply()
    }
}

data class CommentLevelFilterSettings(
    val enabled: Boolean,
    val minimumLevel: Int,
    val keepWithReplies: Boolean,
    val skipNested: Boolean,
    val contentKeywords: KeywordRules = KeywordRules.EMPTY,
    val blockedUserIds: Set<Long> = emptySet(),
) {
    val isActive: Boolean
        get() = enabled || contentKeywords.active || blockedUserIds.isNotEmpty()

    val hasNestedRule: Boolean
        get() = (enabled && !skipNested) || contentKeywords.active || blockedUserIds.isNotEmpty()

    internal inline fun hidesByLevel(isNested: Boolean, hasReplies: Boolean, level: () -> Int?): Boolean {
        val exempt = if (isNested) skipNested else keepWithReplies && hasReplies
        if (!enabled || exempt) return false
        val value = level()
        return value == null || value < minimumLevel
    }
}
