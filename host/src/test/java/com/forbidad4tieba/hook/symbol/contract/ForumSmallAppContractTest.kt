package com.forbidad4tieba.hook.symbol.contract

import com.forbidad4tieba.hook.symbol.model.ForumPageAdSymbolReadiness
import com.forbidad4tieba.hook.symbol.model.HookSymbols
import com.forbidad4tieba.hook.symbol.model.buildHookSymbols
import com.forbidad4tieba.hook.symbol.status.HookPointState
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@Suppress("UNUSED_PARAMETER")
class ForumSmallAppContractTest {
    private val loader = javaClass.classLoader!!

    @Test fun smallAppNavRestoresVerifiedGuideMembersAndRejectsAliasedMethods() {
        val valid = buildHookSymbols {
            this[ForumPageAdContract.forumSmallAppGuideClass] = GuideFixture::class.java.name
            this[ForumPageAdContract.forumSmallAppIsAiAppMethod] = "isAiApp"
            this[ForumPageAdContract.forumSmallAppHasGuideMethod] = "hasGuide"
            this[ForumPageAdContract.forumSmallAppGuideCategoryField] = "category"
        }
        val copy = requireNotNull(HookSymbols.fromJson(valid.toJson()))
        assertTrue(ForumPageAdSymbolReadiness.evaluate(copy).smallAppNav)
        val restored = requireNotNull(ForumPageAdContract.resolveForumSmallAppNavTargets(loader, copy))
        assertEquals("isAiApp", restored.isAiAppMethod.name)
        assertEquals("hasGuide", restored.hasGuideMethod.name)
        assertEquals("category", restored.guideCategoryField.name)
        assertTrue(ForumPageAdContract.isCacheValid(copy, loader))
        assertEquals(
            HookPointState.FOUND,
            ForumPageAdContract.points(copy).single { it.name == "ForumPageAdBlockHook.SmallAppNav" }.state,
        )

        val aliased = buildHookSymbols {
            this[ForumPageAdContract.forumSmallAppGuideClass] = GuideFixture::class.java.name
            this[ForumPageAdContract.forumSmallAppIsAiAppMethod] = "isAiApp"
            this[ForumPageAdContract.forumSmallAppHasGuideMethod] = "isAiApp"
            this[ForumPageAdContract.forumSmallAppGuideCategoryField] = "category"
        }
        assertNull(ForumPageAdContract.resolveForumSmallAppNavTargets(loader, aliased))
        assertFalse(ForumPageAdContract.isCacheValid(aliased, loader))
    }

    @Test fun smallAppCardRestoresIndependentFastAndSlowDispatchersAndValidatesEveryCachedEntry() {
        val owner = CardDispatchFixture::class.java.name
        val webView = WebViewFixture::class.java.name
        val both = buildHookSymbols {
            this[ForumPageAdContract.forumSmallAppCardFastMethod] = "$owner#dispatchFast"
            this[ForumPageAdContract.forumSmallAppCardSlowMethod] = "$owner#dispatchSlow"
        }
        assertTrue(ForumPageAdSymbolReadiness.evaluate(both).smallAppCard)
        assertEquals(
            listOf("dispatchFast", "dispatchSlow"),
            ForumPageAdContract.resolveForumSmallAppCardMethods(loader, both, webView).map { it.name },
        )
        assertTrue(ForumPageAdContract.isForumPageSmallAppCardPathValid(both, loader, webView))
        assertEquals(
            HookPointState.FOUND,
            ForumPageAdContract.points(both).single { it.name == "ForumPageAdBlockHook.SmallAppCard" }.state,
        )

        val fastOnly = buildHookSymbols {
            this[ForumPageAdContract.forumSmallAppCardFastMethod] = "$owner#dispatchFast"
        }
        assertNotNull(ForumPageAdContract.resolveForumSmallAppCardMethods(loader, fastOnly, webView).singleOrNull())
        assertTrue(ForumPageAdContract.isForumPageSmallAppCardPathValid(fastOnly, loader, webView))

        val corruptedSlow = buildHookSymbols {
            this[ForumPageAdContract.forumSmallAppCardFastMethod] = "$owner#dispatchFast"
            this[ForumPageAdContract.forumSmallAppCardSlowMethod] = "$owner#wrongSignature"
        }
        assertFalse(ForumPageAdContract.isForumPageSmallAppCardPathValid(corruptedSlow, loader, webView))
    }

    class GuideFixture {
        @JvmField var category: String = "bot"
        fun isAiApp(): Boolean = category == "ai_app"
        fun hasGuide(): Boolean = isAiApp()
    }

    class WebViewFixture

    class CardDispatchFixture {
        companion object {
            @JvmStatic fun dispatchFast(webView: WebViewFixture, errorCode: Int, result: JSONObject) = Unit
            @JvmStatic fun dispatchSlow(webView: WebViewFixture, errorCode: Int, result: JSONObject) = Unit
            @JvmStatic fun wrongSignature(webView: WebViewFixture, errorCode: Int, result: String) = Unit
        }
    }
}
