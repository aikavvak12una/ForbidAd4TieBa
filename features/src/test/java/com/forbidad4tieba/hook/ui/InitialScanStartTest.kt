package com.forbidad4tieba.hook.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InitialScanStartTest {
    private val queue = mutableListOf<Pair<Runnable, Long>>()
    private val events = mutableListOf<String>()
    private val scan = InitialScanStart(
        post = { task, delay -> queue.add(task to delay) },
        detach = { events.add("detach") },
        start = { events.add("start") },
    )

    @Test fun focusAndTimeoutBeforeFirstDrawCannotStartWork() {
        scan.onWindowFocusChanged(true)
        scan.run()
        assertTrue(events.isEmpty())
        assertTrue(queue.isEmpty())
        scan.onDraw()
        assertEquals(0L, queue.single().second)
        assertTrue(events.isEmpty())
        queue.single().first.run()
        assertEquals(listOf("detach", "start"), events)
    }

    @Test fun firstFocusReturnsBeforeWorkAndRepeatedFocusCannotRestartIt() {
        scan.onDraw()
        scan.onWindowFocusChanged(false)
        assertTrue(queue.single().second > 0L)
        scan.onWindowFocusChanged(true)
        scan.onWindowFocusChanged(true)
        assertTrue(events.isEmpty())
        queue.single { it.second == 0L }.first.run()
        assertEquals(listOf("detach", "start"), events)
        queue.single { it.second > 0L }.first.run()
        assertEquals(listOf("detach", "start"), events)
    }

    @Test fun unfocusedDialogCanStillStartOnceOnTimeout() {
        scan.onDraw()
        scan.onDraw()
        val timeout = queue.single()
        assertTrue(timeout.second > 0L)
        timeout.first.run()
        scan.onWindowFocusChanged(true)
        assertEquals(1, queue.size)
        assertEquals(listOf("detach", "start"), events)
    }

    @Test fun dismissalMakesBothQueuedFocusAndTimeoutHarmless() {
        scan.onDraw()
        scan.onWindowFocusChanged(true)
        scan.cancel()
        queue.forEach { it.first.run() }
        assertEquals(listOf("detach"), events)
    }
}
