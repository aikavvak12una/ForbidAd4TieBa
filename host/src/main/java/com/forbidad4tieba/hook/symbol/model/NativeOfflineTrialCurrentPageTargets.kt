package com.forbidad4tieba.hook.symbol.model

import android.app.Activity
import java.lang.reflect.Modifier
import java.util.IdentityHashMap
import org.json.JSONObject

/** Reads the repository already owned by the host page; never creates a view model. */
class NativeOfflineTrialCurrentPageTargets internal constructor(cl: ClassLoader, descriptor: String) {
    private val encoded = JSONObject(descriptor)
    private val viewModel = cl.loadClass(VIEW_MODEL)
    private val useCase = cl.loadClass(USE_CASE)
    private val repository = cl.loadClass(REPOSITORY)
    private val threadType = cl.loadClass(THREAD_DATA)
    private val load = field(viewModel, "load", useCase, true)
    private val repo = field(useCase, "repository", repository, true)
    private val response = field(repository, "response", cl.loadClass(RESPONSE), false)
    private val thread = field(viewModel, "thread", threadType, false)
    private val threadId = threadType.getMethod("getTid").apply {
        require(returnType == String::class.java && !Modifier.isStatic(modifiers))
    }
    private val marked = threadType.getMethod("getIsMarked").apply {
        require(returnType == Int::class.javaPrimitiveType && !Modifier.isStatic(modifiers))
    }
    private val pageActivity = cl.loadClass("com.baidu.tieba.pb.pb.main.PbActivity").apply {
        require(Activity::class.java.isAssignableFrom(this))
    }
    private val commentsType = cl.loadClass(COMMENTS)
    private val lazyType = cl.loadClass("kotlin.Lazy")
    private val initialized = lazyType.getMethod("isInitialized")
    private val lazyValue = lazyType.getMethod("getValue")
    private val comments = method(cl, "comments", commentsType)
    private val list = field(commentsType, "list", lazyType, true)
    private val viewState = method(cl, "viewState")
    private val viewStateOwner = field(commentsType, "viewStateOwner", viewState.declaringClass, true)
    private val onlyAuthor = method(cl, "onlyAuthor", Boolean::class.javaPrimitiveType!!)
    private val sort = method(cl, "sort", Int::class.javaPrimitiveType!!)
    private val activityStore = cl.loadClass("androidx.fragment.app.FragmentActivity").getMethod("getViewModelStore")
    private val storeType = cl.loadClass("androidx.lifecycle.ViewModelStore")
    private val storeKeys = storeType.getMethod("keys")
    private val storeGet = storeType.getMethod("get", String::class.java)
    private val postType = cl.loadClass(POST_DATA)
    private val contentType = cl.loadClass("tbclient.PbContent")
    private val row = method(cl, "row")
    private val post = method(cl, "post", postType)
    private val floor = method(cl, "floor", Int::class.javaPrimitiveType!!)
    private val content = field(postType, "content", List::class.java, false)
    private val time = method(cl, "time", Long::class.javaPrimitiveType!!)
    private val postId = postType.getMethod("getId")
    private val postThread = field(postType, "postThread", Long::class.javaPrimitiveType!!, false)
    private val subposts = field(postType, "subposts", ArrayList::class.java, false)
    private val subpostCount = method(cl, "subpostCount", Int::class.javaPrimitiveType!!)
    private val agree = field(postType, "agree", cl.loadClass("com.baidu.tieba.tbadkcore.data.AgreeData"), false)
    private val agreeNum = agree.type.getField("agreeNum").apply { require(type == Long::class.javaPrimitiveType) }
    private val parsed = encoded.getJSONObject("parsed").let { value ->
        repository.getDeclaredField(value.getString("name")).apply {
            require(type.name == value.getString("type") && !Modifier.isStatic(modifiers))
            isAccessible = true
        }
    }
    private val openers = encoded.getJSONArray("openers").let { values ->
        require(values.length() > 0)
        (0 until values.length()).map { parsed.type.getDeclaredField(values.getString(it)).apply {
            require(type == postType && !Modifier.isStatic(modifiers))
            isAccessible = true
        } }
    }
    private val metadata = cl.loadClass("com.baidu.tbadk.core.data.MetaData")
    private fun metadataMethod(name: String, type: Class<*>) = metadata.getMethod(name).apply {
        require(returnType == type && !Modifier.isStatic(modifiers))
    }
    private val location = metadataMethod("getIpAddress", String::class.java)
    private val level = metadataMethod("getLevel_id", Int::class.javaPrimitiveType!!)
    private val levelName = metadataMethod("getLevelName", String::class.java)
    private val staff = metadataMethod("getIs_bawu", Int::class.javaPrimitiveType!!)
    private val role = metadataMethod("getBawu_type", String::class.java)
    private val grade = metadataMethod("getBazhuGradeData", cl.loadClass("com.baidu.tbadk.coreExtra.data.BazhuGradeData"))
    private val gradeDescription = grade.returnType.getMethod("getDesc")
    private val icons = metadataMethod("getTagIconMap", Map::class.java)
    private val icon = cl.loadClass("com.baidu.tbadk.data.TagIcon")
    private val iconType = icon.getMethod("getType")
    private val iconSubType = icon.getMethod("getSubType")
    private val iconDescription = icon.getMethod("getComment")

