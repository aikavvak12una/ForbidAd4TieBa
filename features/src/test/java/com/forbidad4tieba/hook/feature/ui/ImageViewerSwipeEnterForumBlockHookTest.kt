package com.forbidad4tieba.hook.feature.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Test

class ImageViewerSwipeEnterForumBlockHookTest {
    @Test
    fun filterUrlDataRemovesTailPageSentinelsAndDetachesFromCallerList() {
        val callerList = arrayListOf(
            "https://imgsa.baidu.com/forum/pic/item/1.jpg",
            "file:///storage/emulated/0/tieba/2.png",
            "#Nad=ext_ad_payload",
            "####mLiveRoomPageProvider_12345",
        )

        val filtered = ImageViewerSwipeEnterForumBlockHook.filterUrlData(callerList)

        assertEquals(
            listOf(
                "https://imgsa.baidu.com/forum/pic/item/1.jpg",
                "file:///storage/emulated/0/tieba/2.png",
            ),
            filtered,
        )
        assertNotSame(callerList, filtered)

        // Subsequent in-place sentinel injection into the caller list must not leak into the adapter copy.
        callerList.add("####mLiveRoomPageProvider_late")
        callerList.add("#Nad=late_ad")
        assertEquals(2, filtered.size)
    }
}
