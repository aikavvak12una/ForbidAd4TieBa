package com.forbidad4tieba.hook.symbol.model

import android.app.Activity
import android.content.Context
import android.content.Intent
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import java.io.IOException
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Locale
import org.json.JSONException
import org.json.JSONObject

internal fun isNativeOfflineTrialReplyFloor(floor: Int?): Boolean = floor != null && floor >= 0 && floor != 1

private val tiebaImageHashFileName = Regex("^[a-f0-9]{20,64}\\.(?:jpg|jpeg|png|webp|gif|bmp|heic|heif|avif)$")

internal fun canonicalNativeOfflineImageIdentity(displayUrl: String, originalUrl: String?): String {
    val preferred = originalUrl?.takeIf { it.isNotBlank() } ?: displayUrl
    val parsed = runCatching { URI(preferred) }.getOrNull()
    if (parsed != null) {
        val path = parsed.path?.trim('/').orEmpty()
        val fileName = path.substringAfterLast('/', "").lowercase(Locale.ROOT)
        if (fileName.isNotEmpty() && tiebaImageHashFileName.matches(fileName)) {
            return "pic:$fileName"
        }
        val host = parsed.host?.lowercase(Locale.ROOT).orEmpty()
        if (host.isNotEmpty() && path.isNotEmpty()) {
            return "path:$host/$path"
        }
    }
    return "$displayUrl\n${originalUrl.orEmpty()}"
}

internal fun canonicalNativeOfflineImageKey(displayUrl: String, originalUrl: String?): String {
    return offlineImageDigest(canonicalNativeOfflineImageIdentity(displayUrl, originalUrl))
}

private fun offlineImageDigest(identity: String): String {
    return MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
        .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
}

/** Before filename-based HEIF/AVIF matching, archives keyed these images by host and path. */
fun alternateOfflineImageKey(url: String, key: String): String? {
    val extension = url.substringBefore('?').substringBefore('#').substringAfterLast('.', "")
    if (!extension.equals("heic", true) && !extension.equals("heif", true) && !extension.equals("avif", true)) return null
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    val host = uri.host?.lowercase(Locale.ROOT) ?: return null
    val path = uri.path?.trim('/') ?: return null
    val file = path.substringAfterLast('/', "").lowercase(Locale.ROOT)
    if (!tiebaImageHashFileName.matches(file)) return null
    val canonical = offlineImageDigest("pic:$file")
    val legacy = offlineImageDigest("path:$host/$path")
    return when (key) {
        canonical -> legacy
        legacy -> canonical
        else -> null
    }
}

class NativeOfflineTrialTargets internal constructor(
    val request: Method,
    val dispatch: Method,
    val publish: Method,
    private val primer: Method,
    private val threadIdField: Field,
    private val stageField: Field,
    private val responseField: Field,
    private val startedField: Field,
    cl: ClassLoader,
) {
    enum class SortMode {
        DEFAULT,
        HOT,
        ASC,
        DESC,
        LZ_ONLY,
    }

    data class PostOrderHint(
        val postId: Long,
        val floor: Int,
        val createdAt: Int,
        val authorId: Long?,
    )

    data class RequestContext(val sortMode: SortMode, val onlyAuthor: Boolean)
    data class Capture(val stage: Int, val response: Any, val request: RequestContext? = null)
    data class HotOrder(
        val onlyAuthor: Boolean,
        val postId: Long,
        val page: Int,
        val position: Int,
        val current: Boolean = true,
    )
    data class HotPage(val onlyAuthor: Boolean, val page: Int, val positions: Map<Long, Int>) {
        init {
            require(page > 0 && positions.isNotEmpty())
        }
    }
    data class Image(
        val key: String,
        val displayUrl: String,
        val originalUrl: String?,
        val displayAliases: List<String>,
        val longPicture: Boolean,
        val picId: Long? = null,
        val postId: Long? = null,
        val originSize: Long? = null,
    )
    data class ArchiveContents(
        val images: List<Image>,
        val replyCount: Int,
        val imageKeysByPost: Map<String, List<String>>,
        val portraits: List<String>,
    )
    data class EncodedUser(
        val userId: Long,
        val proto: ByteArray,
        val portraits: List<String>,
        val readable: NativeOfflineTrialExportAuthor? = null,
    )
    data class EncodedPost(
        val postId: Long,
        val floor: Int,
        val createdAt: Int,
        val authorId: Long?,
        val agreeNum: Long,
        val readable: NativeOfflineTrialExportPost,
        val images: List<Image>,
        val portraits: List<String>,
        val proto: ByteArray = byteArrayOf(),
    )
    data class ExtractedCapture(
        val stage: Int,
        val title: String,
        val forumName: String,
        val defaultSortType: Int?,
        val hasFirstFloor: Boolean,
        val posts: List<EncodedPost>,
        val users: List<EncodedUser>,
        val hotPage: HotPage?,
        val headerProto: ByteArray? = null,
        val hotSortSupported: Boolean = hotPage != null,
    )
    data class EncodedReply(
        val post: EncodedPost,
        val user: EncodedUser?,
    )
    val imageProjectionAvailable: Boolean
        get() = protocol.imageProjectionAvailable

    private val configClass = Class.forName("com.baidu.tbadk.core.atomData.PbActivityConfig", false, cl)
    private val configConstructor = configClass.getConstructor(Context::class.java)
    private val configIntent = configClass.getMethod("getIntent").apply {
        require(!Modifier.isStatic(modifiers) && returnType == Intent::class.java)
    }
    private val destination = Class.forName(StableTiebaHookPoints.PB_ACTIVITY_CLASS, false, cl).apply {
        require(Activity::class.java.isAssignableFrom(this))
    }
    private val account = Class.forName(StableTiebaHookPoints.TBADK_CORE_APPLICATION_CLASS, false, cl)
        .getMethod(StableTiebaHookPoints.METHOD_GET_CURRENT_ACCOUNT).apply {
            require(Modifier.isStatic(modifiers) && returnType == String::class.java)
        }
    private val protocol = NativeOfflineTrialProtocol(cl)

    fun newIntent(activity: Activity, threadId: String): Intent {
        require(threadId.toLongOrNull()?.let { it > 0 } == true)
        val intent = Intent(configIntent.invoke(configConstructor.newInstance(activity)) as Intent)
        require(intent.hasExtra(NativeOfflineTrialReplayAccess.PAGE_ID_EXTRA)) { "Native PB page identity missing" }
        intent.setClassName("com.baidu.tieba", destination.name)
        intent.putExtra("thread_id", threadId)
        return intent
    }

    fun prime(intent: Intent) { primer.invoke(null, intent) }

    fun currentAccount(): String? = (account.invoke(null) as? String)?.trim()?.takeIf { it.isNotEmpty() && it != "0" }

    fun capture(manager: Any, threadId: String): Capture? {
        if (!request.declaringClass.isInstance(manager) || threadIdField.get(manager) != threadId) return null
        val stage = stageField.getInt(manager)
        if (!fullPage(stage)) return null
        val response = responseField.get(manager) ?: return null
        if (!protocol.acceptsCapture(response, threadId)) return null
        return Capture(stage, response)
    }

    fun captureResponse(response: Any, threadId: String, request: RequestContext? = null): Capture? {
        if (!protocol.acceptsCapture(response, threadId)) return null
        return Capture(FULL_PAGE_COMPLETE or AD_COMPLETE, response, request)
    }

    fun encode(capturedResponse: Any): ByteArray = protocol.encode(capturedResponse)

    fun mergeReplies(payload: ByteArray, threadId: String, replies: List<NativeOfflineTrialReplyCapture.Reply>, pageAuthors: List<Any>): ByteArray =
        protocol.mergeReplies(payload, threadId, replies, pageAuthors)

    fun pageAuthors(value: Any?, threadId: String): List<Any> = protocol.pageAuthors(value, threadId)

    fun decode(bytes: ByteArray, threadId: String): Any = protocol.decode(bytes, threadId)

    fun decode(bytes: ByteArray, threadId: String, localImages: Map<String, String>, unavailableImageText: String): Any =
        protocol.decode(bytes, threadId, localImages, unavailableImageText)

    fun inspect(bytes: ByteArray, threadId: String): ArchiveContents = protocol.inspect(bytes, threadId)

    fun extractCapture(capture: Capture, threadId: String): ExtractedCapture =
        protocol.extractCapture(capture.stage, capture.response, threadId, capture.request, encodeNative = false)

    fun encodeReply(reply: NativeOfflineTrialReplyCapture.Reply): EncodedReply? =
        protocol.encodeReply(reply, encodeNative = false)

    fun encodeCachedPost(value: NativeOfflineTrialCachedPost): EncodedReply = protocol.encodeCachedPost(value)

    fun encodeUsers(rawUsers: List<Any>): List<EncodedUser> = protocol.encodeUsers(rawUsers)

    fun mergeUserBytes(existing: ByteArray?, incoming: ByteArray): ByteArray =
        protocol.mergeUserBytes(existing, incoming)

    fun mergePostBytes(existing: ByteArray?, incoming: ByteArray): ByteArray =
        protocol.mergePostBytes(existing, incoming)

    fun inspectPosts(postBytes: List<ByteArray>): List<Image> = protocol.inspectPosts(postBytes)

    fun exportPosts(
        threadId: String,
        headerProto: ByteArray,
        posts: List<NativeOfflineTrialExportPostInput>,
        userProtos: List<ByteArray>,
    ): List<NativeOfflineTrialExportPost> = protocol.exportPosts(threadId, headerProto, posts, userProtos)

    fun projectArchivedPosts(threadId: String, posts: List<NativeOfflineTrialExportPostInput>): List<NativeOfflineTrialExportPost> =
        protocol.exportPosts(threadId, null, posts, emptyList())

    fun projectArchivedUsers(users: List<ByteArray>): List<NativeOfflineTrialExportAuthor> =
        protocol.projectArchivedUsers(users)

    fun supplyLocal(manager: Any, stage: Int, response: Any) {
        require(request.declaringClass.isInstance(manager) && fullPage(stage))
        val threadId = threadIdField.get(manager) as? String
        require(threadId != null && protocol.accepts(response, threadId)) { "Native local response does not match request" }
        responseField.set(manager, response)
        stageField.setInt(manager, stage)
        startedField.setBoolean(manager, true)
    }

    private fun fullPage(stage: Int): Boolean = stage and FULL_PAGE_COMPLETE != 0 && stage and AD_COMPLETE != 0

    companion object {
        private const val FULL_PAGE_COMPLETE = 8
        private const val AD_COMPLETE = 4
        const val SORT_TYPE_ASC = 0
        const val SORT_TYPE_DESC = 1
        const val SORT_TYPE_HOT = 2
    }
}