    init {
        require(encoded.getInt("v") == 3 && encoded.keys().asSequence().toSet() ==
            setOf("v", "load", "repository", "response", "thread", "comments", "list",
                "row", "post", "floor", "content", "time", "postThread", "subposts", "agree", "parsed", "openers",
                "viewStateOwner", "viewState", "onlyAuthor", "sort", "subpostCount"))
        require(Activity::class.java.isAssignableFrom(activityStore.declaringClass))
        require(activityStore.returnType == storeType && post.declaringClass == row.returnType)
        require(list.type == lazyType && postId.returnType == String::class.java)
        require(comments.declaringClass == viewModel && listOf(floor, time, subpostCount).all { it.declaringClass == postType })
        require(onlyAuthor.declaringClass == viewState.returnType && sort.declaringClass == viewState.returnType)
    }

    class Loaded internal constructor(val response: Any, val thread: Any)
    data class FavoriteState(val threadId: String, val marked: Boolean)

    fun isPageActivity(activity: Activity): Boolean = pageActivity.isInstance(activity)

    /** No comment-list access or projection; a missing response is still loading, not an unmarked post. */
    fun loadedFavorite(activity: Activity): FavoriteState? {
        val model = existingModel(activity) ?: return null
        val candidate = currentThread(model) ?: return null
        val tid = threadId(candidate) ?: return null
        if (loaded(model, tid) == null) return null
        return FavoriteState(tid, marked.invoke(candidate) != 0)
    }
    class Snapshot internal constructor(val model: Any, val response: Any, val posts: List<NativeOfflineTrialCachedPost>,
        val request: NativeOfflineTrialTargets.RequestContext)

    /** Reads existing activity entries without invoking ViewModelProvider or the page-model creation getter. */
    fun existingModel(activity: Activity): Any? {
        if (!activityStore.declaringClass.isInstance(activity) || activity.isFinishing || activity.isDestroyed) return null
        val store = activityStore.invoke(activity) ?: return null
        val models = (storeKeys.invoke(store) as Set<*>).mapNotNull { key ->
            (key as? String)?.let { storeGet.invoke(store, it) }?.takeIf(viewModel::isInstance)
        }
        return models.singleOrNull()
    }

    fun snapshot(activity: Activity, expectedThreadId: String, capture: NativeOfflineTrialReplyCapture): Snapshot? {
        val model = existingModel(activity) ?: return null
        val loaded = loaded(model, expectedThreadId) ?: return null
        val commentModel = comments.invoke(model)?.takeIf(commentsType::isInstance) ?: return null
        val rows = existingLazy(list.get(commentModel)) as? List<*> ?: return null
        val state = viewStateOwner.get(commentModel)?.let(viewState::invoke) ?: return null
        val mode = nativeOfflineTrialSortMode(sort.invoke(state) as Int) ?: return null
        val request = NativeOfflineTrialTargets.RequestContext(mode, onlyAuthor.invoke(state) as Boolean)
        val cached = LinkedHashMap<Long, NativeOfflineTrialCachedPost>()
        val authorSnapshots = IdentityHashMap<Any, NativeOfflineTrialAuthor?>()
        val postSnapshots = IdentityHashMap<Any, NativeOfflineTrialCachedPost?>()
        fun copyPost(value: Any): NativeOfflineTrialCachedPost? {
            if (postSnapshots.containsKey(value)) return postSnapshots[value]
            return readPost(value, expectedThreadId, capture, false, authorSnapshots).also { postSnapshots[value] = it }
        }
        load.get(model)?.let(repo::get)?.let(parsed::get)?.let { header ->
            openers.forEach { member -> member.get(header)?.let {
                copyPost(it)?.takeIf { post -> post.floor == 1 }
                    ?.let { post -> cached.putIfAbsent(post.id, post) }
            } }
        }
        rows.forEach { item ->
            if (!row.declaringClass.isInstance(item)) return@forEach
            val data = row.invoke(item)?.let(post::invoke) ?: return@forEach
            copyPost(data)?.let { cached[it.id] = it }
        }
        return Snapshot(model, loaded.response, cached.values.toList(), request)
    }

