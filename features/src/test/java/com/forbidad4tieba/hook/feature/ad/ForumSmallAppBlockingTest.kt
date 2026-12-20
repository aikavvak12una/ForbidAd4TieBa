package com.forbidad4tieba.hook.feature.ad

import com.forbidad4tieba.hook.InstallState
import com.forbidad4tieba.hook.config.SettingsSnapshot
import com.forbidad4tieba.hook.feature.web.HomeSideBarWebBlockHook
import com.forbidad4tieba.hook.symbol.model.ForumPageAdBlockSymbols
import com.forbidad4tieba.hook.testing.setTestSettings
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ForumSmallAppBlockingTest {
    @Test fun guideOwnerCheckMatchesOnlyAiAppCategory() {
        val field = GuideOwnerFixture::class.java.getDeclaredField("category").apply { isAccessible = true }
        assertTrue(ForumPageAdBlockHook.isSmallAppGuideOwner(GuideOwnerFixture("ai_app"), field))
        assertFalse(ForumPageAdBlockHook.isSmallAppGuideOwner(GuideOwnerFixture("bot"), field))
        assertFalse(ForumPageAdBlockHook.isSmallAppGuideOwner(GuideOwnerFixture(null), field))
        assertFalse(ForumPageAdBlockHook.isSmallAppGuideOwner(null, field))
    }

    @Test fun removesWholeMoreSectionAndKeepsNeighboringForumContent() {
        val section = JSONObject()
            .put("small_card", JSONArray().put(JSONObject().put("title", "SVIP")))
            .put("area_data", JSONArray().put(JSONObject().put("area_type", "aiapps-card")))
        val friends = JSONArray().put(JSONObject())
        val areas = JSONArray().put(JSONObject().put("area_type", "module-card"))
        val result = JSONObject()
            .put("card_activity", section)
            .put("friend_forum", friends)
            .put("area_data", areas)

        ForumPageAdBlockHook.removeMoreSection(result)
        ForumPageAdBlockHook.removeMoreSection(result)

        assertFalse(result.has("card_activity"))
        assertSame(friends, result.getJSONArray("friend_forum"))
        assertSame(areas, result.getJSONArray("area_data"))
    }

    @Test fun removesNestedMoreSectionEvenWhenItOnlyContainsSmallCards() {
        val section = JSONObject().put("small_card", JSONArray().put(JSONObject()))
        val data = JSONObject().put("card_activity", section)
        val result = JSONObject().put("data", data)

        ForumPageAdBlockHook.removeMoreSection(result)

        assertSame(data, result.getJSONObject("data"))
        assertFalse(data.has("card_activity"))
    }

    @Test fun eitherMoreDispatcherCanFilterAloneAndRetryKeepsTheWorkingCallback() {
        val methods = listOf("fast", "slow").map { name ->
            Dispatch::class.java.getDeclaredMethod(name, Any::class.java, Int::class.javaPrimitiveType, JSONObject::class.java)
        }
        val targets = ForumPageAdBlockSymbols(null, emptyList(), null, emptyList(), null, null, null, null, null, null,
            smallAppCardDispatchMethods = methods)
        for (failed in methods) withAdRuntime(ForumPageAdBlockHook) { api ->
            setTestSettings(SettingsSnapshot.bootstrap().copy(isAdBlockEnabled = true, isForumPageAdBlockEnabled = true))
            api.failInstall.add(failed)
            val result = ForumPageAdBlockHook.hook(targets)
            assertEquals(InstallState.PARTIAL, result.state)
            assertEquals(1, result.installedCount)
            val other = methods.single { it != failed }
            val callback = api.callbacks.getValue(other)
            val payload = JSONObject().put("card_activity", JSONObject()).put("neighbor", 1)
            assertEquals(1, callback.call(listOf(null, 0, payload)) {
                assertFalse(payload.has("card_activity"))
                payload.getInt("neighbor")
            })
            api.failInstall.clear()
            assertEquals(methods.size, ForumPageAdBlockHook.hook(targets).installedCount)
            assertSame(callback, api.callbacks[other])
            assertTrue(failed in api.callbacks)
            setTestSettings(SettingsSnapshot.bootstrap().copy(isForumPageAdBlockEnabled = false))
            assertEquals("host", callback.call(null) { "host" })
        }
    }

    @Test fun sidebarHideScriptTargetsSmallAppWrapper() {
        assertTrue(HomeSideBarWebBlockHook.HIDE_SIDE_BAR_BLOCKS_JS.contains("rootSelector + ' .aiapps-wrapper'"))
    }

    private interface Dispatch {
        fun fast(page: Any, code: Int, data: JSONObject)
        fun slow(page: Any, code: Int, data: JSONObject)
    }

    class GuideOwnerFixture(@JvmField val category: String?)
}
