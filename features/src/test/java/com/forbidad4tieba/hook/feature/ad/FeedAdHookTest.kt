package com.forbidad4tieba.hook.feature.ad

import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.config.SettingsSnapshot
import com.forbidad4tieba.hook.symbol.model.CustomPostCardFilterSymbols
import com.forbidad4tieba.hook.symbol.model.FeedAdSymbols
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.util.LinkedList

class FeedAdHookTest {
    @Test
    fun homepageVideoRuleDoesNotFilterForumOrComponentLists() {
        withSettings(SettingsSnapshot.bootstrap().copy(
            isFeedAdBlockEnabled = true,
            isCustomPostFilterEnabled = true,
            isPostVideoFilterEnabled = true,
        )) {
            val video = Card("staggered_video")
            val ad = Card("ad_card_video")
            val input = listOf(video, ad)
            assertEquals(emptyList<Any>(), filter(input, customFilter, HomeAdapter()))
            assertEquals(listOf(video), filter(input, customFilter, ForumAdapter()))
            assertEquals(listOf(video), filter(input, customFilter, ComponentAdapter()))
            assertEquals(listOf(video, ad), input)
        }
    }

    @Test
    fun nonHomeListsSkipCustomKeyReadsAndMissingScopeKeepsAdFiltering() {
        val settings = SettingsSnapshot.bootstrap().copy(isCustomPostFilterEnabled = true, isPostVideoFilterEnabled = true)
        withSettings(settings) {
            val video = Card("staggered_video")
            val input = listOf(video)
            for (adapter in listOf(ForumAdapter(), ComponentAdapter(), null)) {
                assertSame(input, filter(input, customFilter, adapter))
            }
            assertEquals(0, video.keyReads)
        }
        withSettings(settings.copy(isFeedAdBlockEnabled = true)) {
            val video = Card("staggered_video")
            val ad = Card("ad_card_video")
            assertEquals(listOf(video), filter(listOf(video, ad), customFilter, HomeAdapter(), null))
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

    private fun filter(input: List<*>, custom: CustomPostCardFilterSymbols?, adapter: Any? = HomeAdapter(), scope: Class<*>? = HomeAdapter::class.java): List<*> =
        FeedAdHook.filterList(
            input,
            FeedAdSymbols(
                ComponentAdapter::class.java.getMethod("setList", List::class.java),
                null,
                FeedTemplateFixture::class.java.getMethod("templateKey"),
                custom,
                scope,
            ),
            adapter,
            "feed-ad",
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
    class ForumAdapter : FeedAdapter()

    class Card(
        private val key: String?,
        private val data: CardData = CardData(emptyList()),
    ) : FeedTemplateFixture {
        var keyReads = 0
        override fun templateKey(): String? {
            keyReads++
            return key
        }

        override fun payload() = data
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