internal class NativeOfflineTrialProtocol(cl: ClassLoader) {
    private val envelope = NativeOfflineProto("tbclient.PbPage.PbPageResIdl", cl)
    private val data = NativeOfflineProto("tbclient.PbPage.DataRes", cl)
    private val post = NativeOfflineProto("tbclient.Post", cl)
    private val user = NativeOfflineTrialUser(cl)
    private val content = NativeOfflineProto("tbclient.PbContent", cl)
    private val pageProto = NativeOfflineProto("tbclient.Page", cl)
    private val responseData = envelope.field("data", data.type)
    private val responseError = envelope.field("error", Class.forName("tbclient.Error", false, cl))
    private val errorNumber = protocolField(responseError.type, "errorno", Integer::class.java)
    private val thread = data.field("thread", Class.forName("tbclient.ThreadInfo", false, cl))
    private val threadId = protocolField(thread.type, "id", java.lang.Long::class.java)
    private val threadTitle = protocolField(thread.type, "title", String::class.java)
    private val threadForumName = protocolField(thread.type, "fname", String::class.java)
    private val threadAgreeCount = NativeOfflineAgreeCount(thread.type)
    private val threadAgreeNum = runCatching { protocolField(thread.type, "agree_num", Integer::class.java) }.getOrNull()
    private val forum = data.field("forum")
    private val forumName = runCatching { protocolField(forum.type, "name", String::class.java) }.getOrNull()
    private val posts = data.field("post_list", List::class.java)
    private val users = data.field("user_list", List::class.java)
    private val postType = post.type
    private val postId = protocolField(postType, "id", java.lang.Long::class.java)
    private val replyThreadId = protocolField(postType, "tid", java.lang.Long::class.java)
    private val postFloor = protocolField(postType, "floor", Integer::class.java)
    private val postTime = runCatching { protocolField(postType, "time", Integer::class.java) }.getOrNull()
    private val postContent = protocolField(postType, "content", List::class.java)
    private val postIsAd = protocolField(postType, "is_ad_thread_post", Integer::class.java)
    private val writablePostFloor = post.field("floor", Integer::class.java)
    private val postSubPostNumber = runCatching { post.field("sub_post_number", Integer::class.java) }.getOrNull()
    private val postFloorSchema = runCatching { post.field("floor_schema", String::class.java) }.getOrNull()
    private val postIsHotPost = runCatching { post.field("is_hot_post", Integer::class.java) }.getOrNull()
    private val subPostProto = runCatching { NativeOfflineProto("tbclient.SubPost", cl) }.getOrNull()
    private val postSubPostList = subPostProto?.let { sp ->
        runCatching { post.field("sub_post_list", sp.type) }.getOrNull()
    }
    private val subPostPid = subPostProto?.let { sp ->
        runCatching { sp.field("pid", java.lang.Long::class.java) }.getOrNull()
    }
    private val subPostItems = subPostProto?.let { sp ->
        runCatching { sp.field("sub_post_list", List::class.java) }.getOrNull()
    }
    private val subPostListProto = runCatching { NativeOfflineProto("tbclient.SubPostList", cl) }.getOrNull()
    private val subPostItemId = subPostListProto?.let { spl ->
        runCatching { spl.field("id", java.lang.Long::class.java) }.getOrNull()
    }
    private val subPostItemTime = subPostListProto?.let { spl ->
        runCatching { spl.field("time", Integer::class.java) }.getOrNull()
    }
    private val subPostItemAuthor = subPostListProto?.let { spl ->
        runCatching { spl.field("author", user.type) }.getOrNull()
    }
    private val subPostItemAuthorId = subPostListProto?.let { spl ->
        runCatching { spl.field("author_id", java.lang.Long::class.java) }.getOrNull()
    }
    private val subPostItemContent = subPostListProto?.let { spl ->
        runCatching { spl.field("content", List::class.java) }.getOrNull()
    }
    private val postAgree = runCatching {
        post.field("agree")
    }.getOrNull()
    private val postAgreeCount = NativeOfflineAgreeCount(post.type)
    private val subpostAgreeCount = subPostListProto?.let { NativeOfflineAgreeCount(it.type) }
    private val authorId = post.field("author_id", java.lang.Long::class.java)
    private val author = post.field("author", user.type)
    private val writablePostContent = post.field("content", List::class.java)
    private val cachedPostId = post.field("id", java.lang.Long::class.java)
    private val cachedPostThread = post.field("tid", java.lang.Long::class.java)
    private val cachedPostTime = post.field("time", Integer::class.java)
    private val contentType = protocolField(content.type, "type", Integer::class.java)
    private val contentText = content.field("text", String::class.java)
    private val writableContentType = content.field("type", Integer::class.java)
    private val writableContentText = content.field("text", String::class.java)
    private val imagesCodec = runCatching { NativeOfflinePbContentImages(cl) }.getOrNull()
    val imageProjectionAvailable: Boolean get() = imagesCodec != null
    private val firstFloorFields = listOf(data.field("first_floor", postType), data.field("first_floor_post", postType))
    private val page = data.field("page", pageProto.type)
    private val pageHasMore = pageProto.field("has_more", Integer::class.java)
    private val pageHasPrevious = pageProto.field("has_prev", Integer::class.java)
    private val currentPage = pageProto.field("current_page", Integer::class.java)
    private val totalPage = pageProto.field("total_page", Integer::class.java)
    private val newTotalPage = pageProto.field("new_total_page", Integer::class.java)
    private val pbSortInfo = runCatching { data.field("pb_sort_info", List::class.java) }.getOrNull()
    private val pbSortTypeField = runCatching {
        protocolField(Class.forName("tbclient.PbPage.PbSortType", false, cl), "sort_type", Integer::class.java)
    }.getOrNull()
    private val sortTypeField = runCatching { data.field("sort_type", Integer::class.java) }.getOrNull()
    private val displayFields = listOfNotNull(thread, forum, page, pbSortInfo, sortTypeField)
    private val message = Class.forName("com.squareup.wire.Message", false, cl)
    private val serialize = message.getMethod("toByteArray").apply {
        require(!Modifier.isStatic(modifiers) && returnType == ByteArray::class.java)
    }
    private val wire = Class.forName("com.squareup.wire.Wire", false, cl)
    private val wireConstructor = wire.getConstructor(emptyArray<Class<*>>().javaClass)
    private val parse = wire.getMethod("parseFrom", ByteArray::class.java, Class::class.java).apply {
        require(!Modifier.isStatic(modifiers) && returnType == message)
    }