    private fun existingLazy(value: Any?): Any? = value?.takeIf {
        initialized.invoke(it) == true
    }?.let(lazyValue::invoke)

    fun snapshotSubposts(posts: List<Any>, threadId: String, capture: NativeOfflineTrialReplyCapture): List<NativeOfflineTrialCachedPost> =
        IdentityHashMap<Any, NativeOfflineTrialAuthor?>().let { authors ->
            posts.mapNotNull { readPost(it, threadId, capture, inline = true, authors) }
        }

    fun ownsComments(model: Any?, owner: Any): Boolean =
        model != null && viewModel.isInstance(model) && comments.invoke(model) === owner

    data class InlineAppend(val posts: List<NativeOfflineTrialCachedPost>, val hotPositions: Map<Long, Int>)

    /** Detach new bodies and the displayed IDs; never read the page's cumulative comment list. */
    fun snapshotInlineTail(parent: Any, threadId: String, added: Int,
        capture: NativeOfflineTrialReplyCapture): InlineAppend {
        val empty = InlineAppend(emptyList(), emptyMap())
        if (!postType.isInstance(parent) || postThread.getLong(parent).toString() != threadId || added <= 0) return empty
        val children = subposts.get(parent) as? List<*> ?: return empty
        if (added > children.size) return empty
        val tail = ArrayList<Any>(added)
        for (index in children.size - added until children.size) children[index]?.let(tail::add)
        val positions = LinkedHashMap<Long, Int>(children.size)
        for (child in children) {
            if (!postType.isInstance(child)) return empty
            val id = (postId.invoke(child) as? String)?.toLongOrNull()?.takeIf { it > 0 } ?: return empty
            positions.putIfAbsent(id, positions.size + 1)
        }
        return InlineAppend(snapshotSubposts(tail, threadId, capture), positions)
    }

    private fun readPost(value: Any, tid: String, capture: NativeOfflineTrialReplyCapture, inline: Boolean,
        authors: IdentityHashMap<Any, NativeOfflineTrialAuthor?>): NativeOfflineTrialCachedPost? {
        if (!postType.isInstance(value)) return null
        val id = (postId.invoke(value) as? String)?.toLongOrNull()?.takeIf { it > 0 } ?: return null
        val owner = postThread.getLong(value)
        if (owner.toString() != tid && !(inline && owner == 0L)) return null
        val number = floor.invoke(value) as Int
        if (!inline && number < 0) return null
        val source = (content.get(value) as? List<*>).orEmpty()
        val items = ArrayList<Any>(source.size)
        source.forEach { item ->
            if (item != null) {
                require(contentType.isInstance(item)) { "Invalid cached post content" }
                items += item
            }
        }
        val children = if (inline) emptyList() else (subposts.get(value) as? List<*>).orEmpty().mapNotNull {
            it?.let { child -> readPost(child, tid, capture, true, authors) }
        }
        return NativeOfflineTrialCachedPost(id, tid.toLong(), if (inline) 0 else number,
            ((time.invoke(value) as Long) / 1000).coerceIn(0, Int.MAX_VALUE.toLong()).toInt(),
            readAuthor(value, id.toString(), capture, authors), items, children,
            agree.get(value)?.let { agreeNum.getLong(it) }?.takeIf { it >= 0 },
            (subpostCount.invoke(value) as Int).takeIf { it >= 0 })
    }

