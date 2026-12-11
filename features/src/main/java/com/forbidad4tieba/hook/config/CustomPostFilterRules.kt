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
    val forumKeyword: Boolean,
    val forumKeywords: List<String>,
    val contentKeyword: Boolean = false,
    val contentKeywords: List<String> = emptyList(),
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
            forumKeyword = false,
        ).takeIf { it.hasAnyRule }
    }

    companion object {
        fun from(settings: SettingsSnapshot): CustomPostFilterRules? {
            if (!settings.isCustomPostFilterEnabled) return null
            val forumKeyword =
                settings.isPostForumKeywordFilterEnabled && settings.postForumKeywordList.isNotEmpty()
            val contentKeyword =
                settings.isPostContentKeywordFilterEnabled && settings.postContentKeywordList.isNotEmpty()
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
                forumKeyword = forumKeyword,
                forumKeywords = settings.postForumKeywordList,
                contentKeyword = contentKeyword,
                contentKeywords = settings.postContentKeywordList,
                userId = settings.isPostUserIdFilterEnabled && settings.postUserIdList.isNotEmpty(),
                userIds = settings.postUserIdList,
                modelScore = settings.isPostModelScoreFilterEnabled,
                modelScoreThresholds = settings.postModelScoreThresholds,
            )
            return if (rules.hasAnyRule) rules else null
        }
    }
}
