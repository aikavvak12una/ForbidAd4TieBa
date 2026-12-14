package com.forbidad4tieba.hook.feature.ad

import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.config.KeywordRules
import com.forbidad4tieba.hook.config.SettingsSnapshot
import com.forbidad4tieba.hook.config.ModelScoreSettings
import com.forbidad4tieba.hook.symbol.model.CustomPostCardFilterSymbols
import com.forbidad4tieba.hook.symbol.model.FeedAdSymbols
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.util.LinkedList

class FeedAdHookTest {
    @Test
    fun videoRuleFiltersHomeAndForumButPreservesComponentLists() {
        withSettings(SettingsSnapshot.bootstrap().copy(
            isFeedAdBlockEnabled = true,
            isCustomPostFilterEnabled = true,
            isPostVideoFilterEnabled = true,
        )) {
            val video = Card("staggered_video")
            val ad = Card("ad_card_video")
            val input = listOf(video, ad)
            assertEquals(emptyList<Any>(), filter(input, customFilter, HomeAdapter()))
            assertEquals(emptyList<Any>(), filter(input, customFilter, ForumAdapter()))
            assertEquals(emptyList<Any>(), filter(input, customFilter, ForumAdapter(), scope = null))
            assertEquals(emptyList<Any>(), filter(input, customFilter, HomeAdapter(), forumScope = null))
            assertEquals(listOf(video), filter(input, customFilter, ForumAdapter(), forumScope = null))
            assertEquals(listOf(video), filter(input, customFilter, ComponentAdapter()))
            assertEquals(listOf(video, ad), input)
        }
    }

    @Test
    fun unrelatedListsSkipCustomKeyReadsAndMissingScopesKeepAdFiltering() {
        val settings = SettingsSnapshot.bootstrap().copy(isCustomPostFilterEnabled = true, isPostVideoFilterEnabled = true)
        withSettings(settings) {
            val video = Card("staggered_video")
            val input = listOf(video)
            for (adapter in listOf(ComponentAdapter(), null)) {
                assertSame(input, filter(input, customFilter, adapter))
            }
            assertEquals(0, video.keyReads)
        }
        withSettings(settings.copy(isFeedAdBlockEnabled = true)) {
            val video = Card("staggered_video")
            val ad = Card("ad_card_video")
            assertEquals(listOf(video), filter(listOf(video, ad), customFilter, HomeAdapter(), null, null))
        }
    }

    @Test
    fun forumLiveAndLotteryRulesRemoveWholeCardsAndKeepOrdinaryPosts() {
        withSettings(SettingsSnapshot.bootstrap().copy(
            isCustomPostFilterEnabled = true,
            isPostLiveFilterEnabled = true,
            isPostLotteryFilterEnabled = true,
        )) {
            val live = headCard(mapOf("card_type" to "yyVoiceAdx", "recom_type" to "3", "page_from" to "frs"))
            val lottery = headCard(mapOf("card_type" to "brandLotteryAd", "page_from" to "frs"))
            val post = headCard(mapOf("card_type" to "normal", "recom_type" to "1", "page_from" to "frs"))
            val input = listOf(live, post, lottery)
            assertEquals(listOf(post), filter(input, customFilter, ForumAdapter()))
            assertEquals(listOf(live, post, lottery), input)
        }
    }

