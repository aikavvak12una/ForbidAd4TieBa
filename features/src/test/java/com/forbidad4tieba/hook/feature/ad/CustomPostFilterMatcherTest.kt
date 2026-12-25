package com.forbidad4tieba.hook.feature.ad

import com.forbidad4tieba.hook.config.CustomPostFilterRules
import com.forbidad4tieba.hook.config.KeywordRules
import com.forbidad4tieba.hook.config.ModelScoreSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomPostFilterMatcherTest {
    @Test
    fun helpRequiresTheExactStructuredMarkersAndItsOwnSwitch() {
        for (cardType in listOf("normal", "question", "question_good", "question_feelyou")) {
            val blocked = CustomPostFilterMatcher.decideByFeedHeadParams(
                mapOf("card_type" to cardType, "thread_type" to "0", "is_special_thread" to "1"),
                rules(help = true),
            )
            assertTrue(cardType, blocked.blocked)
            assertTrue(blocked.reason!!.startsWith("custom_post_type:help:"))
            assertFalse(cardType, CustomPostFilterMatcher.decideByFeedHeadParams(
                mapOf("card_type" to cardType, "thread_type" to "0", "is_special_thread" to "1"),
                rules(),
            ).blocked)
        }

        val valid = mapOf("card_type" to "question_good", "thread_type" to 0, "is_special_thread" to 1)
        for (invalid in listOf(
            valid - "card_type",
            valid - "thread_type",
            valid - "is_special_thread",
            valid + ("thread_type" to 81),
            valid + ("is_special_thread" to 0),
            valid + ("card_type" to "question_good_extra"),
        )) {
            assertSame(invalid.toString(), CustomPostFilterMatcher.KEEP,
                CustomPostFilterMatcher.decideByFeedHeadParams(invalid, rules(help = true)))
        }
        assertFalse(CustomPostFilterMatcher.decideByFeedHeadParams(
            mapOf("card_type" to "normal", "thread_type" to "0", "is_special_thread" to "0",
                "title" to "求助：这个问题怎么处理？"),
            rules(help = true),
        ).blocked)
        assertTrue(CustomPostFilterMatcher.decideByTemplateKey("feed_input_guide", rules(help = true)).blocked)
        assertFalse(CustomPostFilterMatcher.decideByTemplateKey("feed_input_guide", rules()).blocked)
    }

    @Test
    fun forumHelpRuleUsesForumStructuredMarkersWithoutAffectingOrdinaryOrHomeRules() {
        val forumHelp = rules(help = true).forForum!!
        val forumOff = rules(vote = true).forForum!!
        val homeHelp = rules(help = true)

        for (params in listOf(
            mapOf("thread_type" to "71", "card_type" to "question"),
            mapOf("thread_type" to "71", "card_type" to "question_good"),
            mapOf("thread_type" to 71, "card_type" to "normal"),
            mapOf("thread_type" to "71"),
            mapOf("thread_type" to "0", "card_type" to "question"),
            mapOf("thread_type" to "0", "card_type" to "question_good"),
            mapOf("thread_type" to "0", "card_type" to "question_feelyou"),
            mapOf("thread_type" to "0", "card_type" to "questionBonusThread"),
        )) {
            val blocked = CustomPostFilterMatcher.decideByFeedHeadParams(params, forumHelp)
            assertTrue(params.toString(), blocked.blocked)
            assertTrue(blocked.reason!!.startsWith("custom_post_type:help:forum:"))
            assertSame(params.toString(), CustomPostFilterMatcher.KEEP,
                CustomPostFilterMatcher.decideByFeedHeadParams(params, forumOff))
            assertSame(params.toString(), CustomPostFilterMatcher.KEEP,
                CustomPostFilterMatcher.decideByFeedHeadParams(params, homeHelp))
        }

        for (kept in listOf(
            mapOf("thread_type" to "0", "card_type" to "normal"),
            mapOf("thread_type" to "0", "card_type" to "normal", "title" to "求助各路大佬"),
            mapOf("thread_type" to "0", "card_type" to "normal", "is_special_thread" to "1"),
            mapOf("thread_type" to "0", "card_type" to "question_extra"),
            mapOf("thread_type" to "75", "card_type" to "normalScore"),
        )) {
            assertSame(kept.toString(), CustomPostFilterMatcher.KEEP,
                CustomPostFilterMatcher.decideByFeedHeadParams(kept, forumHelp))
        }
    }

    @Test
    fun lotteryOnlyReadsTextForLotteryThreadsWithoutABrandMarker() {
        val unreadable = object { override fun toString(): String = error("Unexpected text read") }
        val params = mapOf("title" to unreadable, "abstract" to unreadable)
        val lottery = rules(lottery = true)
        assertSame(CustomPostFilterMatcher.KEEP, CustomPostFilterMatcher.decideByFeedHeadParams(params, lottery))
        val brand = params + ("card_type" to "brandLotteryAd")
        assertTrue(CustomPostFilterMatcher.decideByFeedHeadParams(brand, lottery).blocked)
    }

    @Test
    fun specialCardTypesUseExactFieldsAndIndependentSwitches() {
        assertTrue(CustomPostFilterMatcher.decideByFeedHeadParams(
            mapOf("card_type" to "brandLotteryAd", "thread_type" to "76"),
            rules(lottery = true),
        ).blocked)
        assertTrue(CustomPostFilterMatcher.decideByFeedHeadParams(
            mapOf("thread_type" to "76", "title" to "活动抽奖", "abstract" to "开奖时间 奖品"),
            rules(lottery = true),
        ).blocked)
        assertFalse(CustomPostFilterMatcher.decideByFeedHeadParams(
            mapOf("card_type" to "brandLotteryAd", "thread_type" to "76"),
            rules(),
        ).blocked)
        assertFalse(CustomPostFilterMatcher.decideByFeedHeadParams(
            mapOf("thread_type" to "76", "title" to "普通互动帖子", "abstract" to "角色配队"),
            rules(lottery = true),
        ).blocked)

        assertTrue(CustomPostFilterMatcher.decideByFeedHeadParams(
            mapOf("card_type" to "commentForwardCard", "thread_type" to "81"),
            rules(reply = true),
        ).blocked)
        assertFalse(CustomPostFilterMatcher.decideByFeedHeadParams(
            mapOf("card_type" to "commentForwardCardExtra", "thread_type" to "81"),
            rules(reply = true),
        ).blocked)
        assertFalse(CustomPostFilterMatcher.decideByFeedHeadParams(
            mapOf("card_type" to "commentForwardCard", "thread_type" to "81"),
            rules(),
        ).blocked)
    }

    @Test
    fun templateRulesUseExactKeysAndDoNotLeakAcrossSwitches() {
        val cases = listOf(
            Triple(
                listOf("feed_input_guide", "quest_card_item", "feed_anwser_box"),
                "feed_mount_host",
                rules(help = true),
            ),
            Triple(
                listOf("card_vote", "card_multi_vote", "feed_discuss", "feed_pk"),
                "video",
                rules(vote = true),
            ),
            Triple(
                listOf("feed_origin_mount", "origin_card"),
                "feed_mount_host",
                rules(reply = true),
            ),
            Triple(
                listOf("recommend_info", "hot_card", "hot_topic_card", "multi_thread_card", "template_stub_hot_card", "recommend_topic_card"),
                "hot_topic",
                rules(hot = true),
            ),
            Triple(
                listOf("feed_link_store", "feed_store", "feed_landmine_goods"),
                "feed_link",
                rules(goods = true),
            ),
            Triple(
                listOf("feed_mount_book", "feed_download"),
                "feed_mount_host",
                rules(gameBooking = true),
            ),
            Triple(
                listOf("feed_score", "feed_score_mount"),
                "feedback_score",
                rules(score = true),
            ),
            Triple(
                listOf("live", "live_card", "ala_live_attention"),
                "reply",
                rules(live = true),
            ),
            Triple(
                listOf(
                    "recommend_card_forum_attention",
                    "recommend_card_person_attention",
                    "recommend_card_list",
                    "recommend_forum",
                    "recommend_bar_layout",
                    "sideway_list",
                ),
                "hot_topic_card",
                rules(recommendForum = true),
            ),
        )
        for ((blockedKeys, unrelatedKey, activeRules) in cases) {
            for (key in blockedKeys) {
                assertTrue(key, CustomPostFilterMatcher.decideByTemplateKey(key, activeRules).blocked)
                assertFalse(key, CustomPostFilterMatcher.decideByTemplateKey(key, rules()).blocked)
            }
            assertFalse(unrelatedKey,
                CustomPostFilterMatcher.decideByTemplateKey(unrelatedKey, activeRules).blocked)
            assertFalse(blockedKeys.first() + "_extra",
                CustomPostFilterMatcher.decideByTemplateKey(blockedKeys.first() + "_extra", activeRules).blocked)
        }
        for (preservedKey in listOf("feed_mount_host", "card_reply_mount", "reply", "feedback_score", "feed_top_card")) {
            assertFalse(
                preservedKey,
                CustomPostFilterMatcher.decideByTemplateKey(
                    preservedKey,
                    rules(
                        help = true,
                        vote = true,
                        reply = true,
                        hot = true,
                        goods = true,
                        gameBooking = true,
                        score = true,
                        live = true,
                        recommendForum = true,
                    ),
                ).blocked,
            )
        }
    }

    @Test
    fun userAndModelScoreRulesPreserveExactBusinessFieldSemantics() {
        val userRules = rules(userIds = setOf("123", "9007199254740993"))
        for (uid in listOf("123", " 00123 ", 123, 123L, "9007199254740993", 9007199254740993L)) {
            assertTrue("uid=$uid", CustomPostFilterMatcher.decideByFeedHeadParams(
                mapOf("user_id" to uid),
                userRules,
            ).blocked)
        }
        for (uid in listOf(null, "", "0", "12", "1234", "9123", "123.0", "-123", "123 456",
            "9007199254740992")) {
            assertSame("uid=$uid", CustomPostFilterMatcher.KEEP,
                CustomPostFilterMatcher.decideByFeedHeadParams(mapOf("user_id" to uid), userRules))
        }
        assertSame(CustomPostFilterMatcher.KEEP, CustomPostFilterMatcher.decideByFeedHeadParams(
            mapOf("uid" to "123", "author_id" to "123", "thread_id" to "123"),
            userRules,
        ))

        val modelRules = rules(thresholds = listOf(ModelScoreSettings.ModelScoreThreshold("msd_score", 0.5)))
        val below = CustomPostFilterMatcher.decideByFeedHeadParams(mapOf("extra" to "msd_score:0.2"), modelRules)
        val above = CustomPostFilterMatcher.decideByFeedHeadParams(mapOf("extra" to "msd_score:0.8"), modelRules)
        assertTrue(below.blocked)
        assertFalse(above.blocked)
        assertEquals(0.8, above.modelScores!!.getValue("msd_score"), 0.0)
    }

    @Test
    fun contentKeywordRuleMatchesTitleOrAbstractCaseInsensitivelyInHomeAndForum() {
        val homeRules = rules(contentKeywords = KeywordRules.parse("spoiler,推广"))
        val forumRules = homeRules.forForum!!
        assertTrue(forumRules.contentKeyword)

        for (active in listOf(homeRules, forumRules)) {
            val titleHit = CustomPostFilterMatcher.decideByFeedHeadParams(
                mapOf("title" to "Latest SPOILER discussion", "abstract" to "ordinary body"),
                active,
            )
            assertTrue(titleHit.blocked)
            assertEquals("custom_post_type:content_keyword:field=title,hit=spoiler", titleHit.reason)

            val abstractHit = CustomPostFilterMatcher.decideByFeedHeadParams(
                mapOf("title" to "日常分享", "abstract" to "内含推广链接"),
                active,
            )
            assertTrue(abstractHit.blocked)
            assertEquals("custom_post_type:content_keyword:field=abstract,hit=推广", abstractHit.reason)

            assertSame(
                CustomPostFilterMatcher.KEEP,
                CustomPostFilterMatcher.decideByFeedHeadParams(
                    mapOf("title" to "普通讨论", "abstract" to "正常内容"),
                    active,
                ),
            )
        }
        assertSame(
            CustomPostFilterMatcher.KEEP,
            CustomPostFilterMatcher.decideByFeedHeadParams(
                mapOf("title" to "Latest SPOILER discussion"),
                rules(),
            ),
        )
    }

    @Test
    fun regexFindsWithinEachFieldWithOriginalCaseAndForumNamesStayHomeOnly() {
        val home = rules(contentKeywords = KeywordRules.parse("", "加[._ ]{1,3}群\n^SPAM$"))
            .copy(forumKeywords = KeywordRules.parse("", "(?-i)^Foo[0-9]+$"))
        val forum = home.forForum!!
        fun decide(active: CustomPostFilterRules, vararg fields: Pair<String, String>) =
            CustomPostFilterMatcher.decideByFeedHeadParams(mapOf(*fields), active)

        assertTrue(decide(home, "forum_name" to "Foo42").blocked)
        assertFalse(decide(home, "forum_name" to "foo42").blocked)
        assertFalse(decide(forum, "forum_name" to "Foo42").blocked)
        for (active in listOf(home, forum)) {
            assertTrue(decide(active, "title" to "来加._群啦").blocked)
            assertTrue(decide(active, "abstract" to "spam").blocked)
            assertFalse(decide(active, "title" to "SP", "abstract" to "AM").blocked)
            assertFalse(decide(active, "title" to "正常", "abstract" to "spam讨论").blocked)
        }
    }

    private fun rules(
        thresholds: List<ModelScoreSettings.ModelScoreThreshold> = emptyList(),
        hot: Boolean = false,
        live: Boolean = false,
        lottery: Boolean = false,
        recommendForum: Boolean = false,
        reply: Boolean = false,
        vote: Boolean = false,
        goods: Boolean = false,
        gameBooking: Boolean = false,
        score: Boolean = false,
        help: Boolean = false,
        contentKeywords: KeywordRules = KeywordRules.EMPTY,
        userIds: Set<String> = emptySet(),
    ) = CustomPostFilterRules(
        vote = vote,
        video = false,
        reply = reply,
        hot = hot,
        goods = goods,
        gameBooking = gameBooking,
        help = help,
        score = score,
        lottery = lottery,
        live = live,
        recommendForum = recommendForum,
        unfollowedForum = false,
        forumKeywords = KeywordRules.EMPTY,
        contentKeywords = contentKeywords,
        userId = userIds.isNotEmpty(),
        userIds = userIds,
        modelScore = thresholds.isNotEmpty(),
        modelScoreThresholds = thresholds,
    )
}
