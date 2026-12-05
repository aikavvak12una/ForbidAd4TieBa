package com.forbidad4tieba.hook.symbol.model

import android.app.Activity
import com.forbidad4tieba.hook.symbol.scan.CommentFilterSymbolScanner
import com.forbidad4tieba.hook.symbol.scan.ScanDexQueries
import com.forbidad4tieba.hook.symbol.scan.instanceFields
import com.forbidad4tieba.hook.symbol.scan.uniqueSemanticCandidate
import java.io.IOException
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import org.json.JSONObject
import org.luckypray.dexkit.result.FieldUsingType

class NativeOfflineTrialSubfloorTargets internal constructor(
    cl: ClassLoader,
    descriptor: String,
) {
    class Page internal constructor(val parentId: String, internal val threadId: String, internal val data: Any)
    data class Owner(val activity: Activity, val threadId: String, val parentId: String)
    data class CachedPage(val owner: Owner, val posts: List<Any>)
    data class EncodedSubpost(
        val subpostId: Long,
        val createdAt: Int,
        val authorId: Long?,
        val proto: ByteArray,
        val images: List<NativeOfflineTrialTargets.Image>,
        val portraits: List<String>,
        val readable: NativeOfflineTrialExportPost? = null,
    )
    data class ExtractedPage(
        val parentId: String,
        val metaProto: ByteArray,
        val subposts: List<EncodedSubpost>,
        val users: List<NativeOfflineTrialTargets.EncodedUser>,
        val parentImages: List<NativeOfflineTrialTargets.Image>,
        val hotPage: Int? = null,
    )

    private val fields = JSONObject(descriptor)
    private val protocol = NativeOfflineSubfloorProtocol(cl)
    private val model = cl.loadClass(MODEL)
    private val activity = cl.loadClass("com.baidu.tieba.pb.pb.sub.NewSubPbActivity").asSubclass(Activity::class.java)
    val parse = CommentFilterSymbolScanner.restore(fields.getString("parse"), CommentFilterSymbolScanner.Path.FLOOR_NATIVE, cl)
    val apply = model.getDeclaredMethod(fields.getString("apply"), parse.returnType).checked(Void.TYPE)
    private val cachedData = model.getDeclaredField(fields.getString("data")).apply {
        require(type == parse.returnType && !Modifier.isStatic(modifiers))
        isAccessible = true
    }
    private val cachedPosts = parse.returnType.getDeclaredMethod(fields.getString("posts")).checked(ArrayList::class.java)
    private val activityModel = generateSequence<Class<*>>(activity) { it.superclass }
        .flatMap { it.declaredFields.asSequence() }.single { it.type == model && !Modifier.isStatic(it.modifiers) }
        .apply { isAccessible = true }
    private val activityThread = cl.loadClass("android.app.ActivityThread")
    private val currentActivityThread = activityThread.getDeclaredMethod("currentActivityThread")
    private val activities = activityThread.getDeclaredField("mActivities").apply { isAccessible = true }
    private val recordActivity = cl.loadClass("android.app.ActivityThread\$ActivityClientRecord").getDeclaredField("activity")
        .apply { isAccessible = true }
    private val pageContext = model.declaredFields.single { it.type.name == "com.baidu.tbadk.TbPageContext" && !Modifier.isStatic(it.modifiers) }
        .apply { isAccessible = true }
    private val getPage = pageContext.type.getMethod("getPageActivity").apply {
        require(Activity::class.java.isAssignableFrom(returnType) && !Modifier.isStatic(modifiers))
    }
    init { require(parse.parameterTypes.single() == protocol.type) }

    fun identity(value: Any?): Owner? {
        if (!model.isInstance(value)) return null
        val context = pageContext.get(value) ?: return null
        return identityOfActivity(getPage.invoke(context))
    }

    fun identityOfActivity(value: Any?): Owner? {
        val page = (value as? Activity)?.takeIf(activity::isInstance) ?: return null
        val intent = page.intent ?: return null
        val threadId = intent.getStringExtra("thread_id")?.takeIf(::positiveId) ?: return null
        val parentId = intent.getStringExtra("post_id")?.takeIf(::positiveId) ?: return null
        return Owner(page, threadId, parentId)
    }

    /** Reads only live host pages in the caller's task; never keeps a browsing history. */
    fun snapshotOpenPages(source: Activity, threadId: String): List<CachedPage> {
        val thread = currentActivityThread.invoke(null) ?: return emptyList()
        val records = activities.get(thread) as? Map<*, *> ?: return emptyList()
        return records.values.mapNotNull { record ->
            val owner = identityOfActivity(recordActivity.get(record)) ?: return@mapNotNull null
            if (owner.threadId != threadId || owner.activity.taskId != source.taskId ||
                owner.activity.isFinishing || owner.activity.isDestroyed) return@mapNotNull null
            val state = activityModel.get(owner.activity)?.let(cachedData::get) ?: return@mapNotNull null
            val posts = (cachedPosts.invoke(state) as? List<*>)?.filterNotNull() ?: return@mapNotNull null
            CachedPage(owner, posts)
        }
    }

    fun accept(data: Any?, threadId: String): Page? = protocol.accept(data, threadId)

    fun extractPage(page: Page): ExtractedPage = protocol.extractPage(page, encodeNative = false)

    fun mergeSubpostBytes(existing: ByteArray?, incoming: ByteArray): ByteArray =
        protocol.mergeSubpostBytes(existing, incoming)

    fun encode(pages: List<Page>): ByteArray = protocol.encode(pages)

    fun decode(bytes: ByteArray, threadId: String, parentId: String): Any = protocol.decode(bytes, threadId, parentId)

    fun exportPosts(
        metaProto: ByteArray,
        threadId: String,
        parentId: String,
        posts: List<NativeOfflineTrialExportPostInput>,
        userProtos: List<ByteArray>,
    ): List<NativeOfflineTrialExportPost> = protocol.exportPosts(metaProto, threadId, parentId, posts, userProtos)

    fun projectArchivedReplies(posts: List<NativeOfflineTrialExportPostInput>): List<NativeOfflineTrialExportPost> =
        protocol.projectPosts(posts, emptyList())

    fun portraits(data: Any): List<String> = protocol.portraits(data)

    private fun Method.checked(result: Class<*>): Method = apply {
        require(returnType == result && !Modifier.isStatic(modifiers) && !Modifier.isAbstract(modifiers) && !isBridge)
        isAccessible = true
    }

    internal companion object {
        private const val MODEL = "com.baidu.tieba.pb.pb.sub.SubPbModel"

        fun scan(cl: ClassLoader, logger: ScanLogger?): String? {
            val parser = CommentFilterSymbolScanner.scan(CommentFilterSymbolScanner.Path.FLOOR_NATIVE, cl, logger) ?: return null
            val data = CommentFilterSymbolScanner.restore(parser, CommentFilterSymbolScanner.Path.FLOOR_NATIVE, cl).returnType.name
            val tag = "NativeOfflineTrial.Subfloor"
            return ScanDexQueries.query(tag, logger) { bridge ->
                val methods = bridge.getClassData(MODEL)?.methods.orEmpty()
                val apply = uniqueSemanticCandidate("$tag.Apply", methods.filter { method ->
                    method.returnTypeName == "void" && method.paramTypeNames == listOf(data) && !Modifier.isStatic(method.modifiers) &&
                        method.instanceFields(MODEL, data, FieldUsingType.Write).size == 1 && method.invokes.any {
                            it.declaredClassName == data && it.returnTypeName == "void" && it.paramTypeNames == listOf(data, "boolean")
                        }
                }, logger) ?: return@query null
                val dataField = apply.instanceFields(MODEL, data, FieldUsingType.Write).single()
                val posts = uniqueSemanticCandidate("$tag.CachedPosts", apply.invokes.filter { method ->
                    method.declaredClassName == data && method.returnTypeName == "java.util.ArrayList" &&
                        method.paramTypeNames.isEmpty() && !Modifier.isStatic(method.modifiers)
                }.distinctBy { it.descriptor }, logger) ?: return@query null
                JSONObject().put("parse", parser).put("apply", apply.methodName)
                    .put("data", dataField.fieldName).put("posts", posts.methodName)
                    .toString().also { NativeOfflineTrialSubfloorTargets(cl, it) }
            }
        }
    }
}

