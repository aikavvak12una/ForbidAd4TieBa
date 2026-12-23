package com.forbidad4tieba.hook.feature.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeOfflineOriginalRequestsTest {
    @Test
    fun cachedRenderHasNoTicketAndAnExplicitClickCompletesOnlyOnceAfterLoading() {
        val requests = NativeOfflineOriginalRequests<Any>()
        val photo = Any()
        val binding = Any()
        assertNull(requests.pending(photo))

        val request = requests.begin(photo, binding, 20_000)
        assertFalse(requests.complete(photo, request, binding, loaded = false))
        assertSame(request, requests.pending(photo))
        assertTrue(requests.complete(photo, request, binding, loaded = true))
        assertFalse(requests.complete(photo, request, binding, loaded = true))
    }

    @Test
    fun recycledPhotoAndLateCompletionCannotPublishTheWrongClick() {
        val requests = NativeOfflineOriginalRequests<Any>()
        val photo = Any()
        val earlier = Any()
        val later = Any()
        val oldRequest = requests.begin(photo, earlier, 10_000)
        val newRequest = requests.begin(photo, later, 20_000)

        assertFalse(requests.complete(photo, oldRequest, earlier, loaded = true))
        requests.abandon(photo, oldRequest)
        assertSame(newRequest, requests.pending(photo))
        assertFalse(requests.complete(photo, newRequest, earlier, loaded = true))
        assertNull(requests.pending(photo))
    }

    @Test
    fun autoAndHighQualityStartSignalsForSameBindingCompleteOnce() {
        val requests = NativeOfflineOriginalRequests<Any>()
        val photo = Any()
        val binding = Any()
        val fromAuto = requests.begin(photo, binding, 10_000)
        val fromDirectStart = requests.begin(photo, binding, 10_005)

        assertSame(fromDirectStart, requests.pending(photo))
        assertFalse(requests.complete(photo, fromAuto, binding, loaded = true))
        assertTrue(requests.complete(photo, fromDirectStart, binding, loaded = true))
        assertNull(requests.pending(photo))
    }
}