    @Test
    fun forumCustomRulesApplyOnlyToHotAndLatestTabsWhileNonTargetTabsKeepContentAndStillBlockAds() {
        val video = Card("staggered_video")
        val help = headCard(mapOf("card_type" to "question", "thread_type" to "71", "page_from" to "frs"))
        val normal = headCard(mapOf("card_type" to "normal", "thread_type" to "0", "page_from" to "frs"))
        val ad = Card("ad_card_video")
        val input = listOf(video, help, normal, ad)

        withSettings(SettingsSnapshot.bootstrap().copy(
            isFeedAdBlockEnabled = true,
            isCustomPostFilterEnabled = true,
            isPostVideoFilterEnabled = true,
            isPostHelpFilterEnabled = true,
        )) {
            assertEquals(listOf(normal), filter(input, customFilter, ForumAdapter(tabId = 1)))
            assertEquals(listOf(normal), filter(input, customFilter, ForumAdapter(tabId = 503)))
            for (nonTargetTabId in listOf(null, 0, 2, 4, 100)) {
                assertEquals(
                    "tabId=$nonTargetTabId",
                    listOf(video, help, normal),
                    filter(input, customFilter, ForumAdapter(tabId = nonTargetTabId)),
                )
            }
            assertEquals(
                listOf(video, help, normal),
                filter(input, customFilter, ForumAdapter(tabId = 1), forumTabIdReader = null),
            )
        }

        withSettings(SettingsSnapshot.bootstrap().copy(
            isCustomPostFilterEnabled = true,
            isPostVideoFilterEnabled = true,
        )) {
            val videoOnly = Card("video")
            val videoTabInput = listOf(videoOnly)
            assertSame(videoTabInput, filter(videoTabInput, customFilter, ForumAdapter(tabId = 4)))
            assertEquals(0, videoOnly.keyReads)
        }
    }

    @Test
    fun helpRuleSplitsHomeAndForumRegularFeedWithoutBlockingTwoColumnHelpTabCards() {
        withSettings(SettingsSnapshot.bootstrap().copy(
            isCustomPostFilterEnabled = true,
            isPostHelpFilterEnabled = true,
        )) {
            val homeHelpNormal = headCard(mapOf("card_type" to "normal", "thread_type" to "0", "is_special_thread" to "1"))
            val homeHelpQuestion = headCard(mapOf("card_type" to "question", "thread_type" to "0", "is_special_thread" to "1"))
            val forumHelp = headCard(mapOf("card_type" to "question", "thread_type" to "71", "page_from" to "frs"))
            val forumNormal = headCard(mapOf("card_type" to "normal", "thread_type" to "0", "title" to "求助各路大佬", "page_from" to "frs"))
            val helpTabWaterfall = Card(
                "common_card",
                CardData(listOf(
                    Component("feed_pic_content", emptyMap()),
                    Component("thread_ext_show", emptyMap()),
                )),
            )
            val input = listOf(homeHelpNormal, homeHelpQuestion, forumHelp, forumNormal, helpTabWaterfall)

            assertEquals(listOf(forumHelp, forumNormal, helpTabWaterfall), filter(input, customFilter, HomeAdapter()))
            assertEquals(listOf(homeHelpNormal, forumNormal, helpTabWaterfall), filter(input, customFilter, ForumAdapter()))
            assertEquals(input, listOf(homeHelpNormal, homeHelpQuestion, forumHelp, forumNormal, helpTabWaterfall))
        }
    }

    @Test
    fun forumIdentityRulesStayHomeOnlyEvenWhenForumCardsCarryRecommendationMarkers() {
        withSettings(SettingsSnapshot.bootstrap().copy(
            isCustomPostFilterEnabled = true,
            isPostUnfollowedForumFilterEnabled = true,
            isPostForumKeywordFilterEnabled = true,
            postForumKeywordList = KeywordRules.parse("测试"),
        )) {
            val post = headCard(mapOf("forum_name" to "测试吧", "forum_is_liked" to "0", "page_from" to "recommend"))
            val input = listOf(post)
            assertSame(input, filter(input, customFilter, ForumAdapter()))
            assertEquals(0, post.keyReads)
            assertEquals(emptyList<Any>(), filter(input, customFilter, HomeAdapter()))
        }
    }