    init { require(message.isAssignableFrom(envelope.type) && message.isAssignableFrom(data.type)) }

    private fun protocolField(owner: Class<*>, schemaMember: String, boxedType: Class<*>): Field {
        require(owner.name.startsWith("tbclient."))
        return owner.getDeclaredField(schemaMember).apply {
            require(!Modifier.isStatic(modifiers) && type == boxedType)
            isAccessible = true
        }
    }

    fun accepts(response: Any, expectedThreadId: String): Boolean {
        if (!acceptsEnvelope(response, expectedThreadId)) return false
        val responseDataValue = responseData.get(response) ?: return false
        return firstPost(responseDataValue) != null
    }

    fun acceptsCapture(response: Any, expectedThreadId: String): Boolean {
        if (!acceptsEnvelope(response, expectedThreadId)) return false
        val responseDataValue = responseData.get(response) ?: return false
        return firstPost(responseDataValue) != null || hasOrdinaryPosts(responseDataValue)
    }

    private fun acceptsEnvelope(response: Any, expectedThreadId: String): Boolean {
        if (!envelope.type.isInstance(response)) return false
        val responseDataValue = responseData.get(response) ?: return false
        val error = responseError.get(response) ?: return false
        if ((errorNumber.get(error) as? Number)?.toInt() != 0) return false
        val threadValue = thread.get(responseDataValue) ?: return false
        if ((threadId.get(threadValue) as? Number)?.toLong()?.toString() != expectedThreadId) return false
        return true
    }

    fun encode(response: Any): ByteArray {
        val originalData = requireNotNull(responseData.get(response))
        val originalThread = requireNotNull(thread.get(originalData))
        val identity = requireNotNull(threadId.get(originalThread)).toString()
        require(accepts(response, identity)) { "Invalid native PB capture" }
        return serialize.invoke(rebuild(response, null, null)) as ByteArray
    }

    fun extractCapture(
        stage: Int,
        response: Any,
        expectedThreadId: String,
        request: NativeOfflineTrialTargets.RequestContext?,
    ): NativeOfflineTrialTargets.ExtractedCapture = extractCapture(stage, response, expectedThreadId, request, encodeNative = true)

    fun extractCapture(
        stage: Int,
        response: Any,
        expectedThreadId: String,
        request: NativeOfflineTrialTargets.RequestContext?,
        encodeNative: Boolean,
    ): NativeOfflineTrialTargets.ExtractedCapture {
        require(acceptsCapture(response, expectedThreadId)) { "Invalid native PB capture" }
        val originalData = requireNotNull(responseData.get(response))
        val threadValue = requireNotNull(thread.get(originalData))
        val hasFirst = firstPost(originalData) != null
        val retained = if (hasFirst) retainedPosts(originalData, limit = Int.MAX_VALUE) else retainedRepliesOnly(originalData)
        val archivedUsers = archiveUsers(originalData, retained)
        val rawSortType = readSortType(originalData)
        val serverSupportsHot = supportsHotSort(originalData)
        val hotSortSupported = serverSupportsHot ?: (rawSortType == NativeOfflineTrialTargets.SORT_TYPE_HOT)
        val effectiveSortType = rawSortType.takeUnless {
            it == NativeOfflineTrialTargets.SORT_TYPE_HOT && serverSupportsHot == false
        }
        val isHotCapture = serverSupportsHot != false &&
            rawSortType == NativeOfflineTrialTargets.SORT_TYPE_HOT &&
            request?.sortMode == NativeOfflineTrialTargets.SortMode.HOT
        val hotPage = if (isHotCapture) currentPageNumber(originalData) else null
        val hotPositions = if (hotPage != null) hotReplyPositions(originalData) else emptyMap()
        val headerBytes = if (!hasFirst || !encodeNative) null else {
            val firstWithAuthor = attachAuthor(retained.first(), archivedUsers)
            val headerValues = displayFields.associateWith { it.get(originalData) }.toMutableMap()
            headerValues[posts] = listOf(firstWithAuthor)
            headerValues[users] = archivedUsers[authorIdentity(firstWithAuthor)]?.let(::listOf).orEmpty()
            firstFloorFields.forEach { headerValues[it] = firstWithAuthor }
            headerValues[page] = singlePage(originalData)
            val headerEnvelope = envelope.build(mapOf(responseData to data.build(headerValues), responseError to responseError.get(response)))
            serialize.invoke(headerEnvelope) as ByteArray
        }
        val threadLikes = readThreadAgreeCount(threadValue)
        val encodedPosts = retained.map { item ->
            val openerLikes = threadLikes.takeIf { postFloor.get(item) == 1 }
            encodeSinglePost(attachAuthor(item, archivedUsers), encodeNative, archivedUsers, openerLikes)
        }
        val observedHotPage = if (hotPage != null && request != null) {
            val retainedPositions = buildMap {
                encodedPosts.forEach { item -> hotPositions[item.postId]?.let { put(item.postId, it) } }
            }
            retainedPositions.takeIf { it.isNotEmpty() }?.let {
                NativeOfflineTrialTargets.HotPage(request.onlyAuthor, hotPage, it)
            }
        } else null
        val encodedUsers = archivedUsers.entries.map { (id, value) -> encodeSingleUser(id, value, encodeNative) }
        val title = (threadTitle.get(threadValue) as? String)?.trim().orEmpty()
        val forumLabel = (forum.get(originalData)?.let { forumName?.get(it) as? String }
            ?: (threadForumName.get(threadValue) as? String))?.trim().orEmpty()
        return NativeOfflineTrialTargets.ExtractedCapture(
            stage = stage,
            title = title,
            forumName = forumLabel,
            defaultSortType = if (request?.onlyAuthor == false) effectiveSortType else null,
            hasFirstFloor = hasFirst,
            posts = encodedPosts,
            users = encodedUsers,
            hotPage = observedHotPage,
            headerProto = headerBytes,
            hotSortSupported = hotSortSupported,
        )
    }

    fun encodeReply(reply: NativeOfflineTrialReplyCapture.Reply): NativeOfflineTrialTargets.EncodedReply? =
        encodeReply(reply, encodeNative = true)

    fun encodeReply(reply: NativeOfflineTrialReplyCapture.Reply, encodeNative: Boolean): NativeOfflineTrialTargets.EncodedReply? {
        val raw = reply.rawPost
        if (!ordinaryPost(raw)) return null
        val builtDisplay = reply.displayAuthor?.let(user::build)
        val mergedUser = listOfNotNull(reply.rawAuthor, builtDisplay).fold<Any, Any?>(null) { acc, item ->
            user.merge(acc, item)
        }
        val identity = authorIdentity(raw) ?: mergedUser?.let(user::id) ?: reply.displayAuthor?.id
        val updates = LinkedHashMap<NativeOfflineProtoField, Any?>()
        if (identity != null && authorIdentity(raw) == null) updates[authorId] = identity
        if (mergedUser != null && author.get(raw) == null) updates[author] = mergedUser
        val normalized = if (updates.isEmpty()) raw else post.copy(raw, updates)
        val encodedUser = mergedUser?.let { value -> user.id(value)?.let { id -> encodeSingleUser(id, value, encodeNative) } }
        return NativeOfflineTrialTargets.EncodedReply(encodeSinglePost(normalized, encodeNative), encodedUser)
    }

    fun encodeCachedPost(value: NativeOfflineTrialCachedPost): NativeOfflineTrialTargets.EncodedReply {
        val owner = value.author?.let(user::build)
        val values = linkedMapOf<NativeOfflineProtoField, Any?>(
            cachedPostId to value.id, cachedPostThread to value.threadId,
            writablePostFloor to value.floor, cachedPostTime to value.createdAt,
            authorId to value.author?.id, author to owner, writablePostContent to value.content,
        )
        if (value.subposts.isNotEmpty()) {
            val childProto = requireNotNull(subPostListProto)
            val children = value.subposts.map { child -> childProto.build(mapOf(
                requireNotNull(subPostItemId) to child.id, requireNotNull(subPostItemTime) to child.createdAt,
                requireNotNull(subPostItemAuthorId) to child.author?.id,
                requireNotNull(subPostItemAuthor) to child.author?.let(user::build),
                requireNotNull(subPostItemContent) to child.content,
            )) }
            values[requireNotNull(postSubPostList)] = requireNotNull(subPostProto).build(mapOf(
                requireNotNull(subPostPid) to value.id, requireNotNull(subPostItems) to children,
            ))
        }
        postSubPostNumber?.let { values[it] = maxOf(value.subpostCount ?: 0, value.subposts.size) }
        val raw = post.build(values)
        fun enriched(author: NativeOfflineTrialExportAuthor?, source: NativeOfflineTrialAuthor?) =
            author?.copy(details = source?.details ?: author.details)
        val encoded = encodeSinglePost(raw, encodeNative = false)
        val readable = encoded.readable.copy(
            author = enriched(encoded.readable.author, value.author), agreeCount = value.agreeCount,
            subposts = encoded.readable.subposts.map { child ->
                val source = value.subposts.first { it.id == child.postId }
                child.copy(author = enriched(child.author, source.author), agreeCount = source.agreeCount)
            },
        )
        return NativeOfflineTrialTargets.EncodedReply(encoded.copy(readable = readable, agreeNum = value.agreeCount ?: 0L),
            owner?.let { encodeSingleUser(requireNotNull(value.author).id, it, encodeNative = false).let { user ->
                user.copy(readable = enriched(user.readable, value.author))
            } })
    }

