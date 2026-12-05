package com.forbidad4tieba.hook.symbol.model

import com.baidu.tieba.myCollection.baseEditMark.MarkModel
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class NativeOfflineFavoriteArchiveTargetsTest {
    @Test
    fun restoresCommonModelResultWithoutAPbFragmentCallback() {
        val targets = NativeOfflineFavoriteArchiveTargets(javaClass.classLoader!!, descriptor())

        assertEquals(MarkModel.Task::class.java, targets.collectCallback.declaringClass)
        assertEquals(listOf(MarkModel.Result::class.java), targets.collectCallback.parameterTypes.toList())
    }

    @Test
    fun capturesSuccessfulCollectionBeforeTheHostClearsTheRequest() {
        val targets = NativeOfflineFavoriteArchiveTargets(javaClass.classLoader!!, descriptor())
        val model = MarkModel("987654321")
        val task = MarkModel.Task(model, true)
        val result = MarkModel.Result(true)

        val threadId = targets.successfulCollectThreadId(task, result)
        targets.collectCallback.invoke(task, result)

        assertEquals("987654321", threadId)
        assertNull(model.currentTask)
        assertNull(targets.successfulCollectThreadId(task, result))
    }

    @Test
    fun ignoresFailedCancelledAndSupersededCollectionResults() {
        val targets = NativeOfflineFavoriteArchiveTargets(javaClass.classLoader!!, descriptor())
        val model = MarkModel("987654321")
        val collect = MarkModel.Task(model, true)
        assertNull(targets.successfulCollectThreadId(collect, MarkModel.Result(false)))

        val cancel = MarkModel.Task(model, false)
        assertNull(targets.successfulCollectThreadId(cancel, MarkModel.Result(true)))
        assertNull(targets.successfulCollectThreadId(collect, MarkModel.Result(true)))
    }

    @Test
    fun ignoresResultsWithoutAThreadIdentity() {
        val targets = NativeOfflineFavoriteArchiveTargets(javaClass.classLoader!!, descriptor())
        val model = MarkModel(" ")
        val task = MarkModel.Task(model, true)
        assertNull(targets.successfulCollectThreadId(task, MarkModel.Result(true)))
        model.data = null
        assertNull(targets.successfulCollectThreadId(task, MarkModel.Result(true)))
    }

    @Test
    fun rejectsOldAndStructurallyInvalidDescriptors() {
        val loader = javaClass.classLoader!!
        assertThrows(IllegalArgumentException::class.java) {
            NativeOfflineFavoriteArchiveTargets(loader, JSONObject().put("owner", MarkModel.Task::class.java.name)
                .put("name", "complete").toString())
        }
        assertThrows(IllegalArgumentException::class.java) {
            NativeOfflineFavoriteArchiveTargets(loader, JSONObject(descriptor()).put("collect", "model").toString())
        }
        assertThrows(IllegalArgumentException::class.java) {
            NativeOfflineFavoriteArchiveTargets(loader, JSONObject(descriptor()).put("extra", "unused").toString())
        }
    }

    private fun descriptor(): String = JSONObject()
        .put("owner", MarkModel.Task::class.java.name)
        .put("name", "complete")
        .put("collect", "collect")
        .put("model", "model")
        .put("data", "data")
        .put("currentTask", "currentTask")
        .toString()
}
