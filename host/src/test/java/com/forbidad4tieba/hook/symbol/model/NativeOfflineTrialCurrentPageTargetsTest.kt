package com.forbidad4tieba.hook.symbol.model

import android.app.Activity
import com.forbidad4tieba.hook.symbol.scan.NativeOfflineTrialReplyParserSymbolScanner
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class NativeOfflineTrialCurrentPageTargetsTest {
    @Test fun inlineAppendReadsOnlyItsTailAndRequiresTheParentThread(): Unit = fixture().use { cl ->
        val targets = NativeOfflineTrialCurrentPageTargets(cl, descriptor())
        val model = requireNotNull(targets.existingModel(activity(cl)))
        val comments = requireNotNull(model.javaClass.getField("comments").get(model))
        assertTrue(targets.ownsComments(model, comments))
        assertFalse(targets.ownsComments(model, Any()))
        val type = cl.loadClass(NativeOfflineTrialCurrentPageTargets.POST_DATA)
        val parent = type.getConstructor(Long::class.javaPrimitiveType).newInstance(20L)
        @Suppress("UNCHECKED_CAST")
        val children = type.getField("subposts").get(parent) as MutableList<Any>
        (101L..105L).forEach { id -> children += type.getConstructor(Long::class.javaPrimitiveType).newInstance(id).also {
            type.getField("tid").setLong(it, 0L)
        } }
        val tail = targets.snapshotInlineTail(parent, "987654", 2, capture(cl))
        assertEquals(listOf(104L, 105L), tail.posts.map { it.id })
        assertEquals((101L..105L).withIndex().associate { (index, id) -> id to index + 1 }, tail.hotPositions)
        assertEquals(2, cl.loadClass("com.baidu.tbadk.core.data.MetaData").getField("projections").getInt(null))
        val lazy = comments.javaClass.getField("list").get(comments)
        assertEquals(0, lazy.javaClass.getField("calls").getInt(lazy))
        children.clear()
        assertEquals(1, tail.posts[0].content.size)
        assertEquals(5, tail.hotPositions.size)
        assertTrue(targets.snapshotInlineTail(parent, "123456", 2, capture(cl)).posts.isEmpty())
        assertTrue(targets.snapshotInlineTail(parent, "987654", 6, capture(cl)).hotPositions.isEmpty())
    }

    @Test fun favoriteStateDoesNotReadOrInitializeTheCommentList(): Unit = fixture().use { cl ->
        val targets = NativeOfflineTrialCurrentPageTargets(cl, descriptor())
        val activity = activity(cl)
        val model = requireNotNull(targets.existingModel(activity))
        val thread = requireNotNull(targets.currentThread(model))
        assertEquals(NativeOfflineTrialCurrentPageTargets.FavoriteState("987654", false), targets.loadedFavorite(activity))
        thread.javaClass.getField("marked").setInt(thread, 1)
        assertEquals(NativeOfflineTrialCurrentPageTargets.FavoriteState("987654", true), targets.loadedFavorite(activity))
        val comments = model.javaClass.getField("comments").get(model)
        val lazy = comments.javaClass.getField("list").get(comments)
        assertEquals(0, lazy.javaClass.getField("calls").getInt(lazy))
        val load = model.javaClass.getField("load").get(model)
        val repo = load.javaClass.getField("repository").get(load)
        repo.javaClass.getField("response").set(repo, null)
        assertNull(targets.loadedFavorite(activity))
    }

    @Test fun favoriteReads150CachedRepliesAndRetainedOpenerWithoutPriorObservation() = fixture().use { cl ->
        val targets = NativeOfflineTrialCurrentPageTargets(cl, descriptor())
        val snapshot = requireNotNull(targets.snapshot(activity(cl), "987654", capture(cl)))
        assertEquals((1L..151L).toList(), snapshot.posts.map { it.id })
        assertEquals(snapshot.posts.sumOf { 1 + it.subposts.size },
            cl.loadClass("com.baidu.tbadk.core.data.MetaData").getField("projections").getInt(null))
        val oldest = snapshot.posts[1]
        assertEquals(2, oldest.floor)
        assertEquals(1700000000, oldest.createdAt)
        assertEquals(12, oldest.author!!.details.forumLevel)
        assertEquals("测试属地", oldest.author.details.location)
        assertEquals(23L, oldest.agreeCount)
        assertEquals(1002L, oldest.subposts.single().id)
        assertEquals(16, oldest.subpostCount)
        assertEquals(NativeOfflineTrialTargets.RequestContext(NativeOfflineTrialTargets.SortMode.HOT, false), snapshot.request)
        assertEquals(0, cl.loadClass("com.baidu.tieba.pb.pagebrowser.utils.PageBrowserExtKt").getField("calls").getInt(null))
        assertTrue(targets.ownsThread(snapshot.model, targets.currentThread(snapshot.model)))
        assertFalse(targets.ownsThread(snapshot.model, Any()))
    }

    @Test fun snapshotSurvivesSubsequentNativeListAndPostChanges() = fixture().use { cl ->
        val targets = NativeOfflineTrialCurrentPageTargets(cl, descriptor())
        val snapshot = requireNotNull(targets.snapshot(activity(cl), "987654", capture(cl)))
        val comments = snapshot.model.javaClass.getField("comments").get(snapshot.model)
        val rows = comments.javaClass.getField("rows").get(comments) as MutableList<*>
        val row = rows.first()!!
        val holder = row.javaClass.getMethod("data").invoke(row)
        val post = holder.javaClass.getMethod("post").invoke(holder)
        post.javaClass.getField("floor").setInt(post, 999)
        (post.javaClass.getField("content").get(post) as MutableList<*>).clear()
        (post.javaClass.getField("subposts").get(post) as MutableList<*>).clear()
        rows.clear()
        assertEquals(151, snapshot.posts.size)
        assertEquals(2, snapshot.posts[1].floor)
        assertEquals(1, snapshot.posts[1].content.size)
        assertEquals(1, snapshot.posts[1].subposts.size)
    }

    @Test fun foreignPagesAmbiguousOwnersAndUninitializedListsDoNotCreateModels(): Unit = fixture().use { cl ->
        val targets = NativeOfflineTrialCurrentPageTargets(cl, descriptor())
        val activity = activity(cl)
        val capture = capture(cl)
        assertNull(targets.snapshot(activity, "123456", capture))
        val model = requireNotNull(targets.existingModel(activity))
        val comments = model.javaClass.getField("comments").get(model)
        val lazy = comments.javaClass.getField("list").get(comments)
        lazy.javaClass.getField("ready").setBoolean(lazy, false)
        assertNull(targets.snapshot(activity, "987654", capture))
        assertEquals(0, lazy.javaClass.getField("calls").getInt(lazy))
        val store = activity.javaClass.getField("store").get(activity)
        @Suppress("UNCHECKED_CAST")
        val entries = store.javaClass.getField("entries").get(store) as MutableMap<String, Any>
        entries["another"] = model.javaClass.getDeclaredConstructor().newInstance()
        assertNull(targets.existingModel(activity))
        entries.clear()
        assertNull(targets.existingModel(activity))
        assertEquals(0, cl.loadClass("com.baidu.tieba.pb.pagebrowser.utils.PageBrowserExtKt").getField("calls").getInt(null))
        assertThrows(IllegalArgumentException::class.java) {
            NativeOfflineTrialCurrentPageTargets(cl, JSONObject(descriptor()).put("thread", "load").toString())
        }
        assertThrows(IllegalArgumentException::class.java) {
            NativeOfflineTrialCurrentPageTargets(cl, JSONObject(descriptor()).put("v", 1).toString())
        }
    }

    private fun activity(cl: ClassLoader): Activity {
        // Android's JVM stub constructor throws; the fixture supplies the lifecycle and store methods used here.
        val unsafe = sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null) as sun.misc.Unsafe
        val type = cl.loadClass("androidx.fragment.app.FragmentActivity")
        val activity = unsafe.allocateInstance(type) as Activity
        type.getField("store").set(activity, cl.loadClass("androidx.lifecycle.ViewModelStore").getDeclaredConstructor().newInstance())
        return activity
    }

    private fun capture(cl: ClassLoader): NativeOfflineTrialReplyCapture {
        val post = cl.loadClass(NativeOfflineTrialCurrentPageTargets.POST_DATA)
        return requireNotNull(NativeOfflineTrialReplyCapture.restore(cl, NativeOfflineTrialReplyParserSymbolScanner.Targets(
            post.getMethod("parse", cl.loadClass("tbclient.Post"), cl.loadClass(NativeOfflineTrialCurrentPageTargets.THREAD_DATA)), post.getField("author"),
        )))
    }

    private fun descriptor(): String {
        fun method(owner: String, name: String, result: String) = JSONObject().put("owner", owner).put("name", name).put("return", result)
        val post = NativeOfflineTrialCurrentPageTargets.POST_DATA
        return JSONObject().put("v", 3).put("load", "load")
            .put("viewStateOwner", "stateOwner").put("viewState", method("fixture.StateOwner", "state", "fixture.State"))
            .put("onlyAuthor", method("fixture.State", "onlyAuthor", "boolean"))
            .put("sort", method("fixture.State", "sort", "int"))
            .put("repository", "repository").put("response", "response").put("thread", "thread")
            .put("comments", method(NativeOfflineTrialCurrentPageTargets.VIEW_MODEL, "currentComments", NativeOfflineTrialCurrentPageTargets.COMMENTS))
            .put("list", "list").put("row", method("fixture.Row", "data", "fixture.Holder"))
            .put("post", method("fixture.Holder", "post", post)).put("floor", method(post, "floor", "int"))
            .put("content", "content").put("time", method(post, "time", "long"))
            .put("postThread", "tid").put("subposts", "subposts").put("agree", "agree")
            .put("subpostCount", method(post, "subpostCount", "int"))
            .put("parsed", JSONObject().put("name", "parsed").put("type", "fixture.Header"))
            .put("openers", JSONArray(listOf("opener"))).toString()
    }

    private fun fixture(): CompiledHostFixture {
        val sources = mapOf(
            "androidx/fragment/app/FragmentActivity.java" to """
                package androidx.fragment.app;
                public class FragmentActivity extends android.app.Activity {
                    public androidx.lifecycle.ViewModelStore store;
                    public androidx.lifecycle.ViewModelStore getViewModelStore() { return store; }
                    public boolean isFinishing() { return false; } public boolean isDestroyed() { return false; }
                }
            """,
            "androidx/lifecycle/ViewModelStore.java" to """
                package androidx.lifecycle;
                public class ViewModelStore {
                    public java.util.Map<String,Object> entries = new java.util.HashMap<>();
                    public ViewModelStore() { entries.put("page", new com.baidu.tieba.pb.pagebrowser.viewmodel.PageBrowserViewModel()); }
                    public java.util.Set<String> keys() { return entries.keySet(); } public Object get(String key) { return entries.get(key); }
                }
            """,
            "com/baidu/tieba/pb/pb/main/PbActivity.java" to "package com.baidu.tieba.pb.pb.main; public class PbActivity extends androidx.fragment.app.FragmentActivity {}",
            "com/baidu/tbadk/core/data/ThreadData.java" to "package com.baidu.tbadk.core.data; public class ThreadData { public int marked; public int getIsMarked() { return marked; } public String getTid() { return \"987654\"; } }",
            "tbclient/PbPage/PbPageResIdl.java" to "package tbclient.PbPage; public class PbPageResIdl {}",
            "tbclient/PbContent.java" to "package tbclient; public class PbContent {}",
            "tbclient/User.java" to "package tbclient; public class User { public Long id; }",
            "tbclient/Post.java" to "package tbclient; public class Post { public Long id,tid,author_id; public Integer floor; public User author; }",
            "com/baidu/tbadk/core/data/MetaData.java" to """
                package com.baidu.tbadk.core.data;
                public class MetaData {
                    public static int projections;
                    public String getUserId() { return "42"; } public String getUserName() { return "author"; }
                    public String getName_show() { return "nickname"; } public String getPortrait() { return "portrait"; }
                    public String getPortraitH() { return null; } public String getAvatarUrl() { return null; }
                    public String getIpAddress() { projections++; return "测试属地"; } public int getLevel_id() { return 12; }
                    public String getLevelName() { return "level"; } public int getIs_bawu() { return 0; }
                    public String getBawu_type() { return null; }
                    public com.baidu.tbadk.coreExtra.data.BazhuGradeData getBazhuGradeData() { return null; }
                    public java.util.Map getTagIconMap() { return java.util.Collections.emptyMap(); }
                }
            """,
            "com/baidu/tbadk/coreExtra/data/BazhuGradeData.java" to "package com.baidu.tbadk.coreExtra.data; public class BazhuGradeData { public String getDesc() { return null; } }",
            "com/baidu/tbadk/data/TagIcon.java" to "package com.baidu.tbadk.data; public class TagIcon { public String getType() { return null; } public String getSubType() { return null; } public String getComment() { return null; } }",
            "com/baidu/tieba/tbadkcore/data/AgreeData.java" to "package com.baidu.tieba.tbadkcore.data; public class AgreeData { public long agreeNum = 23; }",
            "com/baidu/tieba/tbadkcore/data/PostData.java" to """
                package com.baidu.tieba.tbadkcore.data;
                public class PostData {
                    public long tid = 987654, time = 1700000000000L; public int floor; public String id;
                    public java.util.List<tbclient.PbContent> content = new java.util.ArrayList<>();
                    public java.util.ArrayList<PostData> subposts = new java.util.ArrayList<>();
                    public com.baidu.tbadk.core.data.MetaData author = new com.baidu.tbadk.core.data.MetaData(); public AgreeData agree = new AgreeData();
                    public PostData(long id) { this.id = Long.toString(id); floor = (int) id; content.add(new tbclient.PbContent()); }
                    public String getId() { return id; } public int floor() { return floor; }
                    public int subpostCount() { return 16; }
                    public long time() { return time; } public java.util.List content() { return content; }
                    public void parse(tbclient.Post p, com.baidu.tbadk.core.data.ThreadData t) {}
                }
            """,
            "fixture/Row.java" to "package fixture; public class Row { private Holder value; public Row(long id) { value = new Holder(id); } public Holder data() { return value; } }",
            "fixture/Holder.java" to "package fixture; public class Holder { private com.baidu.tieba.tbadkcore.data.PostData value; public Holder(long id) { value = new com.baidu.tieba.tbadkcore.data.PostData(id); } public com.baidu.tieba.tbadkcore.data.PostData post() { return value; } }",
            "fixture/Header.java" to "package fixture; public class Header { public com.baidu.tieba.tbadkcore.data.PostData opener = new com.baidu.tieba.tbadkcore.data.PostData(1); }",
            "fixture/State.java" to "package fixture; public class State { public boolean onlyAuthor() { return false; } public int sort() { return 2; } }",
            "fixture/StateOwner.java" to "package fixture; public class StateOwner { public State state() { return new State(); } }",
            "fixture/ExistingLazy.java" to """
                package fixture;
                public class ExistingLazy implements kotlin.Lazy<java.util.List> {
                    public boolean ready = true; public int calls; private java.util.List value;
                    public ExistingLazy(java.util.List v) { value = v; } public boolean isInitialized() { return ready; }
                    public java.util.List getValue() { calls++; return value; }
                }
            """,
            "com/baidu/tieba/pb/pagebrowser/comment/viewmodel/CommentListViewModel.java" to """
                package com.baidu.tieba.pb.pagebrowser.comment.viewmodel;
                public class CommentListViewModel {
                    public final fixture.StateOwner stateOwner = new fixture.StateOwner();
                    public java.util.List<fixture.Row> rows = new java.util.ArrayList<>(); public final kotlin.Lazy list = new fixture.ExistingLazy(rows);
                    public CommentListViewModel() {
                        for (long id = 2; id <= 151; id++) rows.add(new fixture.Row(id));
                        rows.get(0).data().post().subposts.add(new com.baidu.tieba.tbadkcore.data.PostData(1002)); rows.add(rows.get(0));
                        fixture.Row foreign = new fixture.Row(999); foreign.data().post().tid = 123456; rows.add(foreign);
                    }
                }
            """,
            "com/baidu/tieba/pb/pagebrowser/repository/PageBrowserRepository.java" to """
                package com.baidu.tieba.pb.pagebrowser.repository;
                public class PageBrowserRepository { public tbclient.PbPage.PbPageResIdl response = new tbclient.PbPage.PbPageResIdl(); public fixture.Header parsed = new fixture.Header(); }
            """,
            "com/baidu/tieba/pb/pagebrowser/domain/LoadPageDataUseCase.java" to """
                package com.baidu.tieba.pb.pagebrowser.domain;
                public class LoadPageDataUseCase { public final com.baidu.tieba.pb.pagebrowser.repository.PageBrowserRepository repository = new com.baidu.tieba.pb.pagebrowser.repository.PageBrowserRepository(); }
            """,
            "com/baidu/tieba/pb/pagebrowser/viewmodel/PageBrowserViewModel.java" to """
                package com.baidu.tieba.pb.pagebrowser.viewmodel;
                public class PageBrowserViewModel {
                    public final com.baidu.tieba.pb.pagebrowser.domain.LoadPageDataUseCase load = new com.baidu.tieba.pb.pagebrowser.domain.LoadPageDataUseCase();
                    public com.baidu.tbadk.core.data.ThreadData thread = new com.baidu.tbadk.core.data.ThreadData();
                    public com.baidu.tieba.pb.pagebrowser.comment.viewmodel.CommentListViewModel comments = new com.baidu.tieba.pb.pagebrowser.comment.viewmodel.CommentListViewModel();
                    public com.baidu.tieba.pb.pagebrowser.comment.viewmodel.CommentListViewModel currentComments() { return comments; }
                }
            """,
            "com/baidu/tieba/pb/pagebrowser/utils/PageBrowserExtKt.java" to """
                package com.baidu.tieba.pb.pagebrowser.utils;
                public class PageBrowserExtKt {
                    public static int calls;
                    public static com.baidu.tieba.pb.pagebrowser.viewmodel.PageBrowserViewModel existingModel(androidx.fragment.app.FragmentActivity activity) { calls++; throw new AssertionError("must not create a model"); }
                }
            """,
        )
        return CompiledHostFixture.compile(sources, javaClass.classLoader,
            isolatedPackages = listOf("com.baidu.", "tbclient.", "androidx.", "fixture."),
            dependencies = listOf(Activity::class.java, kotlin.Lazy::class.java))
    }
}
