package com.forbidad4tieba.hook.feature.ui

import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeOfflineTrialReloadOwnershipTest {
    @Test
    fun anUntaggedCarrierKeepsItsOnePageAcrossThreadsWithoutMatchingTheSamePostOnAnotherPage() {
        val ownership = NativeOfflineTrialReloadOwnership<Any>()
        val onlinePage = Any()
        val replicaPage = Any()
        val visit = NativeOfflineTrialRequestCapture.Visit(1, "123")
        val online = NativeOfflineTrialReloadOwnership.Origin(onlinePage, visit)
        val replica = NativeOfflineTrialReloadOwnership.Origin(replicaPage, null)
        val onlineRequest = Carrier("123")
        val replicaRequest = Carrier("123")
        val unrelatedRequest = Carrier("123")

        ownership.within(online) { ownership.remember(onlineRequest) }
        ownership.within(replica) { ownership.remember(replicaRequest) }
        val result = FutureTask {
            ownership.remember(unrelatedRequest)
            listOf(ownership.find(onlineRequest), ownership.find(replicaRequest), ownership.find(unrelatedRequest))
        }
        Thread(result).start()
        val (collected, replayed, unrelated) = result.get(2, TimeUnit.SECONDS)
        assertSame(onlinePage, collected?.page)
        assertSame(visit, collected?.visit)
        assertFalse(requireNotNull(collected).isReplica)
        assertSame(replicaPage, replayed?.page)
        assertTrue(requireNotNull(replayed).isReplica)
        assertNull(unrelated)
    }

    @Test
    fun aKnownReplicaRequestCannotBeReboundByPageRecreationAndNestedUnownedWorkDoesNotInheritIt() {
        val ownership = NativeOfflineTrialReloadOwnership<Any>()
        val originalPage = Any()
        val newPage = Any()
        val original = NativeOfflineTrialReloadOwnership.Origin(originalPage, null)
        val replacement = NativeOfflineTrialReloadOwnership.Origin(newPage, null)
        val pending = Carrier("123")
        val unrelated = Carrier("123")
        val fresh = Carrier("123")
        val outside = Carrier("123")
        val failure = IllegalStateException("host failure")

        val actual = runCatching {
            ownership.within(original) {
                ownership.within(null) { ownership.remember(unrelated) }
                ownership.remember(pending)
                throw failure
            }
        }.exceptionOrNull()
        ownership.remember(outside)
        ownership.within(replacement) {
            ownership.remember(pending)
            ownership.remember(fresh)
        }

        assertSame(failure, actual)
        assertSame(originalPage, ownership.find(pending)?.page)
        assertSame(newPage, ownership.find(fresh)?.page)
        assertNull(ownership.find(unrelated))
        assertNull(ownership.find(outside))
    }

    private class Carrier(private val post: String) {
        override fun equals(other: Any?): Boolean = error("Host equality must not be called: $post")

        override fun hashCode(): Int = error("Host hashing must not be called: $post")
    }
}
