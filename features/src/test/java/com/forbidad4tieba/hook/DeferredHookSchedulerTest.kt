package com.forbidad4tieba.hook

import com.forbidad4tieba.hook.config.SettingsSnapshot
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.symbol.model.HookSymbols
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DeferredHookSchedulerTest {
    @Test
    fun immediateAndDeferredPlansPartitionFullPhasePlansWithoutLossOrOverlap() {
        val settings = SettingsSnapshot.bootstrap()
        val symbols = HookSymbols.unsupported()

        for (process in listOf("com.baidu.tieba", "com.baidu.tieba:remote")) {
            val fullPostAttach = FeatureCatalog.postAttachPlan(process, symbols, settings).entries.map { it.id }
            val immediatePostAttach = FeatureCatalog.postAttachImmediatePlan(process, symbols, settings).entries.map { it.id }
            val deferredPostAttach = FeatureCatalog.postAttachDeferredPlan(process, symbols, settings).entries.map { it.id }
            assertEquals(fullPostAttach.toSet(), (immediatePostAttach + deferredPostAttach).toSet())
            assertEquals(fullPostAttach.size, immediatePostAttach.size + deferredPostAttach.size)

            val fullSymbol = FeatureCatalog.symbolPlan(process, symbols, settings).entries.map { it.id }
            val immediateSymbol = FeatureCatalog.symbolImmediatePlan(process, symbols, settings).entries.map { it.id }
            val deferredSymbol = FeatureCatalog.symbolDeferredPlan(process, symbols, settings).entries.map { it.id }
            assertEquals(fullSymbol.toSet(), (immediateSymbol + deferredSymbol).toSet())
            assertEquals(fullSymbol.size, immediateSymbol.size + deferredSymbol.size)
        }

        assertTrue(FeatureCatalog.definitions.filter { it.phase == FeaturePhase.STATIC }.none { it.deferAfterLaunch })
        assertThrows(IllegalArgumentException::class.java) {
            FeatureDefinition.observed(
                id = "IllegalStaticDeferred",
                phase = FeaturePhase.STATIC,
                process = FeatureProcess.MAIN,
                deferAfterLaunch = true,
            ) { _, _ -> }
        }
    }

    @Test
    fun drainSliceRespectsBudgetWhileAlwaysMakingForwardProgress() {
        var clockNanos = 0L
        val executed = ArrayList<String>()
        val costs = mapOf("a" to 5_000_000L, "b" to 9_000_000L, "c" to 25_000_000L, "d" to 4_000_000L)
        val queue = DeferredHookQueue(
            nanoTime = { clockNanos },
            sliceBudgetNanos = 12_000_000L,
        ) { task ->
            executed += task.entry.id
            clockNanos += costs.getValue(task.entry.id)
        }
        val plan = HookInstallPlan(
            processName = "com.baidu.tieba",
            phase = "symbol",
            entries = listOf("a", "b", "c", "d").map { id -> HookInstallEntry(id) { null } },
        )
        assertEquals(4, queue.enqueue(plan, javaClass.classLoader!!))

        val first = queue.drainSlice()
        assertEquals(2, first.ran)
        assertEquals(2, first.remaining)
        assertEquals(listOf("a", "b"), executed)

        val second = queue.drainSlice()
        assertEquals(1, second.ran)
        assertEquals(1, second.remaining)
        assertEquals(listOf("a", "b", "c"), executed)

        val third = queue.drainSlice()
        assertEquals(1, third.ran)
        assertEquals(0, third.remaining)
        assertEquals(listOf("a", "b", "c", "d"), executed)
        assertFalse(queue.hasPending())
    }

    @Test
    fun idleSliceLeavesTimeForRenderingOnHighRefreshDisplays() {
        var clock = 0L
        val queue = DeferredHookQueue(nanoTime = { clock }) { clock += 4_000_000L }
        val plan = HookInstallPlan("com.baidu.tieba", "symbol",
            listOf("a", "b", "c").map { id -> HookInstallEntry(id) { null } })
        queue.enqueue(plan, javaClass.classLoader!!)
        assertEquals(1, queue.drainSlice().ran)
        assertEquals(2, queue.flushAll().ran)
    }

    @Test
    fun flushAllDrainsRemainingTasksEvenUnderReentrantFlush() {
        val executed = ArrayList<String>()
        lateinit var queue: DeferredHookQueue
        queue = DeferredHookQueue { task ->
            executed += task.entry.id
            if (task.entry.id == "first") {
                queue.flushAll()
            }
        }
        val plan = HookInstallPlan(
            processName = "com.baidu.tieba",
            phase = "postAttach",
            entries = listOf("first", "second", "third").map { id -> HookInstallEntry(id) { null } },
        )
        queue.enqueue(plan, javaClass.classLoader!!)
        queue.flushAll()

        assertEquals(listOf("first", "second", "third"), executed)
        assertFalse(queue.hasPending())
    }

    @Test
    fun activityBarrierBypassesLaunchAndHomepageOnly() {
        assertTrue(DeferredHookScheduler.shouldBypassFlushForActivity(StableTiebaHookPoints.MAIN_TAB_ACTIVITY_CLASS))
        assertTrue(DeferredHookScheduler.shouldBypassFlushForActivity("com.baidu.tieba.LogoActivity"))
        assertFalse(DeferredHookScheduler.shouldBypassFlushForActivity(StableTiebaHookPoints.PB_ACTIVITY_CLASS))
        assertFalse(DeferredHookScheduler.shouldBypassFlushForActivity(StableTiebaHookPoints.FORUM_ACTIVITY_CLASS))
        assertFalse(DeferredHookScheduler.shouldBypassFlushForActivity(StableTiebaHookPoints.COLLECT_TAB_ACTIVITY_CLASS))
    }
}