    fun encodeUsers(rawUsers: List<Any>): List<NativeOfflineTrialTargets.EncodedUser> {
        val byId = linkedMapOf<Long, Any>()
        rawUsers.forEach { candidate ->
            val id = user.id(candidate) ?: return@forEach
            byId[id] = user.merge(byId[id], candidate)
        }
        return byId.entries.map { (id, value) -> encodeSingleUser(id, value) }
    }

    fun mergeUserBytes(existing: ByteArray?, incoming: ByteArray): ByteArray {
        val wireInstance = wireConstructor.newInstance(emptyArray<Class<*>>() as Any)
        val fresh = requireNotNull(parse.invoke(wireInstance, incoming, user.type))
        if (existing == null || existing.isEmpty()) return serialize.invoke(fresh) as ByteArray
        val prior = runCatching { parse.invoke(wireInstance, existing, user.type) }.getOrNull() ?: return serialize.invoke(fresh) as ByteArray
        val merged = user.merge(prior, fresh)
        return serialize.invoke(merged) as ByteArray
    }

    fun mergePostBytes(existing: ByteArray?, incoming: ByteArray): ByteArray {
        if (existing == null || existing.contentEquals(incoming)) return incoming
        val wireInstance = wireConstructor.newInstance(emptyArray<Class<*>>() as Any)
        val fresh = runCatching { parse.invoke(wireInstance, incoming, postType) }.getOrNull() ?: return existing
        val prior = if (existing.isEmpty()) null else try {
            parse.invoke(wireInstance, existing, postType)
        } catch (failure: InvocationTargetException) {
            if (failure.targetException !is IOException) throw failure
            null
        }
        if (prior == null) return if (contentItems(fresh).isEmpty()) existing else incoming
        return serialize.invoke(mergePosts(prior, fresh)) as ByteArray
    }

    fun inspectPosts(postBytes: List<ByteArray>): List<NativeOfflineTrialTargets.Image> {
        val wireInstance = wireConstructor.newInstance(emptyArray<Class<*>>() as Any)
        return archivedImages(decodeArchivePosts(wireInstance, postBytes)).toList()
    }

    private fun decodeArchivePosts(wireInstance: Any, postBytes: List<ByteArray>): Sequence<Any> =
        postBytes.asSequence().mapNotNull { decodeArchivePost(wireInstance, it) }

    private fun decodeArchivePost(wireInstance: Any, bytes: ByteArray): Any? =
        runCatching { parse.invoke(wireInstance, bytes, postType) }.getOrNull()?.takeIf(::ordinaryPost)

    private fun archivedImages(decodedPosts: Sequence<Any>): Sequence<NativeOfflineTrialTargets.Image> =
        decodedPosts.flatMap(::imagesForPost).distinctBy { it.key }

    fun exportPosts(
        expectedThreadId: String,
        headerProto: ByteArray?,
        sources: List<NativeOfflineTrialExportPostInput>,
        userProtos: List<ByteArray>,
    ): List<NativeOfflineTrialExportPost> {
        val expectedId = requireNotNull(expectedThreadId.toLongOrNull()?.takeIf { it > 0L })
        val wireInstance = wireConstructor.newInstance(emptyArray<Class<*>>() as Any)
        val threadLikes = headerProto?.let { decode(wireInstance, it, expectedThreadId) }
            ?.let(responseData::get)?.let(thread::get)?.let(::readThreadAgreeCount)
        val authors = LinkedHashMap<Long, Any>()
        userProtos.forEach { bytes ->
            val candidate = requireNotNull(parse.invoke(wireInstance, bytes, user.type))
            val id = user.id(candidate) ?: return@forEach
            authors[id] = user.merge(authors[id], candidate)
        }
        val decoded = sources.map { source ->
            require(source.postId > 0L && (source.authorId == null || source.authorId > 0L))
            val value = requireNotNull(parse.invoke(wireInstance, source.proto, postType))
            require((postId.get(value) as? Number)?.toLong() == source.postId)
            val reportedThreadId = replyThreadId.get(value) as Long?
            require(reportedThreadId == null || reportedThreadId == 0L || reportedThreadId == expectedId) {
                "Archived post belongs to another thread"
            }
            source to value
        }
        decoded.flatMap { (_, value) -> listOfNotNull(author.get(value)) + inlineSubpostAuthorObjects(value) }.forEach { candidate ->
            val id = user.id(candidate) ?: return@forEach
            authors[id] = user.merge(authors[id], candidate)
        }
        return decoded.map { (source, value) ->
            val inline = author.get(value)
            val inlineId = user.id(inline)
            val identity = source.authorId ?: (authorId.get(value) as? Long)?.takeIf { it > 0L } ?: inlineId
            val matched = identity?.let(authors::get)
                ?: inline?.takeIf { inlineId == null || inlineId == identity }
            NativeOfflineTrialExportPost(
                postId = source.postId,
                floor = source.floor,
                createdAt = source.createdAt.coerceAtLeast(0),
                authorId = identity,
                author = user.exportAuthor(matched, identity),
                content = contentItems(value).flatMap(::exportBlocks),
                subposts = projectInlineSubposts(value, authors),
                agreeCount = threadLikes.takeIf { source.floor == 1 } ?: postAgreeCount.read(value),
                subpostCount = (postSubPostNumber?.get(value) as? Int)?.takeIf { it >= 0 },
            )
        }
    }

    fun projectArchivedUsers(sources: List<ByteArray>): List<NativeOfflineTrialExportAuthor> {
        val wireInstance = wireConstructor.newInstance(emptyArray<Class<*>>() as Any)
        return sources.mapNotNull { bytes -> user.exportAuthor(parse.invoke(wireInstance, bytes, user.type)) }
    }

    fun mergeReplies(payload: ByteArray, threadId: String, replies: List<NativeOfflineTrialReplyCapture.Reply>, pageAuthors: List<Any>): ByteArray {
        require(replies.all { it.threadId == threadId }) { "Native reply belongs to another thread" }
        val response = decode(payload, threadId)
        val originalData = requireNotNull(responseData.get(response))
        val displayAuthors = replies.mapNotNull { reply -> reply.displayAuthor?.let(user::build) }
        val capturedAuthors = replies.mapNotNull { reply -> reply.displayAuthor?.let { reply.id to it.id } }.toMap()
        val capturedPosts = (posts.get(originalData) as? List<*>).orEmpty().filterNotNull() + replies.map { it.rawPost }
        val mergedData = data.copy(originalData, mapOf(
            posts to capturedPosts.map { value ->
                val identity = postId.get(value)?.toString()?.let(capturedAuthors::get)
                if (identity != null && authorIdentity(value) == null) post.copy(value, mapOf(authorId to identity)) else value
            },
            users to ((users.get(originalData) as? List<*>).orEmpty() + pageAuthors + replies.mapNotNull { it.rawAuthor } + displayAuthors),
        ))
        return encode(envelope.build(mapOf(responseData to mergedData, responseError to responseError.get(response))))
    }

    fun pageAuthors(value: Any?, expected: String): List<Any> {
        if (value == null || !data.type.isInstance(value)) return emptyList()
        val allPosts = (posts.get(value) as? List<*>).orEmpty().filterNotNull().filter(postType::isInstance)
        val header = thread.get(value)?.let { (threadId.get(it) as? Long)?.takeIf { id -> id > 0 }?.toString() }
        val reported = allPosts.mapNotNull { (replyThreadId.get(it) as? Long)?.takeIf { id -> id > 0 }?.toString() }.toSet()
        if ((header == null && reported.isEmpty()) || (header != null && header != expected) || reported.any { it != expected }) {
            return emptyList()
        }
        val referenced = LinkedHashSet<Long>()
        allPosts.forEach { entry ->
            authorIdentity(entry)?.let(referenced::add)
            inlineSubpostAuthorIds(entry).forEach(referenced::add)
        }
        return (users.get(value) as? List<*>).orEmpty().filterNotNull().filter { user.id(it) in referenced }
    }