private fun positiveId(value: String): Boolean = value.toLongOrNull()?.let { it > 0 && it.toString() == value } == true

internal class NativeOfflineSubpostProtocol(cl: ClassLoader, private val images: NativeOfflinePbContentImages) {
    val proto = NativeOfflineProto("tbclient.SubPostList", cl)
    val user = NativeOfflineTrialUser(cl)
    val id = proto.field("id", java.lang.Long::class.java)
    val time = runCatching { proto.field("time", Integer::class.java) }.getOrNull()
    val content = runCatching { proto.field("content", List::class.java) }.getOrNull()
    val agreeCount = NativeOfflineAgreeCount(proto.type)
    val author = proto.field("author", user.type)
    val authorId = proto.field("author_id", java.lang.Long::class.java)
    private val wire = cl.loadClass("com.squareup.wire.Wire")
    private val wireConstructor = wire.getConstructor(emptyArray<Class<*>>().javaClass)
    private val message = cl.loadClass("com.squareup.wire.Message")
    private val serialize = message.getMethod("toByteArray").apply { require(returnType == ByteArray::class.java) }
    private val deserialize = wire.getMethod("parseFrom", ByteArray::class.java, Class::class.java).apply { require(returnType == message) }

    fun mergeSubpostBytes(existing: ByteArray?, incoming: ByteArray): ByteArray {
        if (existing == null) return incoming
        val wireInstance = wireConstructor.newInstance(emptyArray<Class<*>>() as Any)
        val fresh = requireNotNull(deserialize.invoke(wireInstance, incoming, proto.type))
        val identity = (id.get(fresh) as? Long)?.takeIf { it > 0 }
        require(identity != null) { "Missing incoming subpost identity" }
        val prior = try {
            requireNotNull(deserialize.invoke(wireInstance, existing, proto.type))
        } catch (failure: InvocationTargetException) {
            if (failure.targetException !is IOException) throw failure
            val freshContent = content?.get(fresh) as? List<*>
            return if (freshContent.isNullOrEmpty()) existing else incoming
        }
        require(id.get(prior) == identity) { "Subpost identity mismatch" }
        val updates = LinkedHashMap<NativeOfflineProtoField, Any?>()
        if (content != null) {
            val priorContent = (content.get(prior) as? List<*>).orEmpty()
            val freshContent = (content.get(fresh) as? List<*>).orEmpty()
            val merged = if (priorContent.isEmpty()) freshContent.takeIf { it.isNotEmpty() }
                else images.mergeLongHints(priorContent, freshContent)
            if (merged != null) updates[content] = merged
        }
        if (time != null && ((time.get(prior) as? Number)?.toInt() ?: 0) <= 0) {
            val freshTime = (time.get(fresh) as? Number)?.toInt()?.takeIf { it > 0 }
            if (freshTime != null) updates[time] = freshTime
        }
        val priorAuthor = author.get(prior)
        val freshAuthor = author.get(fresh)
        val priorAuthorId = (authorId.get(prior) as? Long)?.takeIf { it > 0 } ?: user.id(priorAuthor)
        val freshAuthorId = (authorId.get(fresh) as? Long)?.takeIf { it > 0 } ?: user.id(freshAuthor)
        val resolvedAuthorId = priorAuthorId ?: freshAuthorId
        if ((authorId.get(prior) as? Long)?.let { it > 0 } != true && resolvedAuthorId != null) {
            updates[authorId] = resolvedAuthorId
        }
        if (freshAuthor != null && (resolvedAuthorId == null || user.id(freshAuthor) == resolvedAuthorId)) {
            val mergedAuthor = user.merge(priorAuthor, freshAuthor)
            if (mergedAuthor !== priorAuthor) updates[author] = mergedAuthor
        }
        return if (updates.isEmpty()) existing else serialize.invoke(proto.copy(prior, updates)) as ByteArray
    }
}

