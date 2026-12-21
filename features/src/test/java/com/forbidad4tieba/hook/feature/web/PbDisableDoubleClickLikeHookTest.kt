package com.forbidad4tieba.hook.feature.web

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PbDisableDoubleClickLikeHookTest {
    private val firstFloor = "https://tieba.baidu.com/mo/q/hybrid-main-pb/pb"

    @Test
    fun acceptsFirstFloorBeforeAndAfterHybridRedirect() {
        assertTrue(PbDisableDoubleClickLikeHook.isPbFirstFloorWebUrl("$firstFloor?tid=1024"))
        assertTrue(PbDisableDoubleClickLikeHook.isPbFirstFloorWebUrl("$firstFloor/hybrid"))
        assertTrue(PbDisableDoubleClickLikeHook.isPbFirstFloorWebUrl("$firstFloor/hybrid?tid=1024#top"))
    }

    @Test
    fun rejectsOtherDocumentsAndNestedFirstFloorUrls() {
        for (url in listOf(
            null,
            "about:blank",
            "${firstFloor}Lzl/hybrid",
            "$firstFloor/hybrid/other",
            "$firstFloor/hybridExtra",
            "https://tieba.baidu.com/other?next=$firstFloor/hybrid",
        )) {
            assertFalse(url, PbDisableDoubleClickLikeHook.isPbFirstFloorWebUrl(url))
        }
    }
}
