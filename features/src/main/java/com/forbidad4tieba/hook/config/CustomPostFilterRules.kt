package com.forbidad4tieba.hook.config

internal data class CustomPostFilterRules(
    val vote: Boolean,
    val video: Boolean,
    val reply: Boolean,
    val hot: Boolean,
    val goods: Boolean,
    val gameBooking: Boolean,
    val help: Boolean,
    val score: Boolean,
    val lottery: Boolean,
    val live: Boolean,
    val recommendForum: Boolean,
    val unfollowedForum: Boolean,
    val forumKeywords: KeywordRules,
    val contentKeywords: KeywordRules,
    val userId: Boolean,
    val userIds: Set<String>,
    val modelScore: Boolean,
    val modelScoreThresholds: List<ModelScoreSettings.ModelScoreThreshold>,
    val scope: Scope = Scope.HOME,
) {
    enum class Scope {
        HOME,
        FORUM,
    }

    val forumKeyword: Boolean = forumKeywords.active
    val contentKeyword: Boolean = contentKeywords.active

    val needsTemplateKeyCheck: Boolean =
        vote ||
            video ||
            reply ||
            hot ||
            goods ||
            gameBooking ||
            help ||
            score ||
            live ||
            recommendForum

    val needsFeedHeadParamsCheck: Boolean =
        reply ||
            gameBooking ||
            help ||
            score ||
            lottery ||
            live ||
            unfollowedForum ||
            forumKeyword ||
            contentKeyword ||
            userId ||
            modelScore

    private val hasAnyRule: Boolean = vote ||
            video ||
            reply ||
            hot ||
            goods ||
            gameBooking ||
            help ||
            score ||
            lottery ||
            live ||
            recommendForum ||
            unfollowedForum ||
            forumKeyword ||
            contentKeyword ||
            userId ||
            modelScore

    // Prepared with the published rules; forum callbacks do not copy settings or inspect page views.
    val forForum: CustomPostFilterRules? = when (scope) {
        Scope.FORUM -> takeIf { hasAnyRule }
        Scope.HOME -> copy(
            scope = Scope.FORUM,
            unfollowedForum = false,
            forumKeywords = KeywordRules.EMPTY,
        ).takeIf { it.hasAnyRule }
    }

    companion object {
        fun from(settings: SettingsSnapshot): CustomPostFilterRules? {
            if (!settings.isCustomPostFilterEnabled) return null
            val rules = CustomPostFilterRules(
                vote = settings.isPostVoteFilterEnabled,
                video = settings.isPostVideoFilterEnabled,
                reply = settings.isPostReplyFilterEnabled,
                hot = settings.isPostHotFilterEnabled,
                goods = settings.isPostGoodsFilterEnabled,
                gameBooking = settings.isPostGameBookingFilterEnabled,
                help = settings.isPostHelpFilterEnabled,
                score = settings.isPostScoreFilterEnabled,
                lottery = settings.isPostLotteryFilterEnabled,
                live = settings.isPostLiveFilterEnabled,
                recommendForum = settings.isPostRecommendForumFilterEnabled,
                unfollowedForum = settings.isPostUnfollowedForumFilterEnabled,
                forumKeywords = if (settings.isPostForumKeywordFilterEnabled) settings.postForumKeywordList else KeywordRules.EMPTY,
                contentKeywords = if (settings.isPostContentKeywordFilterEnabled) settings.postContentKeywordList else KeywordRules.EMPTY,
                userId = settings.isPostUserIdFilterEnabled && settings.postUserIdList.isNotEmpty(),
                userIds = settings.postUserIdList,
                modelScore = settings.isPostModelScoreFilterEnabled,
                modelScoreThresholds = settings.postModelScoreThresholds,
            )
            return if (rules.hasAnyRule) rules else null
        }
    }
}
