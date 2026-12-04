package com.forbidad4tieba.hook.feature.ad

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentBlockedAdsTest {
    @Test
    fun identityDeduplicationNeverCallsMutableHostEquality() {
        val counted = RecentBlockedAds()
        val first = HostItem()
        assertTrue(counted.add(first))
        assertFalse(counted.add(first))
        assertTrue(counted.add(HostItem()))
    }

    @Test
    fun oldIdentitiesLeaveTheBoundedWindowWithoutEvictingRecentDuplicates() {
        val counted = RecentBlockedAds(capacity = 2)
        val first = Any()
        val second = Any()
        val third = Any()
        assertTrue(counted.add(first))
        assertTrue(counted.add(second))
        assertFalse(counted.add(first))
        assertTrue(counted.add(third))
        assertFalse(counted.add(second))
        assertTrue(counted.add(first))
    }

    private class HostItem {
        override fun equals(other: Any?): Boolean = error("Host equality is not a counting identity")
        override fun hashCode(): Int = error("Host hash codes can change")
    }
}