    fun inspect(bytes: ByteArray, threadId: String): NativeOfflineTrialTargets.ArchiveContents {
        val response = decode(bytes, threadId)
        val originalData = requireNotNull(responseData.get(response))
        val savedPosts = retainedPosts(originalData)
        val images = LinkedHashMap<String, NativeOfflineTrialTargets.Image>()
        val keysByPost = LinkedHashMap<String, List<String>>()
        savedPosts.forEach { savedPost ->
            val postImages = imagesForPost(savedPost)
            postImages.forEach { images.putIfAbsent(it.key, it) }
            postImages.groupBy { it.postId?.toString() ?: requireNotNull(postId.get(savedPost)).toString() }.forEach { (owner, ownedImages) ->
                keysByPost[owner] = ownedImages.map { it.key }.distinct()
            }
        }
        val portraits = archiveUsers(originalData, savedPosts).values.flatMap(user::portraits).distinct()
        return NativeOfflineTrialTargets.ArchiveContents(images.values.toList(), savedPosts.size - 1, keysByPost, portraits)
    }

    fun decode(bytes: ByteArray, threadId: String, localImages: Map<String, String>, unavailableImageText: String): Any {
        require(unavailableImageText.isNotBlank())
        return rebuild(decode(bytes, threadId), localImages, unavailableImageText)
    }

    private fun rebuild(response: Any, localImages: Map<String, String>?, unavailableImageText: String?): Any {
        val originalData = requireNotNull(responseData.get(response))
        val retained = retainedPosts(originalData, limit = Int.MAX_VALUE)
        val authors = archiveUsers(originalData, retained)
        val savedPosts = retained.map { savedPost ->
            val updates = LinkedHashMap<NativeOfflineProtoField, Any?>()
            val identity = authorIdentity(savedPost)
            if (identity != null && authors[identity] != null) {
                updates[authorId] = identity
                updates[author] = authors[identity]
            }
            if (localImages != null) updates[writablePostContent] = contentItems(savedPost).map { item ->
                projectContent(item, localImages, requireNotNull(unavailableImageText))
            }
            if (updates.isEmpty()) savedPost else post.copy(savedPost, updates)
        }
        val firstPost = savedPosts.first()
        val values = displayFields.associateWith { it.get(originalData) }.toMutableMap()
        values[posts] = savedPosts
        values[users] = authors.values.toList()
        firstFloorFields.forEach { values[it] = firstPost }
        values[page] = singlePage(originalData)
        return envelope.build(mapOf(responseData to data.build(values), responseError to responseError.get(response)))
    }

    private fun singlePage(originalData: Any): Any = localPage(originalData, 1, 1)

    private fun localPage(originalData: Any, number: Int, total: Int): Any {
        val pageValues = mapOf(
            currentPage to number, totalPage to total, newTotalPage to total,
            pageHasMore to if (number < total) 1 else 0, pageHasPrevious to if (number > 1) 1 else 0,
        )
        return page.get(originalData)?.let { pageProto.copy(it, pageValues) } ?: pageProto.build(pageValues)
    }

    private fun attachAuthor(savedPost: Any, authors: Map<Long, Any>): Any {
        val identity = authorIdentity(savedPost) ?: return savedPost
        val resolved = authors[identity] ?: return savedPost
        return post.copy(savedPost, mapOf(authorId to identity, author to resolved))
    }

    private fun encodeSinglePost(
        savedPost: Any,
        encodeNative: Boolean,
        authors: Map<Long, Any> = emptyMap(),
        openerLikes: Long? = null,
    ): NativeOfflineTrialTargets.EncodedPost {
        val id = (postId.get(savedPost) as Number).toLong()
        val floor = (postFloor.get(savedPost) as? Number)?.toInt() ?: 0
        val time = (postTime?.get(savedPost) as? Number)?.toInt()?.coerceAtLeast(0) ?: 0
        val identity = authorIdentity(savedPost)
        val agree = openerLikes ?: postAgreeCount.read(savedPost)
        val subposts = projectInlineSubposts(savedPost, authors)
        val portraits = author.get(savedPost)?.let(user::portraits).orEmpty() + subposts.flatMap { it.author?.portraits.orEmpty() }
        return NativeOfflineTrialTargets.EncodedPost(
            postId = id,
            floor = floor,
            createdAt = time,
            authorId = identity,
            agreeNum = agree ?: 0L,
            readable = NativeOfflineTrialExportPost(
                id, floor, time, identity, user.exportAuthor(author.get(savedPost), identity),
                contentItems(savedPost).flatMap(::exportBlocks), subposts, agree,
                (postSubPostNumber?.get(savedPost) as? Int)?.takeIf { it >= 0 },
            ),
            images = imagesForPost(savedPost).distinctBy { it.key },
            portraits = portraits.distinct(),
            proto = if (encodeNative) serialize.invoke(savedPost) as ByteArray else byteArrayOf(),
        )
    }

    private fun readSortType(dataValue: Any): Int? {
        val raw = (sortTypeField?.get(dataValue) as? Number)?.toInt()
        return raw?.takeIf { nativeOfflineTrialSortMode(it) != null }
    }

    private fun supportsHotSort(dataValue: Any): Boolean? {
        val typeField = pbSortTypeField ?: return null
        val items = (pbSortInfo?.get(dataValue) as? List<*>)?.filterNotNull().orEmpty()
        if (items.isEmpty()) return null
        return items.any { item -> (typeField.get(item) as? Number)?.toInt() == NativeOfflineTrialTargets.SORT_TYPE_HOT }
    }

    private fun currentPageNumber(dataValue: Any): Int? =
        page.get(dataValue)?.let { currentPage.get(it) as? Number }?.toInt()?.takeIf { it > 0 }

    private fun hotReplyPositions(dataValue: Any): Map<Long, Int> {
        val positions = LinkedHashMap<Long, Int>()
        (posts.get(dataValue) as? List<*>).orEmpty().forEach { candidate ->
            if (candidate == null || !ordinaryPost(candidate) || !isNativeOfflineTrialReplyFloor(postFloor.get(candidate) as? Int)) {
                return@forEach
            }
            val id = (postId.get(candidate) as Number).toLong()
            if (id !in positions) positions[id] = positions.size + 1
        }
        return positions
    }

    private fun readThreadAgreeCount(threadValue: Any): Long? = threadAgreeCount.read(threadValue)
        ?: (threadAgreeNum?.get(threadValue) as? Int)?.toLong()?.takeIf { it >= 0L }

    private fun encodeSingleUser(id: Long, value: Any, encodeNative: Boolean = false): NativeOfflineTrialTargets.EncodedUser =
        NativeOfflineTrialTargets.EncodedUser(
            userId = id,
            proto = if (encodeNative) serialize.invoke(value) as ByteArray else byteArrayOf(),
            portraits = user.portraits(value).distinct(),
            readable = user.exportAuthor(value, id),
        )

    private fun authorIdentity(savedPost: Any): Long? =
        (authorId.get(savedPost) as? Long)?.takeIf { it > 0 } ?: user.id(author.get(savedPost))

    private fun archiveUsers(dataValue: Any, savedPosts: List<Any>): Map<Long, Any> {
        val ids = LinkedHashSet<Long>()
        savedPosts.forEach { savedPost ->
            authorIdentity(savedPost)?.let(ids::add)
            inlineSubpostAuthorIds(savedPost).forEach(ids::add)
        }
        val candidates = (users.get(dataValue) as? List<*>).orEmpty() + savedPosts.mapNotNull { savedPost ->
            val value = author.get(savedPost) ?: return@mapNotNull null
            value.takeIf { user.id(value) == authorIdentity(savedPost) }
        } + savedPosts.flatMap(::inlineSubpostAuthorObjects)
        val byId = linkedMapOf<Long, Any>()
        candidates.filterNotNull().forEach { candidate ->
            val identity = user.id(candidate) ?: return@forEach
            if (identity !in ids) return@forEach
            byId[identity] = user.merge(byId[identity], candidate)
        }
        return byId
    }

