package com.forbidad4tieba.hook.symbol.model

import kotlin.coroutines.Continuation
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class NativeOfflineTrialInlineTargetsTest {
    @Test fun appendRequiresSuccessAndTheSameHostRequestBeforeAndAfterApplication(): Unit = fixture().use { cl ->
        val targets = NativeOfflineTrialInlineTargets(cl, descriptor())
        val callback = cl.loadClass("fixture.Collector").getDeclaredConstructor().newInstance()
        val outcome = cl.loadClass("fixture.Outcome")
        val state = cl.loadClass("fixture.Token")
        val next = state.getDeclaredConstructor().newInstance()
        fun result(success: Boolean, count: Int) = outcome.getConstructor(Boolean::class.javaPrimitiveType,
            state, Int::class.javaPrimitiveType).newInstance(success, next, count)
        assertNull(targets.admit(callback, result(false, 2)))
        assertNull(targets.admit(callback, result(true, 0)))
        val accepted = requireNotNull(targets.admit(callback, result(true, 2)))
        assertEquals("20", accepted.parentId)
        assertEquals(2, accepted.added)
        assertFalse(targets.isApplied(accepted))
        @Suppress("UNCHECKED_CAST")
        val states = accepted.comments.javaClass.getField("states").get(accepted.comments) as MutableMap<String, Any>
        states["20"] = next
        assertTrue(targets.isApplied(accepted))
        assertNull(targets.admit(callback, result(true, 2)))
        states["20"] = state.getDeclaredConstructor().newInstance()
        assertFalse(targets.isApplied(accepted))
        assertNull(targets.admit(Any(), result(true, 2)))
        assertThrows(IllegalArgumentException::class.java) {
            NativeOfflineTrialInlineTargets(cl, JSONObject(descriptor()).put("success", "next").toString())
        }
        assertThrows(IllegalArgumentException::class.java) {
            NativeOfflineTrialInlineTargets(cl, JSONObject(descriptor()).put("v", 2).toString())
        }
    }

    private fun descriptor() = JSONObject().put("v", 1).put("collector", "fixture.Collector")
        .put("result", "fixture.Outcome").put("state", "fixture.Token").put("apply", "apply")
        .put("comments", "owner").put("parent", "parent").put("key", "key").put("request", "request")
        .put("states", "states").put("added", "count").put("success", "success").put("nextState", "next").toString()

    private fun fixture() = CompiledHostFixture.compile(mapOf(
        "com/baidu/tieba/pb/pagebrowser/comment/viewmodel/CommentListViewModel.java" to """
            package com.baidu.tieba.pb.pagebrowser.comment.viewmodel;
            public class CommentListViewModel { public final java.util.Map<String,Object> states = new java.util.HashMap<>(); }
        """,
        "com/baidu/tieba/tbadkcore/data/PostData.java" to """
            package com.baidu.tieba.tbadkcore.data;
            public class PostData { public String getId() { return "20"; } }
        """,
        "fixture/Token.java" to "package fixture; public class Token {}",
        "fixture/Outcome.java" to """
            package fixture;
            public class Outcome {
                public final int count; private final boolean success; private final Token next;
                public Outcome(boolean success, Token next, int count) { this.success=success; this.next=next; this.count=count; }
                public boolean success() { return success; } public Token next() { return next; }
            }
        """,
        "fixture/Collector.java" to """
            package fixture;
            public class Collector {
                public final com.baidu.tieba.pb.pagebrowser.comment.viewmodel.CommentListViewModel owner = new com.baidu.tieba.pb.pagebrowser.comment.viewmodel.CommentListViewModel();
                public final com.baidu.tieba.tbadkcore.data.PostData parent = new com.baidu.tieba.tbadkcore.data.PostData();
                public final String key = "20"; public final Token request = new Token();
                public Collector() { owner.states.put(key, request); }
                public Object apply(Outcome value, kotlin.coroutines.Continuation continuation) { owner.states.put(key, value.next()); return null; }
            }
        """,
    ), javaClass.classLoader, isolatedPackages = listOf("com.baidu.", "fixture."), dependencies = listOf(Continuation::class.java))
}
