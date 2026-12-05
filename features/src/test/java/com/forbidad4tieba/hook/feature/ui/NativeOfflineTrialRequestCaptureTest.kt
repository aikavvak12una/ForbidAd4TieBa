package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class NativeOfflineTrialRequestCaptureTest {
    private val visit = NativeOfflineTrialRequestCapture.Visit(1L, "1001")

    @Test
    fun interleavedHotResponsesRetainTheirOwnAllAndAuthorRequestContexts() {
        val captures = NativeOfflineTrialRequestCapture()
        val allModel = Any()
        val authorModel = Any()
        val allRequest = request(onlyAuthor = false)
        val authorRequest = request(onlyAuthor = true).copy(pageNumber = 2)
        val all = requireNotNull(captures.begin(allModel, visit, allRequest))
        val author = requireNotNull(captures.begin(authorModel, visit, authorRequest))

        assertSame(author, captures.complete(authorModel, 0, accepted = true) { true })
        assertSame(all, captures.complete(allModel, 0, accepted = true) { true })
        assertSame(allRequest, all.request)
        assertSame(authorRequest, author.request)
        assertNull(captures.complete(allModel, 0, accepted = true) { true })
        assertNull(captures.complete(authorModel, 0, accepted = true) { true })
    }

    @Test
    fun ticketRemainsCompletableAfterBeginReturns() {
        val captures = NativeOfflineTrialRequestCapture()
        val model = Any()
        val returned = captures.begin(model, visit, request())

        assertNotNull(returned)
        assertSame(returned, captures.complete(model, 0, accepted = true) { true })
    }

    @Test
    fun ignoredSuccessRetainsTicketUntilAcceptedSuccessWithoutEvaluatingReadiness() {
        val captures = NativeOfflineTrialRequestCapture()
        val model = Any()
        assertNull(captures.peek(model))
        val ticket = requireNotNull(captures.begin(model, visit, request()))
        assertSame(ticket, captures.peek(model))

        assertNull(captures.complete(model, 0, accepted = false) { error("Ignored notification must not read readiness") })
        assertSame(ticket, captures.peek(model))

        var readinessReads = 0
        assertSame(ticket, captures.complete(model, 0, accepted = true) { readinessReads++; true })
        assertEquals(1, readinessReads)
        assertNull(captures.peek(model))
    }

    @Test
    fun repeatedBeginInvalidatesTheOriginalPendingRequestAndRejectsRebinding() {
        val captures = NativeOfflineTrialRequestCapture()
        val model = Any()
        assertNotNull(captures.begin(model, visit, request()))

        assertNull(captures.begin(model, visit, request(onlyAuthor = true)))
        assertNull(captures.complete(model, 0, accepted = true) { true })
        assertNull(captures.begin(model, visit.copy(generation = 2L), request()))
    }

    @Test
    fun concurrentBeginsForTheSameModelLeaveNoCompletableRequest() {
        val captures = NativeOfflineTrialRequestCapture()
        val model = Any()
        val worker = Executors.newFixedThreadPool(2)
        val ready = CountDownLatch(2)
        val release = CountDownLatch(1)
        try {
            val attempts = List(2) { index ->
                worker.submit<NativeOfflineTrialRequestCapture.Ticket?> {
                    ready.countDown()
                    check(release.await(5, TimeUnit.SECONDS))
                    captures.begin(model, visit, request(onlyAuthor = index == 1))
                }
            }
            check(ready.await(5, TimeUnit.SECONDS))
            release.countDown()

            assertEquals(1, attempts.map { it.get(5, TimeUnit.SECONDS) }.count { it != null })
            assertNull(captures.complete(model, 0, accepted = true) { true })
        } finally {
            release.countDown()
            worker.shutdownNow()
        }
    }

    @Test
    fun failureTimeoutAndUnreadyNotificationsConsumeTheModelBeforeLateSuccess() {
        val captures = NativeOfflineTrialRequestCapture()
        for ((resultCode, ready) in listOf(-2 to true, -3 to true, 0 to false)) {
            val model = Any()
            assertNotNull(captures.begin(model, visit, request()))

            assertNull(captures.complete(model, resultCode, accepted = true) { ready })
            assertNull(captures.complete(model, 0, accepted = true) { true })
            assertNull(captures.begin(model, visit, request()))
        }
    }

    @Test
    fun untrackedAndFailedNotificationsDoNotEvaluateReadiness() {
        val captures = NativeOfflineTrialRequestCapture()
        val model = Any()
        assertNull(captures.complete(model, 0, accepted = true) { error("Untracked notification must not read readiness") })
        val ticket = requireNotNull(captures.begin(model, visit, request()))
        var reads = 0
        assertSame(ticket, captures.complete(model, 0, accepted = true) { reads++; true })
        assertEquals(1, reads)
        assertNull(captures.complete(model, 0, accepted = true) { error("Repeated notification must not read readiness") })

        for (resultCode in listOf(-2, -3)) {
            val failedModel = Any()
            assertNotNull(captures.begin(failedModel, visit, request()))
            assertNull(captures.complete(failedModel, resultCode, accepted = false) { error("Failed notification must not read readiness") })
            assertNull(captures.complete(failedModel, 0, accepted = true) { error("Late notification must not read readiness") })
        }
    }

    @Test
    fun capacityRejectionRemainsOneShotAfterAnotherModelReleasesItsSlot() {
        val captures = NativeOfflineTrialRequestCapture()
        val models = List(32) { Any() }
        models.forEach { assertNotNull(captures.begin(it, visit, request())) }
        val rejected = Any()
        assertNull(captures.begin(rejected, visit, request()))

        assertNotNull(captures.complete(models.first(), 0, accepted = true) { true })
        assertNull(captures.begin(rejected, visit, request()))
        val replacement = Any()
        val ticket = requireNotNull(captures.begin(replacement, visit, request()))
        assertSame(ticket, captures.complete(replacement, 0, accepted = true) { true })
    }

    @Test
    fun abortRequiresTheIdenticalTicketAndAnAbortedModelCannotBeReused() {
        val captures = NativeOfflineTrialRequestCapture()
        val model = Any()
        val ticket = requireNotNull(captures.begin(model, visit, request()))
        captures.abort(model, ticket.copy())
        assertSame(ticket, captures.complete(model, 0, accepted = true) { true })

        val abortedModel = Any()
        val aborted = requireNotNull(captures.begin(abortedModel, visit, request()))
        captures.abort(abortedModel, ticket)
        captures.abort(abortedModel, aborted)
        assertNull(captures.complete(abortedModel, 0, accepted = true) { true })
        assertNull(captures.begin(abortedModel, visit, request()))
        assertNotNull(captures.begin(Any(), visit, request()))
    }

    @Test
    fun visitExitClearsOnlyItsGenerationAndKeepsOldModelsNonReusable() {
        val captures = NativeOfflineTrialRequestCapture()
        val previousModel = Any()
        val currentModel = Any()
        val currentVisit = visit.copy(generation = 2L)
        assertNotNull(captures.begin(previousModel, visit, request()))
        val current = requireNotNull(captures.begin(currentModel, currentVisit, request()))

        captures.clear(visit.generation)

        assertNull(captures.complete(previousModel, 0, accepted = true) { true })
        assertNull(captures.begin(previousModel, currentVisit, request()))
        assertSame(current, captures.complete(currentModel, 0, accepted = true) { true })
        assertNotNull(captures.begin(Any(), currentVisit, request()))
    }

    @Test
    fun onlyFullRequestsForTheVisitsThreadCanBegin() {
        val captures = NativeOfflineTrialRequestCapture()
        val adxModel = Any()
        val otherThreadModel = Any()
        assertNull(captures.begin(adxModel, visit, request().copy(kind = NativeOfflineTrialReloadTargets.Kind.ADX)))
        assertNull(captures.begin(otherThreadModel, visit, request().copy(threadId = "2002")))
        val adxAfterScopeChange = requireNotNull(captures.begin(adxModel, visit, request()))
        val otherThreadAfterScopeChange = requireNotNull(captures.begin(otherThreadModel, visit, request()))
        assertSame(adxAfterScopeChange, captures.complete(adxModel, 0, accepted = true) { true })
        assertSame(otherThreadAfterScopeChange, captures.complete(otherThreadModel, 0, accepted = true) { true })
        val model = Any()
        val ticket = requireNotNull(captures.begin(model, visit, request()))
        assertSame(ticket, captures.complete(model, 0, accepted = true) { true })
    }

    @Test
    fun hostEqualityAndHashCodeAreNeverUsedForTrackingOrInvalidation() {
        val captures = NativeOfflineTrialRequestCapture()
        val firstModel = HostModel()
        val secondModel = HostModel()
        val first = requireNotNull(captures.begin(firstModel, visit, request()))
        assertNotNull(captures.begin(secondModel, visit, request()))
        captures.abort(firstModel, first.copy())
        assertSame(first, captures.complete(firstModel, 0, accepted = true) { true })
        assertNull(captures.begin(secondModel, visit, request(onlyAuthor = true)))
        assertNull(captures.complete(secondModel, 0, accepted = true) { true })
        captures.clear(visit.generation)
        assertNull(captures.begin(firstModel, visit, request()))
    }

    private fun request(onlyAuthor: Boolean = false) = NativeOfflineTrialReloadTargets.ReloadRequest(
        kind = NativeOfflineTrialReloadTargets.Kind.FULL,
        threadId = visit.threadId,
        pageTag = null,
        sortMode = NativeOfflineTrialTargets.SortMode.HOT,
        onlyAuthor = onlyAuthor,
        isExplicitPagination = false,
    )

    private class HostModel {
        override fun equals(other: Any?): Boolean = error("Host equals must not be called")

        override fun hashCode(): Int = error("Host hashCode must not be called")
    }
}