    private fun mergePosts(existing: Any, incoming: Any): Any {
        val existingFloor = (postFloor.get(existing) as? Number)?.toInt() ?: 0
        val incomingFloor = (postFloor.get(incoming) as? Number)?.toInt() ?: 0
        val base = when {
            existingFloor == 1 -> if (incomingFloor == 1) incoming else existing
            existingFloor == 0 && incomingFloor > 1 -> incoming
            else -> existing
        }
        val donor = if (base === incoming) existing else incoming
        val updates = LinkedHashMap<NativeOfflineProtoField, Any?>()
        mergeCapturedBody(contentItems(base), contentItems(donor))?.let { updates[writablePostContent] = it }
        if (base !== existing && existingFloor > 1 && incomingFloor == 0) {
            updates[writablePostFloor] = existingFloor
        }
        val baseSubCount = (postSubPostNumber?.get(base) as? Number)?.toInt() ?: 0
        val donorSubCount = (postSubPostNumber?.get(donor) as? Number)?.toInt() ?: 0
        if (postSubPostNumber != null && donorSubCount > baseSubCount) {
            updates[postSubPostNumber] = donorSubCount
        }
        if (postSubPostList != null) {
            val baseItems = inlineSubpostItems(base)
            val donorItems = inlineSubpostItems(donor)
            val preferDonor = donorItems.size > baseItems.size
            val chosen = postSubPostList.get(if (preferDonor) donor else base)
            val enriched = if (preferDonor) mergeInlinePreviews(chosen, donorItems, baseItems)
                else mergeInlinePreviews(chosen, baseItems, donorItems)
            if (preferDonor || enriched != null) updates[postSubPostList] = enriched ?: chosen
        }
        if (postFloorSchema != null) {
            val baseSchema = (postFloorSchema.get(base) as? String).orEmpty()
            val donorSchema = (postFloorSchema.get(donor) as? String).orEmpty()
            if (baseSchema.isBlank() && donorSchema.isNotBlank()) {
                updates[postFloorSchema] = donorSchema
            }
        }
        if (postIsHotPost != null) {
            val baseHot = (postIsHotPost.get(base) as? Number)?.toInt() ?: 0
            val donorHot = (postIsHotPost.get(donor) as? Number)?.toInt() ?: 0
            if (baseHot == 0 && donorHot != 0) {
                updates[postIsHotPost] = donorHot
            }
        }
        if (postAgree != null && (postAgreeCount.read(donor) ?: 0L) > (postAgreeCount.read(base) ?: 0L)) {
            updates[postAgree] = postAgree.get(donor)
        }
        val baseAuthor = author.get(base)
        val donorAuthor = author.get(donor)
        val resolvedAuthorId = authorIdentity(base) ?: authorIdentity(donor)
        if (resolvedAuthorId != null && authorIdentity(base) == null) {
            updates[authorId] = resolvedAuthorId
        }
        if (donorAuthor != null && (resolvedAuthorId == null || user.id(donorAuthor) == resolvedAuthorId)) {
            val merged = user.merge(baseAuthor, donorAuthor)
            if (merged !== baseAuthor) updates[author] = merged
        }
        return if (updates.isEmpty()) base else post.copy(base, updates)
    }

    private fun mergeCapturedBody(base: List<Any>, donor: List<Any>): List<*>? = when {
        donor.isEmpty() -> null
        base.isEmpty() -> donor
        else -> imagesCodec?.mergeLongHints(base, donor)
    }

    private fun mergeInlinePreviews(container: Any?, chosen: List<Any>, other: List<Any>): Any? {
        val containerProto = subPostProto ?: return null
        val containerItems = subPostItems ?: return null
        val childProto = subPostListProto ?: return null
        val childId = subPostItemId ?: return null
        if (container == null || chosen.isEmpty() || other.isEmpty()) return null
        fun identity(item: Any): Long? = (childId.get(item) as? Long)?.takeIf { it > 0 }
        val otherById = LinkedHashMap<Long, Any>()
        other.forEach { item -> identity(item)?.let { otherById.putIfAbsent(it, item) } }
        val childContent = subPostItemContent
        var updated: MutableList<Any>? = null
        chosen.forEachIndexed { index, item ->
            val id = identity(item) ?: return@forEachIndexed
            val matched = otherById.remove(id) ?: return@forEachIndexed
            if (childContent == null) return@forEachIndexed
            val contents = mergeCapturedBody(subpostContentItems(item), subpostContentItems(matched))
                ?: return@forEachIndexed
            val items = updated ?: chosen.toMutableList().also { updated = it }
            items[index] = childProto.copy(item, mapOf(childContent to contents))
        }
        val merged = if (otherById.isEmpty()) updated else (updated ?: chosen.toMutableList()).apply { addAll(otherById.values) }
        return merged?.let { containerProto.copy(container, mapOf(containerItems to it)) }
    }

    private fun healSubPostPreview(
        entry: Any,
        postIdentity: Long,
        savedPreviews: List<Any>?,
        savedTotal: Int?,
    ): Any {
        if (savedPreviews.isNullOrEmpty() && (savedTotal == null || savedTotal <= 0)) return entry
        val updates = LinkedHashMap<NativeOfflineProtoField, Any?>()
        val currentCount = (postSubPostNumber?.get(entry) as? Number)?.toInt() ?: 0
        val targetCount = maxOf(currentCount, savedTotal ?: 0, savedPreviews?.size ?: 0)
        if (postSubPostNumber != null && targetCount > currentCount) {
            updates[postSubPostNumber] = targetCount
        }
        if (postSubPostList != null && subPostProto != null && subPostPid != null && subPostItems != null) {
            val existingItems = inlineSubpostItems(entry)
            if (existingItems.isEmpty() && !savedPreviews.isNullOrEmpty()) {
                val builtSubPost = subPostProto.build(
                    mapOf(
                        subPostPid to postIdentity,
                        subPostItems to savedPreviews,
                    ),
                )
                updates[postSubPostList] = builtSubPost
            }
        }
        return if (updates.isEmpty()) entry else post.copy(entry, updates)
    }

    private fun projectSubPostList(
        savedPost: Any,
        mergedUsers: Map<Long, Any>,
        localImages: Map<String, String>,
        unavailableImageText: String,
    ): Any? {
        val subPostField = postSubPostList ?: return null
        val spProto = subPostProto ?: return null
        val spItemsField = subPostItems ?: return null
        val splProto = subPostListProto ?: return null
        val currentSubPost = subPostField.get(savedPost) ?: return null
        val rawItems = inlineSubpostItems(savedPost)
        if (rawItems.isEmpty()) return null
        var changed = false
        val updatedItems = rawItems.map { item ->
            val itemUpdates = LinkedHashMap<NativeOfflineProtoField, Any?>()
            val uid = subpostAuthorId(item)
            if (uid != null && mergedUsers[uid] != null) {
                if (subPostItemAuthorId != null && (subPostItemAuthorId.get(item) as? Long) != uid) {
                    itemUpdates[subPostItemAuthorId] = uid
                }
                if (subPostItemAuthor != null) {
                    itemUpdates[subPostItemAuthor] = mergedUsers[uid]
                }
            }
            if (subPostItemContent != null) {
                val rawContent = (subPostItemContent.get(item) as? List<*>).orEmpty()
                    .filterNotNull().filter(content.type::isInstance)
                if (rawContent.isNotEmpty()) {
                    val projected = rawContent.map { node ->
                        projectContent(node, localImages, unavailableImageText)
                    }
                    if (projected != rawContent) {
                        itemUpdates[subPostItemContent] = projected
                    }
                }
            }
            if (itemUpdates.isEmpty()) {
                item
            } else {
                changed = true
                splProto.copy(item, itemUpdates)
            }
        }
        return if (!changed) null else spProto.copy(currentSubPost, mapOf(spItemsField to updatedItems))
    }

    private fun inlineSubpostItems(savedPost: Any): List<Any> {
        val subPostObj = postSubPostList?.get(savedPost) ?: return emptyList()
        val itemType = subPostListProto?.type ?: return emptyList()
        return (subPostItems?.get(subPostObj) as? List<*>).orEmpty().filterNotNull().filter(itemType::isInstance)
    }

    private fun projectInlineSubposts(savedPost: Any, authors: Map<Long, Any>): List<NativeOfflineTrialExportPost> =
        inlineSubpostItems(savedPost).mapNotNull { child ->
            val childId = (subPostItemId?.get(child) as? Long)?.takeIf { it > 0L } ?: return@mapNotNull null
            val childAuthorId = subpostAuthorId(child)
            val childAuthor = childAuthorId?.let(authors::get)
                ?: subPostItemAuthor?.get(child)?.takeIf { user.id(it) == childAuthorId }
            NativeOfflineTrialExportPost(
                postId = childId,
                floor = 0,
                createdAt = ((subPostItemTime?.get(child) as? Number)?.toInt() ?: 0).coerceAtLeast(0),
                authorId = childAuthorId,
                author = user.exportAuthor(childAuthor, childAuthorId),
                content = subpostContentItems(child).flatMap(::exportBlocks),
                agreeCount = subpostAgreeCount?.read(child),
            )
        }.distinctBy(NativeOfflineTrialExportPost::postId)