    private fun readAuthor(value: Any, id: String, capture: NativeOfflineTrialReplyCapture,
        authors: IdentityHashMap<Any, NativeOfflineTrialAuthor?>): NativeOfflineTrialAuthor? {
        val owner = capture.authorMetadata(value, id) ?: return null
        if (authors.containsKey(owner)) return authors[owner]
        val display = capture.readAuthor(value, id, null) ?: return null
        fun text(method: java.lang.reflect.Method, target: Any = owner) =
            (method.invoke(target) as? String)?.takeIf(String::isNotBlank)
        val badges = (icons.invoke(owner) as? Map<*, *>)?.values.orEmpty().mapNotNull { item ->
            if (!icon.isInstance(item)) return@mapNotNull null
            val type = text(iconType, item!!) ?: text(iconSubType, item) ?: return@mapNotNull null
            if (type == "name_show") return@mapNotNull null
            text(iconDescription, item)?.let { NativeOfflineTrialAuthorBadge(type, it, null) }
        }
        return display.copy(details = NativeOfflineTrialAuthorDetails(
            location = text(location), forumLevel = (level.invoke(owner) as Int).takeIf { it > 0 },
            forumLevelName = text(levelName), staffRole = if ((staff.invoke(owner) as Int) > 0) text(role) ?: "bawu" else null,
            staffDescription = grade.invoke(owner)?.let { text(gradeDescription, it) }, badges = badges,
        )).also { authors[owner] = it }
    }

    fun currentThread(model: Any?): Any? = if (viewModel.isInstance(model)) thread.get(model) else null

    fun threadId(candidate: Any?): String? = candidate?.takeIf(threadType::isInstance)?.let {
        (threadId.invoke(it) as? String)?.trim()?.takeIf { value -> value.toLongOrNull()?.let { id -> id > 0 } == true }
    }

    fun ownsThread(model: Any?, candidate: Any?): Boolean = candidate != null && currentThread(model) === candidate

    fun loaded(model: Any?, expectedThreadId: String): Loaded? {
        val currentThread = currentThread(model) ?: return null
        if (threadId(currentThread) != expectedThreadId) return null
        val currentRepo = load.get(model)?.let(repo::get) ?: return null
        return response.get(currentRepo)?.let { Loaded(it, currentThread) }
    }

    private fun field(owner: Class<*>, key: String, type: Class<*>, final: Boolean) =
        owner.getDeclaredField(encoded.getString(key)).apply {
            require(this.type == type && !Modifier.isStatic(modifiers) && Modifier.isFinal(modifiers) == final)
            isAccessible = true
        }

    private fun method(cl: ClassLoader, key: String, expected: Class<*>? = null): java.lang.reflect.Method {
        val value = encoded.getJSONObject(key)
        return cl.loadClass(value.getString("owner")).getDeclaredMethod(value.getString("name")).apply {
            require(returnType.name == value.getString("return") && (expected == null || returnType == expected) &&
                !Modifier.isStatic(modifiers) && !Modifier.isAbstract(modifiers) && !isBridge)
            isAccessible = true
        }
    }

    internal companion object {
        const val VIEW_MODEL = "com.baidu.tieba.pb.pagebrowser.viewmodel.PageBrowserViewModel"
        const val USE_CASE = "com.baidu.tieba.pb.pagebrowser.domain.LoadPageDataUseCase"
        const val REPOSITORY = "com.baidu.tieba.pb.pagebrowser.repository.PageBrowserRepository"
        const val THREAD_DATA = "com.baidu.tbadk.core.data.ThreadData"
        const val RESPONSE = "tbclient.PbPage.PbPageResIdl"
        const val COMMENTS = "com.baidu.tieba.pb.pagebrowser.comment.viewmodel.CommentListViewModel"
        const val POST_DATA = "com.baidu.tieba.tbadkcore.data.PostData"
    }
}

/** A favorite-time value snapshot. It contains no rendering owner, Activity, View or mutable host list. */
class NativeOfflineTrialCachedPost internal constructor(
    val id: Long,
    internal val threadId: Long,
    internal val floor: Int,
    internal val createdAt: Int,
    internal val author: NativeOfflineTrialAuthor?,
    internal val content: List<Any>,
    val subposts: List<NativeOfflineTrialCachedPost>,
    internal val agreeCount: Long?,
    internal val subpostCount: Int? = null,
)