internal class NativeOfflineSubfloorProtocol(cl: ClassLoader) {
    private val floor = NativeOfflineProto(CommentFilterSymbolScanner.FLOOR, cl)
    val type: Class<*> get() = floor.type
    private val page = NativeOfflineProto("tbclient.Page", cl)
    private val postProto = NativeOfflineProto("tbclient.Post", cl)
    private val parent = floor.field("post", postProto.type)
    private val thread = floor.field("thread", cl.loadClass("tbclient.ThreadInfo"))
    private val items = floor.field("subpost_list", List::class.java)
    private val imagesCodec = NativeOfflinePbContentImages(cl)
    private val subpost = NativeOfflineSubpostProtocol(cl, imagesCodec)
    private val item = subpost.proto
    private val itemType = item.type
    private val itemId = subpost.id
    private val itemTime = subpost.time
    private val itemContent = subpost.content
    private val parentContent = runCatching { postProto.field("content", List::class.java) }.getOrNull()
    private val parentId = field(parent.type, "id", java.lang.Long::class.java)
    private val parentThread = field(parent.type, "tid", java.lang.Long::class.java)
    private val parentAuthorId = runCatching { postProto.field("author_id", java.lang.Long::class.java) }.getOrNull()
    private val threadId = field(thread.type, "id", java.lang.Long::class.java)
    private val pagination = floor.field("page", page.type)
    private val currentTab = floor.field("current_tab", Integer::class.java)
    private val currentPage = page.field("current_page", Integer::class.java)
    private val firstPage = listOf("current_page", "total_page", "new_total_page").map { page.field(it, Integer::class.java) }
    private val noFurtherPages = listOf("has_more", "has_prev").map { page.field(it, Integer::class.java) }
    private val pageSize = page.field("page_size", Integer::class.java)
    private val totalCount = page.field("total_count", Integer::class.java)
    private val itemCount = floor.field("subpost_num", Integer::class.java)
    private val blackWhite = floor.field("is_black_white", Integer::class.java)
    private val metadata = listOf(parent, thread, floor.field("forum"), floor.field("display_forum"), blackWhite)
    private val user = subpost.user
    private val itemAuthor = subpost.author
    private val itemAuthorId = subpost.authorId
    private val parentAuthor = runCatching { postProto.field("author", user.type) }.getOrNull()
    private val wire = cl.loadClass("com.squareup.wire.Wire")
    private val wireConstructor = wire.getConstructor(emptyArray<Class<*>>().javaClass)
    private val message = cl.loadClass("com.squareup.wire.Message")
    private val serialize = message.getMethod("toByteArray").apply { require(returnType == ByteArray::class.java) }
    private val deserialize = wire.getMethod("parseFrom", ByteArray::class.java, Class::class.java).apply { require(returnType == message) }

