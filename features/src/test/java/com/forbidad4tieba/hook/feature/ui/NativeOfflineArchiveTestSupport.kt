package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.feature.ui.NativeOfflineArchiveDb.HotPageWrite
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialSubfloorTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets.HotPage
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportAuthor
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportBlock
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportPost
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialCachedPost
import com.forbidad4tieba.hook.ui.UiText.NativeOfflineTrial as Text
import java.io.InputStream
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import sun.misc.Unsafe

abstract class NativeOfflineArchiveTestBase {
    @get:Rule val temporary = TemporaryFolder()

    internal val sampleJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10)

    internal val samplePng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00)

    internal val portableStamp = NativeOfflinePortableArchive.STORAGE_KEY

    internal fun List<NativeOfflineTrialTargets.HotOrder>.asHotPages(): List<HotPageWrite> =
        groupBy { it.onlyAuthor to it.page }.map { (key, ranks) ->
            HotPageWrite(key.first, key.second, ranks.associate { it.postId to it.position })
        }

    internal fun checkCaptureOrder(
        db: InMemoryArchiveDb = InMemoryArchiveDb(),
        test: (NativeOfflineArchiveSession, ScheduledExecutorService, () -> NativeOfflineArchiveRepository.PortableReaderArchive) -> Unit,
    ) {
        val repo = NativeOfflineArchiveRepository(temporary.newFolder()) { db }
        val worker = Executors.newSingleThreadScheduledExecutor()
        val session = storageSession(repo, worker)
        try {
            test(session, worker) { requireNotNull(repo.readPortableReaderArchive("34", "1001", portableStamp)) }
        } finally {
            session.cancel()
            worker.shutdownNow()
        }
    }

    internal fun beginRequest(
        capture: NativeOfflineTrialRequestCapture,
        mode: NativeOfflineTrialTargets.SortMode,
        onlyAuthor: Boolean = false,
        page: Int = 1,
        isExplicitPagination: Boolean = false,
    ): Any = Any().also { model ->
        requireNotNull(capture.begin(model, NativeOfflineTrialRequestCapture.Visit(1L, "1001"),
            NativeOfflineTrialReloadTargets.ReloadRequest(
                NativeOfflineTrialReloadTargets.Kind.FULL, "1001", null, mode, onlyAuthor, isExplicitPagination, page,
            )))
    }

    internal fun publishPage(session: NativeOfflineArchiveSession, capture: NativeOfflineTrialRequestCapture, model: Any, vararg postIds: Long) {
        val ticket = requireNotNull(capture.complete(model, 0, accepted = true) { true })
        val request = ticket.request
        val sortType = when (request.sortMode) {
            NativeOfflineTrialTargets.SortMode.ASC -> NativeOfflineTrialTargets.SORT_TYPE_ASC
            NativeOfflineTrialTargets.SortMode.DESC -> NativeOfflineTrialTargets.SORT_TYPE_DESC
            NativeOfflineTrialTargets.SortMode.HOT -> NativeOfflineTrialTargets.SORT_TYPE_HOT
            else -> error("Unexpected test sort ${request.sortMode}")
        }
        val extracted = NativeOfflineTrialTargets.ExtractedCapture(
            1, "Thread", "Forum", sortType.takeUnless { request.onlyAuthor },
            request.pageNumber == 1 && !request.isExplicitPagination,
            postIds.map { postId ->
                NativeOfflineTrialTargets.EncodedPost(postId, postId.toInt(), 1, 1L, 0L,
                    NativeOfflineTrialExportPost(postId, postId.toInt(), 1, 1L, null, emptyList()), emptyList(), emptyList())
            },
            emptyList(),
            HotPage(request.onlyAuthor, request.pageNumber, postIds.withIndex().associate { (index, id) -> id to index + 1 })
                .takeIf { request.sortMode == NativeOfflineTrialTargets.SortMode.HOT },
        )
        session.enqueueCapture(NativeOfflineTrialTargets.Capture(1, extracted), ticket)
    }

    internal fun storageSession(
        repository: NativeOfflineArchiveRepository,
        worker: ScheduledExecutorService,
        openCachedPreview: ((String, Long) -> InputStream?)? = null,
        nanoTime: () -> Long = System::nanoTime,
        openCachedLegacyAvatar: ((String, Int, Long) -> InputStream?)? = null,
        viewedOriginals: NativeOfflineViewedOriginals = NativeOfflineViewedOriginals(),
        openCachedOriginal: ((NativeOfflineViewedOriginals.Entry, Long?) -> InputStream?)? = null,
        openDownloadedOriginal: ((NativeOfflineTrialTargets.Image, Long) -> InputStream?)? = null,
        extractSubfloor: ((NativeOfflineTrialSubfloorTargets.Page) -> NativeOfflineTrialSubfloorTargets.ExtractedPage)? = null,
        storeAvatarFromUrl: (String, String, String, Long, Long) -> NativeOfflineArchiveDb.AvatarRecord? =
            repository::storeAvatarFromUrl,
        isCurrent: () -> Boolean = { true },
        openCachedLegacyImage: ((String, Int, Long) -> InputStream?)? = null,
        encodeCachedPost: ((NativeOfflineTrialCachedPost) -> NativeOfflineTrialTargets.EncodedReply)? = null,
    ): NativeOfflineArchiveSession {
        val unsafeField = Unsafe::class.java.getDeclaredField("theUnsafe").apply { isAccessible = true }
        val unsafe = unsafeField.get(null) as Unsafe
        val targets = unsafe.allocateInstance(NativeOfflineTrialTargets::class.java) as NativeOfflineTrialTargets
        val protocol = NativeOfflineTrialTargets::class.java.getDeclaredField("protocol").apply { isAccessible = true }
        protocol.set(targets, unsafe.allocateInstance(protocol.type))
        return NativeOfflineArchiveSession(
            repository, targets, null, null, temporary.newFolder(), viewedOriginals,
            "34", "1001", worker, isCurrent,
            extractCapture = { capture, _ -> capture.response as NativeOfflineTrialTargets.ExtractedCapture },
            openCachedPreview = openCachedPreview,
            nanoTime = nanoTime,
            openCachedLegacyAvatar = openCachedLegacyAvatar,
            storeAvatarFromUrl = storeAvatarFromUrl,
            openCachedOriginal = openCachedOriginal,
            extractSubfloor = extractSubfloor,
            openDownloadedOriginal = openDownloadedOriginal,
            openCachedLegacyImage = openCachedLegacyImage,
            encodeCachedPost = encodeCachedPost ?: targets::encodeCachedPost,
        )
    }

    internal fun portableHeader(title: String = "Thread") =
        NativeOfflineArchiveDb.ThreadHeaderWrite(title, "Forum", 0, portableStamp, byteArrayOf(), savedAt = 1L)

    internal fun portablePost(id: Long, floor: Int, time: Int, body: String = "body-$id", author: Long = 1L) =
        NativeOfflineArchiveDb.PostRecord(id, floor, time, author, proto = byteArrayOf(), portable = NativeOfflinePortableArchive.encodePost(
            NativeOfflineTrialExportPost(id, floor, time, author, null, listOf(NativeOfflineTrialExportBlock.Text(body))),
        ))

    @Suppress("UNCHECKED_CAST")
    internal fun stageSession(
        session: NativeOfflineArchiveSession,
        posts: List<NativeOfflineArchiveDb.PostRecord> = emptyList(),
        hotOrders: List<NativeOfflineTrialTargets.HotOrder> = emptyList(),
        header: NativeOfflineArchiveDb.ThreadHeaderWrite? = null,
        defaultSortType: Int? = null,
    ) {
        val type = NativeOfflineArchiveSession::class.java
        val pendingPosts = type.getDeclaredField("pendingPosts").apply { isAccessible = true }
            .get(session) as MutableMap<Long, NativeOfflineArchiveDb.PostRecord>
        posts.forEach { pendingPosts[it.postId] = it }
        val pendingPages = type.getDeclaredField("pendingHotPages").apply { isAccessible = true }
            .get(session) as MutableList<HotPageWrite>
        pendingPages.addAll(hotOrders.asHotPages())
        if (defaultSortType != null) {
            type.getDeclaredField("pendingDefaultSortType").apply { isAccessible = true }.set(session, defaultSortType)
        }
        if (header != null) {
            type.getDeclaredField("pendingHeader").apply { isAccessible = true }.set(session, header)
            type.getDeclaredField("hasHeader").apply { isAccessible = true }.setBoolean(session, true)
        }
    }

    internal fun flushSession(session: NativeOfflineArchiveSession) {
        NativeOfflineArchiveSession::class.java.getDeclaredMethod("flushNow").apply { isAccessible = true }.invoke(session)
    }

    internal class InMemoryArchiveDb : NativeOfflineArchiveDb {
        var beforeApply: ((NativeOfflineArchiveDb.BatchWrite) -> Unit)? = null
        var beforeReadAvatar: ((String) -> Unit)? = null
        var lastBatch: NativeOfflineArchiveDb.BatchWrite? = null
        var allowThreadListing = true
        var allowNativeThreadRead = true
        private var nextGenerationId = 0L
        private fun key(thread: NativeOfflineArchiveDb.ThreadKey): String = "${thread.threadId}\u0000${thread.hostStamp}"
        private fun threadId(key: String): String = key.substringBefore('\u0000')
        private fun hostStamp(key: String): String = key.substringAfter('\u0000')
        private val threads = LinkedHashMap<String, NativeOfflineArchiveDb.ThreadRecord>()
        private val nativeHeaders = HashMap<String, ByteArray>()
        private val posts = HashMap<String, LinkedHashMap<Long, NativeOfflineArchiveDb.PostRecord>>()
        private val subfloorHotOrders = HashMap<String, LinkedHashMap<Pair<Long, Long>, NativeOfflineArchiveDb.SubfloorHotOrder>>()
        private val hotOrders = HashMap<String, LinkedHashMap<Pair<Boolean, Long>, NativeOfflineTrialTargets.HotOrder>>()
        private val subfloorMetas = HashMap<String, HashMap<Long, NativeOfflineArchiveDb.SubfloorMetaRecord>>()
        private val subposts = HashMap<String, HashMap<Long, LinkedHashMap<Long, NativeOfflineArchiveDb.SubpostRecord>>>()
        private val users = HashMap<Pair<String, Long>, ByteArray>()
        private val readableUsers = HashMap<Pair<String, Long>, String>()
        private val threadUsers = HashMap<String, LinkedHashSet<Long>>()
        private val media = HashMap<String, NativeOfflineArchiveDb.MediaRecord>()
        private val threadMedia = HashMap<String, LinkedHashSet<String>>()
        private val avatars = HashMap<String, NativeOfflineArchiveDb.AvatarRecord>()
        private val threadAvatars = HashMap<String, LinkedHashSet<String>>()

        override fun listThreads(): List<NativeOfflineArchiveDb.ThreadSummary> {
            check(allowThreadListing) { "Unexpected account-wide thread listing" }
            return threads.values.sortedWith(compareByDescending<NativeOfflineArchiveDb.ThreadRecord> { it.updatedAt }.thenByDescending { it.threadId })
                .map { t ->
                    val thread = threadKey(t.threadId, t.hostStamp)
                    val ms = threadMedia[thread].orEmpty().mapNotNull { media[it] }
                    val counts = saveCounts(thread, ms)
                    NativeOfflineArchiveDb.ThreadSummary(
                        threadId = t.threadId,
                        title = t.title,
                        forumName = t.forumName,
                        hostStamp = t.hostStamp,
                        defaultSortType = t.defaultSortType,
                        savedAt = t.savedAt,
                        updatedAt = t.updatedAt,
                        replyCount = counts.replyCount,
                        subfloorCount = counts.subfloorCount,
                        mediaCount = counts.mediaCount,
                        originalCount = counts.originalCount,
                        mediaBytes = ms.sumOf { it.byteSize + it.previewByteSize },
                        hasHotOrder = hotOrders[threadKey(t.threadId, t.hostStamp)]?.values.orEmpty().any {
                            !it.onlyAuthor && posts[threadKey(t.threadId, t.hostStamp)]?.get(it.postId)?.floor != 1
                        },
                        portableCoverage = readPortableCoverage(t.generationId),
                    )
                }
        }

        override fun readSaveCounts(key: NativeOfflineArchiveDb.ThreadKey): NativeOfflineArchiveDb.SaveCounts? {
            val thread = key(key)
            if (thread !in threads) return null
            return saveCounts(thread, threadMedia[thread].orEmpty().mapNotNull { media[it] })
        }

        private fun saveCounts(thread: String, records: List<NativeOfflineArchiveDb.MediaRecord>) = NativeOfflineArchiveDb.SaveCounts(
            replyCount = posts[thread]?.values?.count { it.floor != 1 } ?: 0,
            subfloorCount = subposts[thread]?.count { it.value.isNotEmpty() } ?: 0,
            mediaCount = records.size,
            originalCount = records.count { it.original },
            subreplyCount = subposts[thread]?.values?.sumOf { it.size } ?: 0,
        )

        override fun readThread(key: NativeOfflineArchiveDb.ThreadKey): NativeOfflineArchiveDb.ThreadRecord? = threads[key(key)]

        override fun findGenerationId(key: NativeOfflineArchiveDb.ThreadKey): Long? = readThread(key)?.generationId

        private fun threadKeyFor(generationId: Long): NativeOfflineArchiveDb.ThreadKey =
            threads.values.single { it.generationId == generationId }.let { NativeOfflineArchiveDb.ThreadKey(it.threadId, it.hostStamp) }

        override fun readPostOrder(generationId: Long, includeMissingParents: Boolean): List<NativeOfflineTrialTargets.PostOrderHint> {
            val key = threadKeyFor(generationId)
            val order = readPosts(key).map { row ->
                NativeOfflineTrialTargets.PostOrderHint(row.postId, row.floor, row.createdAt, row.authorId)
            }
            if (!includeMissingParents) return order
            val missingParents = subposts[this.key(key)].orEmpty().keys - order.mapTo(HashSet()) { it.postId }
            return order + missingParents.map { NativeOfflineTrialTargets.PostOrderHint(it, 0, 0, null) }
        }

        override fun readThreadState(key: NativeOfflineArchiveDb.ThreadKey, includePostMetadata: Boolean): NativeOfflineArchiveDb.ThreadState =
            NativeOfflineArchiveDb.ThreadState(
                hasHeader = key(key) in threads,
                posts = posts[key(key)]?.mapValues {
                    NativeOfflineArchiveDb.KnownPostState(
                        floor = it.value.floor,
                        authorId = it.value.authorId,
                        agreeNum = it.value.agreeNum,
                    )
                }.orEmpty().takeIf { includePostMetadata }.orEmpty(),
                mediaStates = threadMedia[key(key)].orEmpty().mapNotNull { mediaKey -> media[mediaKey]?.let { mediaKey to it } }.toMap(),
                avatars = readThreadAvatars(key),
            )

        override fun readHotOrders(key: NativeOfflineArchiveDb.ThreadKey): List<NativeOfflineTrialTargets.HotOrder> =
            hotOrders[key(key)]?.values.orEmpty().toList()

        override fun readSubfloorHotOrders(key: NativeOfflineArchiveDb.ThreadKey, parentIds: Set<Long>?) =
            subfloorHotOrders[key(key)]?.values.orEmpty().filter { parentIds == null || it.parentId in parentIds }

        fun readPosts(key: NativeOfflineArchiveDb.ThreadKey): List<NativeOfflineArchiveDb.PostRecord> =
            posts[key(key)]?.values.orEmpty().sortedWith(
                compareBy<NativeOfflineArchiveDb.PostRecord>(
                    { when { it.floor == 1 -> 0; it.floor > 1 -> 1; else -> 2 } },
                    { if (it.floor > 0) it.floor else Int.MAX_VALUE },
                    { if (it.createdAt > 0) it.createdAt else Int.MAX_VALUE },
                    { it.postId },
                ),
            )

        override fun readStoredPost(generationId: Long, postId: Long, parentId: Long?): String? {
            val storageKey = key(threadKeyFor(generationId))
            return if (parentId == null) posts[storageKey]?.get(postId)?.portable else subposts[storageKey]?.get(parentId)?.get(postId)?.portable
        }

        override fun readSubpostIds(generationId: Long, parentId: Long, ids: Collection<Long>): Set<Long> =
            ids.filterTo(HashSet()) { it in subposts[key(threadKeyFor(generationId))]?.get(parentId).orEmpty() }

        override fun readPortableAuthors(hostStamp: String, userIds: Set<Long>): Map<Long, NativeOfflineTrialExportAuthor> =
            userIds.mapNotNull { id -> readableUsers[hostStamp to id]?.let { NativeOfflinePortableArchive.decodeAuthor(it, id) } }
                .associateBy { it.userId }
        override fun readLinkedUserIds(generationId: Long, userIds: List<Long>): Set<Long> =
            userIds.filterTo(HashSet()) { it in threadUsers[key(threadKeyFor(generationId))].orEmpty() }
        override fun readLinkedMediaKeys(generationId: Long, keys: List<String>): Set<String> =
            keys.filterTo(HashSet()) { it in threadMedia[key(threadKeyFor(generationId))].orEmpty() }
        override fun readLinkedAvatarKeys(generationId: Long, keys: List<String>): Set<String> =
            keys.filterTo(HashSet()) { it in threadAvatars[key(threadKeyFor(generationId))].orEmpty() }

        override fun readPortableSubfloor(
            key: NativeOfflineArchiveDb.ThreadKey, parentId: Long, order: NativeOfflineArchiveDb.SubfloorOrder, offset: Int, limit: Int,
        ): NativeOfflinePortableArchive.Content? {
            val parent = posts[key(key)]?.get(parentId)
            val reader = portableRows(key, listOfNotNull(parent), emptyList())
            val children = readSubposts(key, parentId)
            val ranks = readSubfloorHotOrders(key).filter { it.current && it.parentId == parentId }.associateBy { it.postId }
            val ordered = when (order) {
                NativeOfflineArchiveDb.SubfloorOrder.HOT -> children.sortedWith(compareBy(
                    { ranks[it.subpostId] == null }, { ranks[it.subpostId]?.page ?: Int.MAX_VALUE },
                    { ranks[it.subpostId]?.position ?: Int.MAX_VALUE }, { if (it.createdAt > 0) it.createdAt else Int.MAX_VALUE }, { it.subpostId }))
                NativeOfflineArchiveDb.SubfloorOrder.EARLIEST -> children
            }
            ordered.drop(offset).take(limit).forEach { child ->
                reader.add(child.subpostId, 0, child.createdAt, child.authorId, child.portable, parentId)
            }
            return reader.result(NativeOfflinePortableArchive.Coverage.COMPLETE) { emptyMap() }
        }

        override fun readPortableCoverage(generationId: Long): NativeOfflinePortableArchive.Coverage {
            val key = threadKeyFor(generationId)
            val rows = readPosts(key)
            val childrenByParent = subposts[this.key(key)].orEmpty()
            val projected = rows.map { it.portable } + childrenByParent.values.flatMap { children ->
                children.values.map { it.portable }
            }
            val missingParent = childrenByParent.any { (id, children) -> children.isNotEmpty() && id !in posts[this.key(key)].orEmpty() }
            return NativeOfflinePortableArchive.Coverage.fromPresence(projected.any { it != null }, rows.isEmpty() || missingParent || projected.any { it == null })
        }

        override fun readPortableContent(key: NativeOfflineArchiveDb.ThreadKey): NativeOfflinePortableArchive.Content? =
            portableRows(key, readPosts(key), subposts[this.key(key)].orEmpty().keys).result { emptyMap() }

        override fun readPortablePage(
            generationId: Long, hostStamp: String, postIds: List<Long>, coverage: NativeOfflinePortableArchive.Coverage,
        ): NativeOfflinePortableArchive.Content? {
            val key = threadKeyFor(generationId)
            check(key.hostStamp == hostStamp)
            val canonical = hostStamp == NativeOfflinePortableArchive.STORAGE_KEY
            val reader = portableRows(key, postIds.mapNotNull { posts[this.key(key)]?.get(it) }, if (canonical) emptyList() else postIds)
            if (canonical) postIds.forEach(reader::addAbsentParent)
            return reader.result(coverage) { emptyMap() }
        }

        private fun portableRows(
            key: NativeOfflineArchiveDb.ThreadKey, rows: List<NativeOfflineArchiveDb.PostRecord>, parentIds: Iterable<Long>,
        ): NativeOfflinePortableArchive.ContentReader {
            val reader = NativeOfflinePortableArchive.ContentReader()
            rows.forEach { post -> reader.add(post.postId, post.floor, post.createdAt, post.authorId, post.portable) }
            parentIds.forEach { parent ->
                readSubposts(key, parent).forEach { child ->
                    reader.add(child.subpostId, 0, child.createdAt, child.authorId, child.portable, parent)
                }
            }
            return reader
        }

        fun readSubposts(key: NativeOfflineArchiveDb.ThreadKey, parentPostId: Long): List<NativeOfflineArchiveDb.SubpostRecord> =
            subposts[key(key)]?.get(parentPostId)?.values.orEmpty().sortedWith(
                compareBy<NativeOfflineArchiveDb.SubpostRecord>(
                    { if (it.createdAt > 0) it.createdAt else Int.MAX_VALUE },
                    { it.subpostId },
                ),
            )

        override fun readSubfloorCounts(key: NativeOfflineArchiveDb.ThreadKey): Map<Long, Int> =
            subposts[key(key)].orEmpty().mapValues { it.value.size }.filterValues { it > 0 }

        override fun readMedia(key: String): NativeOfflineArchiveDb.MediaRecord? = media[key]

        override fun readThreadMedia(key: NativeOfflineArchiveDb.ThreadKey): List<NativeOfflineArchiveDb.MediaRecord> =
            threadMedia[key(key)].orEmpty().mapNotNull { media[it] }

        override fun readAvatar(key: String): NativeOfflineArchiveDb.AvatarRecord? {
            beforeReadAvatar?.invoke(key)
            return avatars[key]
        }

        override fun readThreadAvatars(key: NativeOfflineArchiveDb.ThreadKey): List<NativeOfflineArchiveDb.AvatarRecord> =
            threadAvatars[key(key)].orEmpty().mapNotNull { avatars[it] }

        override fun applyBatch(key: NativeOfflineArchiveDb.ThreadKey, batch: NativeOfflineArchiveDb.BatchWrite) {
            beforeApply?.invoke(batch)
            lastBatch = batch
            val threadKey = key(key)
            val threadId = key.threadId
            batch.threadHeader?.let { h ->
                val existing = threads[threadKey]
                threads[threadKey] = NativeOfflineArchiveDb.ThreadRecord(
                    generationId = existing?.generationId ?: ++nextGenerationId,
                    threadId = threadId,
                    title = h.title.ifEmpty { existing?.title.orEmpty() },
                    forumName = h.forumName.ifEmpty { existing?.forumName.orEmpty() },
                    stage = h.stage,
                    hostStamp = h.hostStamp,
                    defaultSortType = batch.defaultSortType ?: h.defaultSortType ?: existing?.defaultSortType ?: 0,
                    savedAt = existing?.savedAt ?: h.savedAt,
                    updatedAt = batch.updatedAt,
                    firstSaveInfo = batch.firstSaveInfo ?: existing?.firstSaveInfo,
                    lastSaveInfo = batch.lastSaveInfo ?: existing?.lastSaveInfo,
                )
                nativeHeaders[threadKey] = h.headerProto
            }
            batch.users.forEach {
                users[key.hostStamp to it.userId] = it.proto
                it.portable?.let { json -> readableUsers[key.hostStamp to it.userId] = json }
            }
            batch.media.forEach { incoming -> media[incoming.key] = media[incoming.key]?.mergedWith(incoming) ?: incoming }
            batch.avatars.forEach { avatars[it.key] = it }
            if (threadKey !in threads) return
            val postMap = posts.getOrPut(threadKey) { LinkedHashMap() }
            batch.posts.forEach { incoming ->
                val existing = postMap[incoming.postId]
                if (existing == null) {
                    postMap[incoming.postId] = incoming
                } else {
                    val replaceMetadata = AndroidSqliteArchiveDb.shouldReplacePostMetadata(existing.floor, incoming.floor)
                    postMap[incoming.postId] = NativeOfflineArchiveDb.PostRecord(
                        postId = existing.postId,
                        floor = if (replaceMetadata) incoming.floor else existing.floor,
                        createdAt = if (replaceMetadata && incoming.createdAt > 0) incoming.createdAt else existing.createdAt,
                        authorId = if (replaceMetadata) (incoming.authorId ?: existing.authorId) else (existing.authorId ?: incoming.authorId),
                        agreeNum = maxOf(existing.agreeNum, incoming.agreeNum),
                        proto = incoming.proto,
                        portable = incoming.portable ?: existing.portable,
                    )
                }
            }
            val orderMap = hotOrders.getOrPut(threadKey) { LinkedHashMap() }
            batch.hotPages.forEach { page ->
                orderMap.replaceAll { _, order ->
                    if (order.onlyAuthor == page.onlyAuthor && (page.replacesRanking || order.page == page.page && order.postId !in page.positions)) {
                        order.copy(current = false)
                    } else order
                }
                page.positions.forEach { (postId, position) ->
                    require(postId in postMap && position > 0)
                    orderMap[page.onlyAuthor to postId] = NativeOfflineTrialTargets.HotOrder(page.onlyAuthor, postId, page.page, position)
                }
            }
            val metaMap = subfloorMetas.getOrPut(threadKey) { HashMap() }
            batch.subfloorMetas.forEach { metaMap[it.parentPostId] = it }
            val subMap = subposts.getOrPut(threadKey) { HashMap() }
            batch.subposts.forEach { sub ->
                val parent = subMap.getOrPut(sub.parentPostId) { LinkedHashMap() }
                val existing = parent[sub.subpostId]
                parent[sub.subpostId] = sub.copy(
                    createdAt = sub.createdAt.takeIf { it > 0 } ?: existing?.createdAt ?: 0,
                    authorId = sub.authorId ?: existing?.authorId,
                )
            }
            val subOrder = subfloorHotOrders.getOrPut(threadKey) { LinkedHashMap() }
            batch.subfloorHotPages.forEach { page ->
                subOrder.replaceAll { _, rank ->
                    if (rank.parentId == page.parentId && (page.replacesRanking || rank.page == page.page)) rank.copy(current = false) else rank
                }
                page.positions.forEach { (postId, position) ->
                    require(subMap[page.parentId]?.containsKey(postId) == true && position > 0)
                    subOrder[page.parentId to postId] = NativeOfflineArchiveDb.SubfloorHotOrder(page.parentId, postId, page.page, position)
                }
            }
            threadMedia.getOrPut(threadKey) { LinkedHashSet() }.addAll(batch.threadMediaKeys)
            threadAvatars.getOrPut(threadKey) { LinkedHashSet() }.addAll(batch.threadAvatarKeys)
            val linkedUsers = threadUsers.getOrPut(threadKey) { LinkedHashSet() }
            linkedUsers.addAll(batch.threadUserIds)
            batch.users.forEach { linkedUsers += it.userId }
            if (batch.threadHeader == null || batch.firstSaveInfo != null || batch.lastSaveInfo != null) {
                threads[threadKey] = threads.getValue(threadKey).copy(
                    defaultSortType = batch.defaultSortType ?: threads.getValue(threadKey).defaultSortType,
                    updatedAt = batch.updatedAt,
                    firstSaveInfo = batch.firstSaveInfo ?: threads.getValue(threadKey).firstSaveInfo,
                    lastSaveInfo = batch.lastSaveInfo ?: threads.getValue(threadKey).lastSaveInfo,
                )
            }
        }

        override fun deleteThread(threadId: String): NativeOfflineArchiveDb.DeleteResult {
            val keys = threads.keys.filter { this.threadId(it) == threadId }
            val removed = keys.isNotEmpty()
            keys.forEach {
                threads.remove(it)
                nativeHeaders.remove(it)
                posts.remove(it)
                hotOrders.remove(it)
                subfloorHotOrders.remove(it)
                subfloorMetas.remove(it)
                subposts.remove(it)
                threadUsers.remove(it)
                threadMedia.remove(it)
                threadAvatars.remove(it)
            }
            return collectOrphans(removed)
        }

        override fun deleteAllThreads(): NativeOfflineArchiveDb.DeleteResult {
            val removed = threads.isNotEmpty()
            threads.clear()
            nativeHeaders.clear()
            posts.clear()
            hotOrders.clear()
            subfloorHotOrders.clear()
            subfloorMetas.clear()
            subposts.clear()
            threadUsers.clear()
            threadMedia.clear()
            threadAvatars.clear()
            return collectOrphans(removed)
        }

        private fun collectOrphans(deleted: Boolean): NativeOfflineArchiveDb.DeleteResult {
            val referencedUsers = LinkedHashSet<Pair<String, Long>>()
            posts.forEach { (threadKey, map) ->
                map.values.mapNotNullTo(referencedUsers) { post -> post.authorId?.let { hostStamp(threadKey) to it } }
            }
            subposts.forEach { (threadKey, map) ->
                map.values.forEach { subs ->
                    subs.values.mapNotNullTo(referencedUsers) { subpost -> subpost.authorId?.let { hostStamp(threadKey) to it } }
                }
            }
            threadUsers.forEach { (threadKey, ids) -> ids.mapTo(referencedUsers) { hostStamp(threadKey) to it } }
            users.keys.removeAll { it !in referencedUsers }
            readableUsers.keys.removeAll { it !in referencedUsers }
            val referencedMedia = threadMedia.values.flatten().toSet()
            val orphanMedia = ArrayList<String>()
            media.keys.filter { it !in referencedMedia }.forEach { key ->
                val rec = media.remove(key) ?: return@forEach
                orphanMedia += rec.relPath
                rec.galleryRelPath?.takeUnless { it == rec.relPath || it == rec.previewRelPath }?.let(orphanMedia::add)
                rec.previewRelPath?.let { orphanMedia += it }
            }
            val referencedAvatars = threadAvatars.values.flatten().toSet()
            val orphanAvatars = ArrayList<String>()
            avatars.keys.filter { it !in referencedAvatars }.forEach { key ->
                val rec = avatars.remove(key) ?: return@forEach
                orphanAvatars += rec.relPath
            }
            return NativeOfflineArchiveDb.DeleteResult(deleted, orphanMedia, orphanAvatars)
        }

        override fun close() = Unit

        private fun threadKey(threadId: String, hostStamp: String): String = "$threadId\u0000$hostStamp"
    }
}
