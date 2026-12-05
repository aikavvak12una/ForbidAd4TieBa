package com.forbidad4tieba.hook.symbol.model

import com.forbidad4tieba.hook.symbol.scan.NativeOfflineTrialReplyParserSymbolScanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class NativeOfflineTrialReplyCaptureTest {
    @Test fun onlyUnnumberedAndNumberedRepliesAreEligible() {
        assertEquals(listOf(true, true, false, false, false),
            listOf(0, 2, 1, null, -1).map(::isNativeOfflineTrialReplyFloor))
    }

    @Test
    fun rejectsSubPbParentPostAndAcceptsMainPbReply() {
        val files = mapOf(
            "tbclient/User.java" to """
                package tbclient;
                public class User {
                    public Long id;
                }
            """.trimIndent(),
            "tbclient/Post.java" to """
                package tbclient;
                public class Post {
                    public Long id;
                    public Long tid;
                    public Integer floor;
                    public User author;
                    public Long author_id;
                }
            """.trimIndent(),
            "com/baidu/tbadk/core/data/ThreadData.java" to """
                package com.baidu.tbadk.core.data;
                public class ThreadData {
                    public boolean isSubPb;
                    private final String tid;
                    public ThreadData(String tid, boolean isSubPb) {
                        this.tid = tid;
                        this.isSubPb = isSubPb;
                    }
                    public String getTid() { return tid; }
                }
            """.trimIndent(),
            "com/example/FakePostData.java" to """
                package com.example;
                import com.baidu.tbadk.core.data.ThreadData;
                import tbclient.Post;
                public class FakePostData {
                    private final String id;
                    public FakePostData(String id) { this.id = id; }
                    public String getId() { return id; }
                    public void parse(Post post, ThreadData thread) {}
                }
            """.trimIndent(),
        )
        CompiledHostFixture.compile(files, javaClass.classLoader,
            isolatedPackages = listOf("tbclient.", "com.squareup.wire.")).use { loader ->
            val postClass = loader.loadClass("tbclient.Post")
            val threadClass = loader.loadClass("com.baidu.tbadk.core.data.ThreadData")
            val fakeParserClass = loader.loadClass("com.example.FakePostData")
            val parseMethod = fakeParserClass.getMethod("parse", postClass, threadClass)
            val capture = requireNotNull(
                NativeOfflineTrialReplyCapture.restore(
                    loader,
                    NativeOfflineTrialReplyParserSymbolScanner.Targets(parseMethod, null),
                ),
            )
            val post = postClass.getDeclaredConstructor().newInstance().apply {
                postClass.getField("id").set(this, 154172710040L)
                postClass.getField("tid").set(this, 11220558187L)
                postClass.getField("floor").set(this, 8)
                postClass.getField("author_id").set(this, 999L)
            }
            val parserOwner = fakeParserClass.getConstructor(String::class.java).newInstance("154172710040")
            val subPbThread = threadClass.getConstructor(String::class.java, Boolean::class.javaPrimitiveType)
                .newInstance("11220558187", true)
            val mainPbThread = threadClass.getConstructor(String::class.java, Boolean::class.javaPrimitiveType)
                .newInstance("11220558187", false)

            assertNull(capture.accept(post, subPbThread, "11220558187", parserOwner))
            val accepted = capture.accept(post, mainPbThread, "11220558187", parserOwner)
            assertNotNull(accepted)
            assertEquals("154172710040", accepted!!.id)
        }
    }
}