    init { require(message.isAssignableFrom(type)) }

    fun mergeSubpostBytes(existing: ByteArray?, incoming: ByteArray): ByteArray =
        subpost.mergeSubpostBytes(existing, incoming)

    fun accept(data: Any?, expectedThread: String): NativeOfflineTrialSubfloorTargets.Page? {
        if (!type.isInstance(data)) return null
        val value = requireNotNull(data)
        val post = parent.get(value) ?: return null
        val id = id(parentId, post) ?: return null
        val header = thread.get(value)?.let { id(threadId, it) }
        val postThread = id(parentThread, post)
        if (header == null && postThread == null || header != null && header != expectedThread ||
            postThread != null && postThread != expectedThread || replies(value).isEmpty()) return null
        return NativeOfflineTrialSubfloorTargets.Page(id, expectedThread, value)
    }

    fun extractPage(pageData: NativeOfflineTrialSubfloorTargets.Page, encodeNative: Boolean = true): NativeOfflineTrialSubfloorTargets.ExtractedPage {
        val raw = pageData.data
        val rawReplies = replies(raw).distinctBy { itemId.get(it) }
        require(rawReplies.isNotEmpty())
        val metaBytes = if (encodeNative) {
            val metaValues = metadata.associateWith { key -> key.get(raw) }.toMutableMap()
            metaValues[items] = emptyList<Any>()
            metaValues[itemCount] = 0
            metaValues[blackWhite] = metaValues[blackWhite] ?: 0
            metaValues[pagination] = buildSinglePage(0)
            serialize.invoke(floor.build(metaValues)) as ByteArray
        } else byteArrayOf()
        val collectedUsers = LinkedHashMap<Long, Any>()
        val parentValue = parent.get(raw)
        val parentIdLong = pageData.parentId.toLongOrNull()?.takeIf { it > 0L }
        val parentImages = if (parentValue != null && parentContent != null) {
            contentItems(parentContent.get(parentValue)).mapNotNull { imagesCodec.image(it, parentIdLong) }.distinctBy { it.key }
        } else {
            emptyList()
        }
        parentValue?.let { p ->
            parentAuthor?.get(p)?.let { authorObj ->
                user.id(authorObj)?.let { uid -> collectedUsers[uid] = user.merge(collectedUsers[uid], authorObj) }
            }
        }
        val encodedSubposts = rawReplies.map { reply ->
            val normalized = withInlineAuthorId(reply)
            val id = (itemId.get(normalized) as Number).toLong()
            val time = (itemTime?.get(normalized) as? Number)?.toInt()?.coerceAtLeast(0) ?: 0
            val authorObj = itemAuthor.get(normalized)
            val authorIdentity = (itemAuthorId.get(normalized) as? Long)?.takeIf { it > 0 } ?: user.id(authorObj)
            if (authorObj != null) {
                user.id(authorObj)?.let { uid -> collectedUsers[uid] = user.merge(collectedUsers[uid], authorObj) }
            }
            val subImages = itemContent?.get(normalized)?.let(::contentItems)
                .orEmpty().mapNotNull { imagesCodec.image(it, id.takeIf { value -> value > 0L }) }.distinctBy { it.key }
            val portraits = authorObj?.let(user::portraits).orEmpty().distinct()
            NativeOfflineTrialSubfloorTargets.EncodedSubpost(
                subpostId = id,
                createdAt = time,
                authorId = authorIdentity,
                proto = if (encodeNative) serialize.invoke(normalized) as ByteArray else byteArrayOf(),
                images = subImages,
                portraits = portraits,
                readable = if (encodeNative) null else NativeOfflineTrialExportPost(
                    id, 0, time, authorIdentity, user.exportAuthor(authorObj, authorIdentity),
                    itemContent?.let { contentItems(it.get(normalized)).flatMap(imagesCodec::exportBlocks) }
                        ?: listOf(NativeOfflineTrialExportBlock.Missing),
                    agreeCount = subpost.agreeCount.read(normalized),
                ),
            )
        }
        val encodedUsers = collectedUsers.entries.map { (uid, value) ->
            NativeOfflineTrialTargets.EncodedUser(
                userId = uid,
                proto = if (encodeNative) serialize.invoke(value) as ByteArray else byteArrayOf(),
                portraits = user.portraits(value).distinct(),
                readable = if (encodeNative) null else user.exportAuthor(value, uid),
            )
        }
        return NativeOfflineTrialSubfloorTargets.ExtractedPage(
            parentId = pageData.parentId,
            metaProto = metaBytes,
            subposts = encodedSubposts,
            users = encodedUsers,
            parentImages = parentImages,
            hotPage = if ((currentTab.get(raw) as? Number)?.toInt() == 2) {
                pagination.get(raw)?.let { (currentPage.get(it) as? Number)?.toInt()?.takeIf { number -> number > 0 } }
            } else null,
        )
    }