    @Test
    fun forumRecommendCardsAndLiveTemplatesFilterWithoutBlockingOrdinaryPosts() {
        val recommendTargets = customFilter.copy(
            recommendNestedDataMethod = RecommendState::class.java.getMethod("nested"),
            recommendNestedDataListField = NestedData::class.java.getField("items"),
        )
        withSettings(SettingsSnapshot.bootstrap().copy(
            isCustomPostFilterEnabled = true,
            isPostRecommendForumFilterEnabled = true,
            isPostLiveFilterEnabled = true,
        )) {
            val nestedRecommend = Card(
                "sideway_card",
                RecommendState(NestedData(listOf(Component("recommend_card_list", emptyMap())))),
            )
            val nativeForumRecommend = Card("recommend_forum")
            val barRecommend = Card("recommend_bar_layout")
            val liveCard = Card("live_card")
            val embeddedLive = Card("common_card", CardData(listOf(Component("live", emptyMap()))))
            val unrelatedSideway = Card(
                "sideway_card",
                RecommendState(NestedData(listOf(Component("feed_pic", emptyMap())))),
            )
            val ordinaryPost = Card(
                "common_card",
                CardData(listOf(
                    Component("feed_head", mapOf("card_type" to "normal", "page_from" to "frs")),
                    Component("feed_mount_host", emptyMap()),
                    Component("card_reply_mount", emptyMap()),
                    Component("reply", emptyMap()),
                    Component("feedback_score", emptyMap()),
                    Component("hot_topic", emptyMap()),
                )),
            )
            val topPinnedCard = Card("feed_top_card")
            val input = listOf(
                nestedRecommend,
                nativeForumRecommend,
                barRecommend,
                liveCard,
                embeddedLive,
                unrelatedSideway,
                ordinaryPost,
                topPinnedCard,
            )
            assertEquals(listOf(unrelatedSideway, ordinaryPost, topPinnedCard), filter(input, recommendTargets, ForumAdapter()))
            assertEquals(listOf(unrelatedSideway, ordinaryPost, topPinnedCard), filter(input, recommendTargets, HomeAdapter()))
        }
    }

    @Test
    fun forumMountComponentsFilterTargetedPostTypesWithoutBlockingOrdinaryMounts() {
        withSettings(SettingsSnapshot.bootstrap().copy(
            isCustomPostFilterEnabled = true,
            isPostHelpFilterEnabled = true,
            isPostScoreFilterEnabled = true,
            isPostGoodsFilterEnabled = true,
            isPostReplyFilterEnabled = true,
            isPostGameBookingFilterEnabled = true,
        )) {
            val questionCard = Card("common_card", CardData(listOf(Component("quest_card_item", emptyMap()))))
            val answerBoxCard = Card("common_card", CardData(listOf(Component("feed_anwser_box", emptyMap()))))
            val scoreMountCard = Card("common_card", CardData(listOf(Component("feed_score_mount", emptyMap()))))
            val storeCard = Card("common_card", CardData(listOf(Component("feed_store", emptyMap()))))
            val landmineGoodsCard = Card("common_card", CardData(listOf(Component("feed_landmine_goods", emptyMap()))))
            val originCard = Card("common_card", CardData(listOf(Component("origin_card", emptyMap()))))
            val downloadCard = Card("common_card", CardData(listOf(Component("feed_download", emptyMap()))))
            val ordinaryMountedPost = Card(
                "common_card",
                CardData(listOf(
                    Component("feed_head", mapOf("card_type" to "normal", "page_from" to "frs")),
                    Component("feed_mount_host", emptyMap()),
                    Component("card_reply_mount", emptyMap()),
                    Component("feedback_score", emptyMap()),
                )),
            )
            val input = listOf(
                questionCard,
                answerBoxCard,
                scoreMountCard,
                storeCard,
                landmineGoodsCard,
                originCard,
                downloadCard,
                ordinaryMountedPost,
            )
            assertEquals(listOf(ordinaryMountedPost), filter(input, customFilter, ForumAdapter()))
            assertEquals(listOf(ordinaryMountedPost), filter(input, customFilter, HomeAdapter()))
        }
    }

    @Test
    fun forumUserAndAvailableModelScoresApplyWhileMissingScoresAndAuthorsAreKept() {
        withSettings(SettingsSnapshot.bootstrap().copy(
            isCustomPostFilterEnabled = true,
            isPostUserIdFilterEnabled = true,
            postUserIdList = setOf("123"),
            isPostModelScoreFilterEnabled = true,
            postModelScoreThresholds = listOf(ModelScoreSettings.ModelScoreThreshold("msd_score", 0.5)),
            isPostForumKeywordFilterEnabled = true,
            postForumKeywordList = KeywordRules.parse("测试"),
        )) {
            val blockedUser = headCard(mapOf("user_id" to "123"))
            val lowScore = headCard(mapOf("user_id" to "456", "extra" to "msd_score:0.2"))
            val missingScore = headCard(mapOf("user_id" to "456", "forum_name" to "测试吧"))
            val otherModel = headCard(mapOf("extra" to "cdnn_ltr:0.1"))
            val highScore = headCard(mapOf("extra" to "msd_score:0.8"))
            val missingAuthor = headCard(mapOf("card_type" to "normal"))
            assertEquals(listOf(missingScore, otherModel, highScore, missingAuthor), filter(
                listOf(blockedUser, lowScore, missingScore, otherModel, highScore, missingAuthor), customFilter, ForumAdapter(),
            ))
        }
    }