    private fun subpostAuthorId(item: Any): Long? =
        (subPostItemAuthorId?.get(item) as? Long)?.takeIf { it > 0 }
            ?: subPostItemAuthor?.get(item)?.let(user::id)

    private fun inlineSubpostAuthorIds(savedPost: Any): List<Long> =
        inlineSubpostItems(savedPost).mapNotNull(::subpostAuthorId)

    private fun inlineSubpostAuthorObjects(savedPost: Any): List<Any> =
        inlineSubpostItems(savedPost).mapNotNull { item -> subPostItemAuthor?.get(item) }

    fun decode(bytes: ByteArray, threadId: String): Any =
        decode(wireConstructor.newInstance(emptyArray<Class<*>>() as Any), bytes, threadId)

    private fun decode(wireInstance: Any, bytes: ByteArray, threadId: String): Any {
        require(bytes.isNotEmpty())
        val result = requireNotNull(parse.invoke(wireInstance, bytes, envelope.type))
        require(accepts(result, threadId)) { "Saved native PB response is invalid or belongs to another thread" }
        return result
    }

    private fun canonicalFirstPost(value: Any, originalFirst: Any): Any {
        val firstIdentity = (postId.get(originalFirst) as Number).toLong()
        val richerFirst = firstFloorFields.asReversed().asSequence().mapNotNull { it.get(value) }
            .firstOrNull { ordinaryPost(it) && (postFloor.get(it) as Number).toInt() == 1 &&
                (postId.get(it) as Number).toLong() == firstIdentity }
        return if (richerFirst == null) originalFirst else
            post.copy(originalFirst, mapOf(writablePostContent to contentItems(richerFirst)))
    }

    private fun retainedPosts(value: Any, limit: Int = Int.MAX_VALUE): List<Any> {
        val originalFirst = requireNotNull(firstPost(value))
        val firstIdentity = (postId.get(originalFirst) as Number).toLong()
        val canonicalFirst = canonicalFirstPost(value, originalFirst)
        val saved = LinkedHashMap<Long, Any>()
        saved[firstIdentity] = canonicalFirst
        for (candidate in (posts.get(value) as? List<*>).orEmpty()) {
            if (candidate == null || !ordinaryPost(candidate) || !isNativeOfflineTrialReplyFloor(postFloor.get(candidate) as? Int)) continue
            saved.putIfAbsent((postId.get(candidate) as Number).toLong(), candidate)
            if (limit != Int.MAX_VALUE && saved.size >= limit + 1) break
        }
        return saved.values.toList()
    }

    private fun retainedRepliesOnly(value: Any): List<Any> {
        val saved = LinkedHashMap<Long, Any>()
        for (candidate in (posts.get(value) as? List<*>).orEmpty()) {
            if (candidate == null || !ordinaryPost(candidate) || !isNativeOfflineTrialReplyFloor(postFloor.get(candidate) as? Int)) continue
            saved.putIfAbsent((postId.get(candidate) as Number).toLong(), candidate)
        }
        return saved.values.toList()
    }

    private fun hasOrdinaryPosts(value: Any): Boolean = (posts.get(value) as? List<*>).orEmpty().any {
        it != null && ordinaryPost(it) && isNativeOfflineTrialReplyFloor(postFloor.get(it) as? Int)
    }

    private fun ordinaryPost(value: Any): Boolean = postType.isInstance(value) &&
        (postId.get(value) as? Number)?.toLong()?.let { it > 0 } == true &&
        (postIsAd.get(value) as? Number)?.toInt()?.let { it != 0 } != true && contentItems(value).isNotEmpty()

    private fun firstPost(value: Any): Any? {
        val fromList = (posts.get(value) as? List<*>)?.filter {
        it != null && ordinaryPost(it) && (postFloor.get(it) as Number).toInt() == 1
    }?.distinctBy { postId.get(requireNotNull(it)) }?.singleOrNull()
        if (fromList != null) return fromList
        return firstFloorFields.asReversed().asSequence().mapNotNull { it.get(value) }
            .firstOrNull { ordinaryPost(it) && (postFloor.get(it) as? Number)?.toInt() == 1 }
    }

    private fun contentItems(value: Any): List<Any> = (postContent.get(value) as? List<*>).orEmpty()
        .filterNotNull().filter(content.type::isInstance)

    private fun subpostContentItems(value: Any): List<Any> = (subPostItemContent?.get(value) as? List<*>).orEmpty()
        .filterNotNull().filter(content.type::isInstance)

    private fun imagesForPost(value: Any): List<NativeOfflineTrialTargets.Image> {
        val owner = (postId.get(value) as? Long)?.takeIf { it > 0L }
        return contentItems(value).mapNotNull { imagesCodec?.image(it, owner) } +
            inlineSubpostItems(value).flatMap { child ->
                val identity = (subPostItemId?.get(child) as? Long)?.takeIf { it > 0L } ?: owner
                subpostContentItems(child).mapNotNull { imagesCodec?.image(it, identity) }
            }
    }

    private fun exportBlocks(value: Any): List<NativeOfflineTrialExportBlock> {
        imagesCodec?.let { return it.exportBlocks(value) }
        if (!content.type.isInstance(value)) return listOf(NativeOfflineTrialExportBlock.Missing)
        return when ((contentType.get(value) as? Number)?.toInt()) {
            NativeOfflinePbContentImages.TEXT_CONTENT_TYPE ->
                (contentText.get(value) as? String)?.let { listOf(NativeOfflineTrialExportBlock.Text(it)) }
                    ?: listOf(NativeOfflineTrialExportBlock.Missing)
            else -> listOf(NativeOfflineTrialExportBlock.Missing)
        }
    }

    private fun projectContent(value: Any, localImages: Map<String, String>, unavailableImageText: String): Any {
        val codec = imagesCodec
        if (codec != null) return codec.projectImage(value, localImages, unavailableImageText)
        if (!content.type.isInstance(value)) return value
        val type = (contentType.get(value) as? Number)?.toInt()
        if (type !in NativeOfflinePbContentImages.IMAGE_CONTENT_TYPES) return value
        return content.build(
            mapOf(
                writableContentType to NativeOfflinePbContentImages.TEXT_CONTENT_TYPE,
                writableContentText to unavailableImageText,
            ),
        )
    }
}

internal class NativeOfflinePbContentImages(cl: ClassLoader) {
    private val content = NativeOfflineProto("tbclient.PbContent", cl)
    val contentType: Class<*> get() = content.type
    private val typeField = protocolField(content.type, "type", Integer::class.java)
    private val writableContentType = content.field("type", Integer::class.java)
    private val writableContentText = content.field("text", String::class.java)
    private val mentionId = runCatching { content.field("uid", java.lang.Long::class.java) }.getOrNull()
    private val mentionPortrait = runCatching { content.field("portrait", String::class.java) }.getOrNull()
    private val linkFields = listOf("target_scheme", "scheme", "link").mapNotNull { name ->
        runCatching { content.field(name, String::class.java) }.getOrNull()
    }
    private val imageDisplayFields = listOf("cdn_src_active", "cdn_src", "src", "big_cdn_src", "big_src")
        .map { content.field(it, String::class.java) }
    private val imageOriginal = content.field("origin_src", String::class.java)
    private val imageLong = content.field("is_long_pic", Integer::class.java)
    private val showOriginalButton = content.field("show_original_btn", Integer::class.java)
    private val imagePicId: Field? = runCatching { protocolField(content.type, "pic_id", java.lang.Long::class.java) }.getOrNull()
    private val imageOriginSize: Field? = runCatching { protocolField(content.type, "origin_size", Integer::class.java) }.getOrNull()
    private fun dimension(name: String) = try { content.field(name, Integer::class.java) } catch (_: NoSuchFieldException) { null }
    private val imageWidth = dimension("width")
    private val imageHeight = dimension("height")
    private val imageSize = try { content.field("bsize", String::class.java) } catch (_: NoSuchFieldException) { null }
    private val imageScheme = try { content.field("scheme", String::class.java) } catch (_: NoSuchFieldException) { null }