    private fun decodeMetadata(wireInstance: Any, bytes: ByteArray, expectedThread: String, expectedParent: String): Any {
        val meta = requireNotNull(deserialize.invoke(wireInstance, bytes, type))
        val post = requireNotNull(parent.get(meta))
        require(id(parentId, post) == expectedParent) { "Subfloor parent mismatch" }
        val headerThread = thread.get(meta)?.let { id(threadId, it) }
        val postThread = id(parentThread, post)
        require((headerThread != null || postThread != null) && (headerThread == null || headerThread == expectedThread) &&
            (postThread == null || postThread == expectedThread)) {
            "Subfloor thread mismatch"
        }
        return meta
    }

    private fun buildSinglePage(count: Int): Any {
        val totals = firstPage.associateWith<NativeOfflineProtoField, Any?> { 1 }.toMutableMap()
        noFurtherPages.forEach { totals[it] = 0 }
        totals[pageSize] = count
        totals[totalCount] = count
        return page.build(totals)
    }

    fun encode(pages: List<NativeOfflineTrialSubfloorTargets.Page>): ByteArray {
        val first = pages.first()
        require(pages.all { it.threadId == first.threadId && it.parentId == first.parentId })
        val replies = pages.asSequence().flatMap { replies(it.data).asSequence() }.distinctBy { itemId.get(it) }.toList()
        require(replies.isNotEmpty())
        val values = metadata.associateWith { key -> pages.firstNotNullOfOrNull { key.get(it.data) } }.toMutableMap()
        values[items] = replies.map(::withInlineAuthorId)
        values[itemCount] = replies.size
        values[blackWhite] = values[blackWhite] ?: 0
        values[pagination] = buildSinglePage(replies.size)
        return serialize.invoke(floor.build(values)) as ByteArray
    }