    @Test
    fun sequentialListsPreserveNullsOrderAndIdentityWithoutIndexedReads() {
        val post = Card("feed_card")
        val ad = Card("ad_card_video")
        val input = SequentialList<Any?>(listOf(null, post, ad, null, post))
        val kept = SequentialList<Any?>(listOf(null, post, post))
        val settings = SettingsSnapshot.bootstrap().copy(isFeedAdBlockEnabled = true)
        withSettings(settings) {
            assertEquals(listOf(null, post, null, post), filter(input, null))
            assertSame(kept, filter(kept, null))
        }
        withSettings(settings.copy(isCustomPostFilterEnabled = true, isPostHelpFilterEnabled = true)) {
            assertEquals(listOf(null, post, null, post), filter(input, customFilter))
            assertSame(kept, filter(kept, customFilter))
        }
        assertEquals(listOf(null, post, ad, null, post), input)
    }

    @Test
    fun repeatedAdObjectsAreRemovedEveryTimeButCountedOnceAcrossFilterModes() {
        val context = BlockCountTestContext.create()
        val ad = Card("ad_card_video")
        val post = Card("feed_card")
        val before = BlockCountStats.snapshot(context).adCount
        val settings = SettingsSnapshot.bootstrap().copy(isFeedAdBlockEnabled = true)
        withSettings(settings) {
            assertEquals(listOf(post), filter(listOf(post, ad, ad), null))
            assertEquals(listOf(post), filter(listOf(post, ad), null))
        }
        withSettings(settings.copy(isCustomPostFilterEnabled = true, isPostHelpFilterEnabled = true)) {
            assertEquals(listOf(post), filter(listOf(post, ad), customFilter))
        }
        assertEquals(before + 1, BlockCountStats.snapshot(context).adCount)
    }

    @Test
    fun adTakesPriorityOverMatchingCustomRuleAndOnlyCustomHitsCountPerOccurrence() {
        val context = BlockCountTestContext.create()
        val before = BlockCountStats.snapshot(context)
        val payload = CardData(listOf(Component("feed_head", mapOf("user_id" to "123"))))
        val customPost = Card("feed_card", payload)
        val ad = Card("ad_card_video", payload)
        val settings = SettingsSnapshot.bootstrap().copy(
            isFeedAdBlockEnabled = true,
            isCustomPostFilterEnabled = true,
            isPostUserIdFilterEnabled = true,
            postUserIdList = setOf("123"),
        )

        withSettings(settings) {
            assertEquals(emptyList<Any>(), filter(listOf(customPost, ad, ad, customPost), customFilter))
        }

        val after = BlockCountStats.snapshot(context)
        assertEquals(before.adCount + 1, after.adCount)
        assertEquals(before.customPostCount + 2, after.customPostCount)
        assertEquals(1, ad.keyReads)
    }

    @Test
    fun missingCustomTargetsDoNotDisableTheIndependentAdFilter() {
        withSettings(SettingsSnapshot.bootstrap().copy(
            isFeedAdBlockEnabled = true,
            isCustomPostFilterEnabled = true,
            isPostHelpFilterEnabled = true,
        )) {
            val post = Card("feed_card")
            val feedAd = Card("ad_card_video")
            val input = listOf(post, feedAd)

            assertEquals(listOf(post), filter(input, null))
            assertEquals(listOf(post, feedAd), input)
        }
    }