    fun image(value: Any, postId: Long? = null): NativeOfflineTrialTargets.Image? {
        if (!isImage(value)) return null
        val aliases = imageDisplayFields.mapNotNull { remoteUrl(it.get(value)) }.distinct()
        val display = aliases.firstOrNull() ?: return null
        val original = remoteUrl(imageOriginal.get(value))
        val key = canonicalNativeOfflineImageKey(display, original)
        val picId = imagePicId?.let { (it.get(value) as? Number)?.toLong() }?.takeIf { it > 0L }
        val originSize = imageOriginSize?.let { (it.get(value) as? Number)?.toLong() }?.takeIf { it > 0L }
        return NativeOfflineTrialTargets.Image(
            key = key,
            displayUrl = display,
            originalUrl = original,
            displayAliases = aliases,
            longPicture = imageLong.get(value) == 1,
            picId = picId,
            postId = postId?.takeIf { it > 0L },
            originSize = originSize,
        )
    }

    fun mergeLongHints(base: List<*>, donor: List<*>): List<*>? {
        if (base.isEmpty() || donor.isEmpty()) return null
        val marked = buildSet {
            donor.forEach { node ->
                if (node != null && contentType.isInstance(node) && imageLong.get(node) == 1) {
                    imageIdentity(node)?.let(::add)
                }
            }
        }
        if (marked.isEmpty()) return null
        var updated: MutableList<Any?>? = null
        base.forEachIndexed { index, node ->
            if (node != null && contentType.isInstance(node) && imageLong.get(node) != 1 && imageIdentity(node) in marked) {
                val items = updated ?: base.toMutableList().also { updated = it }
                items[index] = content.copy(node, mapOf(imageLong to 1))
            }
        }
        return updated
    }

    private fun imageIdentity(value: Any): String? {
        if (!isImage(value)) return null
        val display = imageDisplayFields.firstNotNullOfOrNull { remoteUrl(it.get(value)) } ?: return null
        return canonicalNativeOfflineImageIdentity(display, remoteUrl(imageOriginal.get(value)))
    }

    fun exportBlocks(value: Any): List<NativeOfflineTrialExportBlock> {
        if (!content.type.isInstance(value)) return listOf(NativeOfflineTrialExportBlock.Missing)
        val type = (typeField.get(value) as? Number)?.toInt()
        val text = writableContentText.get(value) as? String
        val imageKey = if (type in IMAGE_CONTENT_TYPES) image(value)?.key else null
        val mention = if (type == MENTION_CONTENT_TYPE) {
            (mentionId?.get(value) as? Long)?.takeIf { it > 0 }?.let { NativeOfflineTrialLink.User(it) }
                ?: NativeOfflineTrialLink.Portrait.parse(mentionPortrait?.get(value) as? String)
        } else null
        val link = if (type != MENTION_CONTENT_TYPE && type != EMOTICON_CONTENT_TYPE && type !in IMAGE_CONTENT_TYPES) {
            linkFields.firstNotNullOfOrNull { NativeOfflineTrialLink.Web.parse(it.get(value) as? String) }
        } else null
        return projectNativeOfflineExportContent(type, text, imageKey, mention, link).map { block ->
            if (block is NativeOfflineTrialExportBlock.Image) {
                // The host's ordinary rich image uses bsize, not the optional width/height fields.
                val size = (imageSize?.get(value) as? String)?.split(',')
                val width = size?.getOrNull(0)?.toIntOrNull()?.takeIf { it > 0 }
                val height = size?.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 }
                block.copy(
                    width = width ?: (imageWidth?.get(value) as? Int)?.takeIf { it > 0 },
                    height = height ?: (imageHeight?.get(value) as? Int)?.takeIf { it > 0 },
                    meme = imageMemeRoute(imageScheme?.get(value) as? String),
                )
            } else block
        }
    }

    private fun imageMemeRoute(scheme: String?): Boolean {
        if (scheme == null || !scheme.startsWith("tiebaapp://router/portal?")) return false
        return try {
            val params = URI(scheme).rawQuery?.split('&')?.singleOrNull { it.startsWith("params=") }
                ?.substringAfter('=') ?: return false
            val route = JSONObject(URLDecoder.decode(params, "UTF-8"))
            route.optString("page") == "h5/openWebView" &&
                (route.optJSONObject("pageParams")?.optJSONObject("initData")?.optLong("memeId") ?: 0L) > 0L
        } catch (_: java.net.URISyntaxException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        } catch (_: JSONException) {
            false
        }
    }

    fun projectImage(
        value: Any,
        localImages: Map<String, String>,
        unavailableImageText: String,
        longImageKeys: MutableSet<String>? = null,
        onLocalPhoto: ((Any) -> Unit)? = null,
    ): Any {
        if (!isImage(value)) return value
        val descriptor = image(value)
        val local = descriptor?.let { localImages[it.key] }?.takeIf { it.startsWith("file:///") }
        if (local == null) return content.build(mapOf(writableContentType to TEXT_CONTENT, writableContentText to unavailableImageText))
        if (descriptor.longPicture) longImageKeys?.add(descriptor.key)
        val replacements = (imageDisplayFields + imageOriginal).associateWith { local as Any? }.toMutableMap()
        replacements[showOriginalButton] = 0
        return content.copy(value, replacements).also { projected ->
            if (onLocalPhoto != null && typeField.get(value) == PHOTO_CONTENT) onLocalPhoto(projected)
        }
    }

    private fun isImage(value: Any): Boolean = content.type.isInstance(value) &&
        (typeField.get(value) as? Number)?.toInt() in IMAGE_CONTENT_TYPES

    private fun remoteUrl(value: Any?): String? = (value as? String)?.trim()?.takeIf {
        it.startsWith("https://") || it.startsWith("http://")
    }

    private fun protocolField(owner: Class<*>, schemaMember: String, boxedType: Class<*>): Field {
        require(owner.name.startsWith("tbclient."))
        return owner.getDeclaredField(schemaMember).apply {
            require(!Modifier.isStatic(modifiers) && type == boxedType)
            isAccessible = true
        }
    }

    internal companion object {
        const val TEXT_CONTENT = 0
        const val TEXT_CONTENT_TYPE = TEXT_CONTENT
        private const val EMOTICON_CONTENT_TYPE = 2
        const val MENTION_CONTENT_TYPE = 4
        private const val PHOTO_CONTENT = 3
        val IMAGE_CONTENT_TYPES = setOf(PHOTO_CONTENT, 52)
    }
}

fun nativeOfflineTrialSortMode(sortType: Int?): NativeOfflineTrialTargets.SortMode? = when (sortType) {
    NativeOfflineTrialTargets.SORT_TYPE_ASC -> NativeOfflineTrialTargets.SortMode.ASC
    NativeOfflineTrialTargets.SORT_TYPE_DESC -> NativeOfflineTrialTargets.SortMode.DESC
    NativeOfflineTrialTargets.SORT_TYPE_HOT -> NativeOfflineTrialTargets.SortMode.HOT
    else -> null
}

internal class NativeOfflineProto(name: String, cl: ClassLoader) {
    val type: Class<*> = Class.forName(name, false, cl)
    private val builder = Class.forName("$name\$Builder", false, cl)
    private val constructor: Constructor<*> = builder.getConstructor()
    private val copyConstructor: Constructor<*> = builder.getConstructor(type)
    private val build = builder.getDeclaredMethod("build", Boolean::class.javaPrimitiveType!!).apply {
        require(!Modifier.isStatic(modifiers) && returnType == type); isAccessible = true
    }

    fun field(name: String, expected: Class<*>? = null): NativeOfflineProtoField {
        val source = type.getDeclaredField(name).apply {
            require(!Modifier.isStatic(modifiers) && (expected == null || type == expected)); isAccessible = true
        }
        val destination = builder.getDeclaredField(name).apply {
            require(!Modifier.isStatic(modifiers) && !Modifier.isFinal(modifiers) && type == source.type); isAccessible = true
        }
        return NativeOfflineProtoField(source, destination)
    }

    fun build(values: Map<NativeOfflineProtoField, Any?>): Any {
        val value = constructor.newInstance()
        values.forEach { (field, content) -> field.builder.set(value, content) }
        return requireNotNull(build.invoke(value, false))
    }

    fun copy(original: Any, values: Map<NativeOfflineProtoField, Any?>): Any {
        require(type.isInstance(original))
        val value = copyConstructor.newInstance(original)
        values.forEach { (field, content) -> field.builder.set(value, content) }
        return requireNotNull(build.invoke(value, false))
    }
}

internal class NativeOfflineProtoField(private val source: Field, val builder: Field) {
    val type: Class<*> get() = source.type
    fun get(value: Any): Any? = source.get(value)
}