    fun decode(bytes: ByteArray, expectedThread: String, expectedParent: String): Any {
        val data = requireNotNull(deserialize.invoke(wireConstructor.newInstance(emptyArray<Class<*>>() as Any), bytes, type))
        require(accept(data, expectedThread)?.parentId == expectedParent)
        return floor.copy(data, mapOf(items to replies(data).map(::withInlineAuthorId)))
    }

    fun exportPosts(
        metaProto: ByteArray,
        expectedThread: String,
        expectedParent: String,
        sources: List<NativeOfflineTrialExportPostInput>,
        userProtos: List<ByteArray>,
    ): List<NativeOfflineTrialExportPost> {
        val wireInstance = wireConstructor.newInstance(emptyArray<Class<*>>() as Any)
        decodeMetadata(wireInstance, metaProto, expectedThread, expectedParent)
        return projectPosts(sources, userProtos, wireInstance)
    }

    fun projectPosts(
        sources: List<NativeOfflineTrialExportPostInput>,
        userProtos: List<ByteArray>,
        wireInstance: Any = wireConstructor.newInstance(emptyArray<Class<*>>() as Any),
    ): List<NativeOfflineTrialExportPost> {
        val authors = LinkedHashMap<Long, Any>()
        userProtos.forEach { bytes ->
            val candidate = requireNotNull(deserialize.invoke(wireInstance, bytes, user.type))
            val identity = user.id(candidate) ?: return@forEach
            authors[identity] = user.merge(authors[identity], candidate)
        }
        val decoded = sources.map { source ->
            require(source.postId > 0L && (source.authorId == null || source.authorId > 0L))
            val value = requireNotNull(deserialize.invoke(wireInstance, source.proto, itemType))
            require((itemId.get(value) as? Number)?.toLong() == source.postId)
            source to value
        }
        decoded.forEach { (_, value) ->
            val inline = itemAuthor.get(value) ?: return@forEach
            val identity = user.id(inline) ?: return@forEach
            authors[identity] = user.merge(authors[identity], inline)
        }
        return decoded.map { (source, value) ->
            val inline = itemAuthor.get(value)
            val inlineId = (itemAuthorId.get(value) as? Long)?.takeIf { it > 0L } ?: user.id(inline)
            val identity = source.authorId ?: inlineId
            val matched = identity?.let(authors::get)
                ?: inline?.takeIf { inlineId == null || inlineId == identity }
            val content = itemContent?.get(value) as? List<*>
            NativeOfflineTrialExportPost(
                postId = source.postId,
                floor = source.floor,
                createdAt = source.createdAt.coerceAtLeast(0),
                authorId = identity,
                author = user.exportAuthor(matched, identity),
                content = content?.filterNotNull()?.filter(imagesCodec.contentType::isInstance)
                    ?.flatMap(imagesCodec::exportBlocks)
                    ?: listOf(NativeOfflineTrialExportBlock.Missing),
                agreeCount = subpost.agreeCount.read(value),
            )
        }
    }

    fun portraits(data: Any): List<String> = replies(data).flatMap { reply ->
        itemAuthor.get(reply)?.let(user::portraits).orEmpty()
    }

    private fun withInlineAuthorId(reply: Any): Any {
        if ((itemAuthorId.get(reply) as? Long)?.let { it > 0 } == true) return reply
        val identity = user.id(itemAuthor.get(reply)) ?: return reply
        return item.copy(reply, mapOf(itemAuthorId to identity))
    }

    private fun replies(data: Any): List<Any> = (items.get(data) as? List<*>).orEmpty().filterNotNull()
        .filter { itemType.isInstance(it) && (itemId.get(it) as? Long)?.let { identity -> identity > 0 } == true }

    private fun contentItems(value: Any?): List<Any> = (value as? List<*>).orEmpty()
        .filterNotNull().filter(imagesCodec.contentType::isInstance)

    private fun id(field: java.lang.reflect.Field, value: Any): String? =
        (field.get(value) as? Long)?.takeIf { it > 0 }?.toString()

    private fun field(owner: Class<*>, name: String, type: Class<*>) = owner.getDeclaredField(name).apply {
        require(this.type == type && !Modifier.isStatic(modifiers))
        isAccessible = true
    }
}