    @Test
    fun forumAtmosphereRatingFollowsFeedAdSettingWithoutBlockingOtherCards() {
        val post = Card("feed_card")
        val rating = Card("bawu_score_card")
        val survey = Card("nps_card")
        val input = listOf(post, rating, survey)
        val strategyOnly = SettingsSnapshot.bootstrap().copy(isStrategyAdBlockEnabled = true)

        withSettings(strategyOnly) {
            assertSame(input, filter(input, null))
        }
        withSettings(strategyOnly.copy(isFeedAdBlockEnabled = true)) {
            assertEquals(listOf(post, survey), filter(input, null))
        }
    }

    @Test
    fun strategyAndCustomRulesShareOnePassWithoutCrossEnabling() {
        withSettings(SettingsSnapshot.bootstrap().copy(
            isStrategyAdBlockEnabled = true,
            isCustomPostFilterEnabled = true,
            isPostHelpFilterEnabled = true,
        )) {
            val post = Card("feed_card")
            val banner = Card("recommend_banner")
            val help = Card(
                "feed_card",
                CardData(listOf(Component(
                    "feed_head",
                    mapOf(
                        "card_type" to "question_good",
                        "thread_type" to "0",
                        "is_special_thread" to "1",
                    ),
                ))),
            )
            val feedAd = Card("ad_card_video")
            val input = listOf(post, banner, help, feedAd)

            assertEquals(listOf(post, feedAd), filter(input, customFilter))
            assertEquals(listOf(post, banner, help, feedAd), input)
            input.forEach { assertEquals(1, it.keyReads) }

            val disabled = Card("recommend_banner")
            withSettings(SettingsSnapshot.bootstrap()) {
                val disabledInput = listOf(disabled)
                assertSame(disabledInput, filter(disabledInput, customFilter))
                assertEquals(0, disabled.keyReads)
            }
        }
    }

    private fun headCard(params: Map<String, String>) = Card("common_card", CardData(listOf(Component("feed_head", params))))

    private fun filter(
        input: List<*>,
        custom: CustomPostCardFilterSymbols?,
        adapter: Any? = HomeAdapter(),
        scope: Class<*>? = HomeAdapter::class.java,
        forumScope: Class<*>? = ForumAdapter::class.java,
        forumTabIdReader: ((Any) -> Int?)? = { (it as? ForumAdapter)?.tabId },
    ): List<*> =
        FeedAdHook.filterList(
            input,
            FeedAdSymbols(
                ComponentAdapter::class.java.getMethod("setList", List::class.java),
                null,
                FeedTemplateFixture::class.java.getMethod("templateKey"),
                custom,
                scope,
                forumScope,
                forumTabIdReader,
            ),
            adapter,
        )

    private fun withSettings(settings: SettingsSnapshot, block: () -> Unit) {
        val field = ConfigManager::class.java.getDeclaredField("settingsSnapshot").apply { isAccessible = true }
        val original = field.get(ConfigManager)
        try {
            field.set(ConfigManager, settings)
            block()
        } finally {
            field.set(ConfigManager, original)
        }
    }

    private val customFilter = feedFilterFixture(CardData::class.java, Component::class.java)

    open class ComponentAdapter { fun setList(items: List<*>) = Unit }
    open class FeedAdapter : ComponentAdapter()
    class HomeAdapter : FeedAdapter()
    class ForumAdapter(val tabId: Int? = 1) : FeedAdapter()

    class Card(
        private val key: String?,
        private val data: Any = CardData(emptyList()),
    ) : FeedTemplateFixture {
        var keyReads = 0
        override fun templateKey(): String? {
            keyReads++
            return key
        }

        override fun payload() = data
    }

    class NestedData(@JvmField val items: List<Component>)
    class RecommendState(private val nestedData: NestedData) {
        fun nested(): NestedData = nestedData
    }

    class CardData(@JvmField val dataList: List<Component>)
    private class SequentialList<T>(items: Collection<T>) : LinkedList<T>(items) {
        override fun get(index: Int): T = error("Sequential lists must be traversed by iterator")
    }

    class Component(
        private val key: String,
        @JvmField val params: Map<String, String>,
    ) : FeedTemplateFixture {
        override fun templateKey() = key
    }
}
