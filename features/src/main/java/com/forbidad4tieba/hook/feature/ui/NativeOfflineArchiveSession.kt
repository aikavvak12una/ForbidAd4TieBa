package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.feature.shared.ImageOriginalUrlPolicy
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportAuthor
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportPost
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialImageCache
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReplyCapture
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialSubfloorTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialCachedPost
import java.io.File
import java.io.InputStream
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.ArrayDeque

internal class NativeOfflineArchiveSession(
    private val repository: NativeOfflineArchiveRepository,
    private val targets: NativeOfflineTrialTargets,
    private val subfloorTargets: NativeOfflineTrialSubfloorTargets?,
    imageCache: NativeOfflineTrialImageCache?,
    cacheDir: File,
    viewedOriginals: NativeOfflineViewedOriginals,
    private val accountId: String,
    private val threadId: String,
    private val worker: ScheduledExecutorService,
    private val isCurrent: () -> Boolean,
    private val extractCapture: (NativeOfflineTrialTargets.Capture, String) -> NativeOfflineTrialTargets.ExtractedCapture = targets::extractCapture,
    openCachedPreview: ((String, Long) -> InputStream?)? = imageCache?.let { it::openPreview },
    private val nanoTime: () -> Long = System::nanoTime,
    openCachedLegacyAvatar: ((String, Int, Long) -> InputStream?)? = imageCache?.let { cache ->
        { source, type, limit -> cache.openLegacyAvatar(cacheDir, source, type, limit) }
    },
    storeAvatarFromUrl: (String, String, String, Long, Long) -> NativeOfflineArchiveDb.AvatarRecord? =
        repository::storeAvatarFromUrl,
    openCachedOriginal: ((NativeOfflineViewedOriginals.Entry, Long?) -> InputStream?)? = imageCache?.let { cache ->
        { entry, expectedSize -> cache.openOriginalEntry(cacheDir, entry.relativeDirectory, entry.md5,
            NativeOfflineArchiveMedia.MAX_SINGLE_IMAGE_BYTES, expectedSize) }
    },
    private val extractSubfloor: ((NativeOfflineTrialSubfloorTargets.Page) -> NativeOfflineTrialSubfloorTargets.ExtractedPage)? =
        subfloorTargets?.let { it::extractPage },
    openDownloadedOriginal: ((NativeOfflineTrialTargets.Image, Long) -> InputStream?)? = imageCache?.let { cache ->
        { image, limit ->
            cache.openDownloadedOriginal(cacheDir, requireNotNull(image.originalUrl),
                listOf(image.displayUrl) + image.displayAliases, limit)
        }
    },
    openCachedLegacyImage: ((String, Int, Long) -> InputStream?)? = imageCache?.let { cache ->
        { source, type, limit -> cache.openLegacyImage(cacheDir, source, type, limit) }
    },
    private val captureSaveInfo: () -> NativeOfflineArchiveSaveInfo? = { null },
    private val encodeCachedPost: (NativeOfflineTrialCachedPost) -> NativeOfflineTrialTargets.EncodedReply = targets::encodeCachedPost,
) {
    data class Summary(
        val saved: Boolean,
        val replyCount: Int,
        val subfloorCount: Int,
        val imageCount: Int,
        val encounteredImages: Int,
        val originalCount: Int,
        val addedReplyCount: Int,
        val addedSubreplyCount: Int,
        val addedImageCount: Int,
    )

    private val lock = Any()
    private val input = NativeOfflineArchiveWorkQueue(worker) { failure ->
        synchronized(lock) { if (inputFailure == null) inputFailure = failure }
        XposedCompat.logW("[$TAG] queued capture failed: ${failure.javaClass.simpleName}: ${failure.message}")
    }
    private var initialized = false
    private var initialCounts: NativeOfflineArchiveDb.SaveCounts? = null
    private var saveEnvironment: NativeOfflineArchiveSaveInfo? = null
    @Volatile private var closed = false
    @Volatile private var cancelled = false
    @Volatile private var finishing = false
    private var hasHeader = false
    private val hostStamp = NativeOfflinePortableArchive.STORAGE_KEY
    private var pendingHeader: NativeOfflineArchiveDb.ThreadHeaderWrite? = null
    private var pendingDefaultSortType: Int? = null
    private var latestDefaultSortRequest = 0L
    private val pendingPosts = LinkedHashMap<Long, NativeOfflineArchiveDb.PostRecord>()
    private val pendingHotPages = ArrayList<NativeOfflineArchiveDb.HotPageWrite>()
    private val latestHotPageRequests = HashMap<Pair<Boolean, Int>, Long>()
    private val latestHotRankRequests = HashMap<Boolean, MutableMap<Long, Long>>()
    private val observedHotScopes = HashSet<Boolean>()
    private val pendingUsers = LinkedHashMap<Long, NativeOfflineTrialExportAuthor>()
    private val pendingSubposts = LinkedHashMap<Pair<Long, Long>, NativeOfflineArchiveDb.SubpostRecord>()
    private val pendingSubfloorHotPages = ArrayList<NativeOfflineArchiveDb.SubfloorHotPageWrite>()
    private val observedSubfloorHotParents = HashSet<Long>()
    private val media = NativeOfflineArchiveMediaCapture(
        repository, accountId, viewedOriginals, lock, nanoTime,
        { hasHeader }, { closed }, { cancelled }, isCurrent,
        openCachedPreview, openCachedLegacyAvatar, storeAvatarFromUrl,
        openCachedOriginal, openDownloadedOriginal, openCachedLegacyImage,
        downloadedOriginalCandidates = ::downloadedOriginalCandidates,
    )

    private var galleryQueued = false

    private var scheduledFlush: ScheduledFuture<*>? = null
    private var inputFailure: Throwable? = null

    fun startAsync(onStarted: (Boolean) -> Unit = {}) {
        input.execute {
            ensureInitialized()
            if (isActiveForWrite()) onStarted(initialCounts != null)
        }
    }

    fun enqueueCapture(capture: NativeOfflineTrialTargets.Capture, ticket: NativeOfflineTrialRequestCapture.Ticket? = null,
        cachedPosts: List<NativeOfflineTrialCachedPost> = emptyList(), seedOrdering: Boolean = false) {
        var extracted: NativeOfflineTrialTargets.ExtractedCapture? = null
        val floors = HashMap<Long, Int>()
        val previewOrders = LinkedHashMap<Long, List<Long>>()
        enqueueRows(rows = {
        ensureInitialized()
        val raw = extractCapture(capture, threadId)
        extracted = raw
        val rawIds = raw.posts.mapTo(HashSet()) { it.postId }
        if (raw.hasFirstFloor) stageHeader(raw)
        val main = cachedPosts.asSequence().filter { it.id !in rawIds }.map(encodeCachedPost) +
            raw.posts.asSequence().map { NativeOfflineTrialTargets.EncodedReply(it, null) }
        (postRows(main) + cachedPosts.asSequence().filter { it.id in rawIds }.flatMap { parent ->
            parent.subposts.asSequence().map { PostRow.Cached(parent.id, it) }
        }).iterator()
        }, stage = { row ->
            val raw = requireNotNull(extracted)
            if (row is PostRow.Main) {
                if (row.reply.post.floor == 1 && !raw.hasFirstFloor) stageHeader(raw)
                floors[row.reply.post.postId] = row.reply.post.floor
                row.reply.post.readable.subposts.takeIf { it.isNotEmpty() }?.let { children ->
                    previewOrders[row.reply.post.postId] = children.map { it.postId }.distinct()
                }
            }
            stageRow(row)
        }, onDone = {
        val page = requireNotNull(extracted)
        synchronized(lock) {
            cachedPosts.filter { it.subposts.isNotEmpty() }.forEach { parent ->
                val displayed = parent.subposts.map { it.id }.distinct()
                val preview = previewOrders[parent.id].orEmpty()
                previewOrders[parent.id] = if (displayed.containsAll(preview)) displayed else (preview + displayed).distinct()
            }
            previewOrders.forEach { (parentId, children) ->
                pendingSubfloorHotPages += NativeOfflineArchiveDb.SubfloorHotPageWrite(parentId, 1,
                    children.withIndex().associate { (index, id) -> id to index + 1 }, preview = true)
            }
            if (ticket != null) stageOrderingLocked(page, ticket)
            else if (seedOrdering) {
                val selected = capture.request
                val selectedHot = selected?.sortMode == NativeOfflineTrialTargets.SortMode.HOT && page.hotSortSupported
                pendingDefaultSortType = if (selected?.onlyAuthor == false) when (selected.sortMode) {
                    NativeOfflineTrialTargets.SortMode.HOT ->
                        if (selectedHot) NativeOfflineTrialTargets.SORT_TYPE_HOT else page.defaultSortType
                    NativeOfflineTrialTargets.SortMode.ASC -> NativeOfflineTrialTargets.SORT_TYPE_ASC
                    NativeOfflineTrialTargets.SortMode.DESC -> NativeOfflineTrialTargets.SORT_TYPE_DESC
                    else -> null
                } else page.defaultSortType
                val positions = if (selectedHot) cachedPosts
                    .filter { floors[it.id] != 1 }.withIndex().associate { (index, post) -> post.id to index + 1 } else emptyMap()
                val hot = if (positions.isNotEmpty() && selected != null) NativeOfflineTrialTargets.HotPage(selected.onlyAuthor, 1, positions)
                    else page.hotPage
                hot?.let { page ->
                    pendingHotPages += NativeOfflineArchiveDb.HotPageWrite(page.onlyAuthor, page.page,
                        page.positions, observedHotScopes.add(page.onlyAuthor))
                }
            }
        }
        page.users.forEach { synchronized(lock) { stageUserLocked(it) } }
        })
    }


    private fun stageHeader(page: NativeOfflineTrialTargets.ExtractedCapture) = synchronized(lock) {
        if (closed || cancelled) return@synchronized
        pendingHeader = NativeOfflineArchiveDb.ThreadHeaderWrite(page.title, page.forumName, page.stage,
            hostStamp, byteArrayOf(), savedAt = System.currentTimeMillis())
        hasHeader = true
    }

    private fun <T> enqueueRows(rows: () -> Iterator<T>, stage: (T) -> Unit, onDone: () -> Unit = {}) {
        var iterator: Iterator<T>? = null
        var done = false
        var commitRequired = false
        var retryAfter = 0L
        var failures = 0
        accept { input.submit(delayMillis = { maxOf(8L, TimeUnit.NANOSECONDS.toMillis(retryAfter - nanoTime())) }) {
            if (!canCompleteAccepted()) return@submit false
            if (nanoTime() < retryAfter) return@submit true
            if (!commitRequired) {
                val items = iterator ?: rows().also { iterator = it }
                val deadline = nanoTime() + TimeUnit.MILLISECONDS.toNanos(4)
                var count = 0
                while (items.hasNext() && count < 32 && (count == 0 || nanoTime() < deadline)) {
                    stage(items.next())
                    count++
                }
                done = !items.hasNext()
                if (done) onDone()
                commitRequired = !done || synchronized(lock) { pendingMutationCountLocked() >= BATCH_THRESHOLD }
            }
            if (commitRequired) {
                try {
                    commitPending()
                    commitRequired = false
                    failures = 0
                } catch (failure: Throwable) {
                    failures++
                    if (failures == 1) XposedCompat.logW("[$TAG] chunk write deferred: ${failure.javaClass.simpleName}: ${failure.message}")
                    if (failures >= 3) {
                        inputFailure = failure
                        return@submit false
                    }
                    retryAfter = nanoTime() + TimeUnit.MILLISECONDS.toNanos(FLUSH_DEBOUNCE_MS)
                    return@submit true
                }
            }
            scheduleFlush()
            !done
        } }
    }

    private fun stageOrderingLocked(
        extracted: NativeOfflineTrialTargets.ExtractedCapture,
        ticket: NativeOfflineTrialRequestCapture.Ticket,
    ) {
        val defaultSort = extracted.defaultSortType
        if (defaultSort != null && !ticket.request.isExplicitPagination && ticket.ordinal > latestDefaultSortRequest) {
            latestDefaultSortRequest = ticket.ordinal
            pendingDefaultSortType = defaultSort
        }
        val page = extracted.hotPage ?: return
        val scope = page.onlyAuthor to page.page
        if (ticket.ordinal <= (latestHotPageRequests[scope] ?: 0L)) return
        latestHotPageRequests[scope] = ticket.ordinal
        val latestRanks = latestHotRankRequests.getOrPut(page.onlyAuthor) { HashMap() }
        val positions = buildMap(page.positions.size) {
            page.positions.forEach { (postId, position) ->
                if (ticket.ordinal > (latestRanks[postId] ?: 0L)) {
                    latestRanks[postId] = ticket.ordinal
                    put(postId, position)
                }
            }
        }
        pendingHotPages += NativeOfflineArchiveDb.HotPageWrite(page.onlyAuthor, page.page, positions, observedHotScopes.add(page.onlyAuthor))
    }

    fun enqueueReply(reply: NativeOfflineTrialReplyCapture.Reply) {
        enqueueRows(rows = {
            ensureInitialized()
            postRows(listOfNotNull(targets.encodeReply(reply)).asSequence()).iterator()
        }, stage = ::stageRow)
    }

    private sealed interface PostRow {
        data class Main(val reply: NativeOfflineTrialTargets.EncodedReply) : PostRow
        data class Inline(val parentId: Long, val post: NativeOfflineTrialExportPost) : PostRow
        data class Cached(val parentId: Long, val post: NativeOfflineTrialCachedPost) : PostRow
    }

    private fun postRows(replies: Sequence<NativeOfflineTrialTargets.EncodedReply>): Sequence<PostRow> = replies.flatMap { reply ->
        sequenceOf(PostRow.Main(reply)) + reply.post.readable.subposts.asSequence().map { PostRow.Inline(reply.post.postId, it) }
    }

    private fun stageRow(row: PostRow) = when (row) {
        is PostRow.Main -> {
            stagePost(row.reply.post)
            row.reply.user?.let { synchronized(lock) { stageUserLocked(it) } }
        }
        is PostRow.Inline -> stagePortableSubpost(row.parentId, NativeOfflinePortableArchive.inlineReplyBody(row.post))
        is PostRow.Cached -> stageCachedSubpost(row.parentId, encodeCachedPost(row.post))
    }

    fun enqueuePageSignals(rawUsers: List<Any>) {
        if (rawUsers.isEmpty()) return
        accept { input.execute {
            if (!canCompleteAccepted()) return@execute
            ensureInitialized()
            val encoded = targets.encodeUsers(rawUsers)
            if (encoded.isEmpty()) return@execute
            val shouldFlush = synchronized(lock) {
                if (closed || cancelled) return@execute
                encoded.forEach(::stageUserLocked)
                pendingMutationCountLocked() >= BATCH_THRESHOLD
            }
            if (shouldFlush) flushDuringVisit() else scheduleFlush()
        } }
    }

    fun enqueueSubfloor(page: NativeOfflineTrialSubfloorTargets.Page) {
        val extract = extractSubfloor ?: return
        var parentId = 0L
        var extracted: NativeOfflineTrialSubfloorTargets.ExtractedPage? = null
        enqueueRows(rows = {
        ensureInitialized()
        val content = extract(page).also { extracted = it }
        parentId = requireNotNull(content.parentId.toLongOrNull())
        synchronized(lock) {
            content.parentImages.forEach(media::registerImageLocked)
        }
        content.users.forEach { synchronized(lock) { stageUserLocked(it) } }
        content.subposts.iterator()
        }, stage = { sub -> stageSubpost(parentId, sub) }, onDone = {
            val content = requireNotNull(extracted)
            val hotPage = content.hotPage
            if (hotPage != null && content.subposts.isNotEmpty()) synchronized(lock) {
                pendingSubfloorHotPages += NativeOfflineArchiveDb.SubfloorHotPageWrite(parentId, hotPage,
                    content.subposts.withIndex().associate { (index, sub) -> sub.subpostId to index + 1 },
                    observedSubfloorHotParents.add(parentId))
            }
        })
    }

    fun enqueueCachedSubfloor(parentId: String, posts: List<NativeOfflineTrialCachedPost>, hotPositions: Map<Long, Int> = emptyMap(),
        inline: Boolean = true) {
        val parent = parentId.toLongOrNull()?.takeIf { it > 0 } ?: return
        if (posts.isEmpty()) return
        enqueueRows(rows = {
        ensureInitialized()
        posts.asSequence().map(encodeCachedPost).iterator()
        }, stage = { reply -> stageCachedSubpost(parent, reply, inline) }, onDone = {
            if (hotPositions.isNotEmpty()) synchronized(lock) {
                // Inline expansion retains the complete displayed order, including its preview.
                pendingSubfloorHotPages += NativeOfflineArchiveDb.SubfloorHotPageWrite(parent, 1, hotPositions, true)
            }
        })
    }

    private fun stageCachedSubpost(parentId: Long, reply: NativeOfflineTrialTargets.EncodedReply, inline: Boolean = true) {
        reply.user?.let { synchronized(lock) { stageUserLocked(it) } }
        val post = reply.post
        stageSubpost(parentId, NativeOfflineTrialSubfloorTargets.EncodedSubpost(post.postId,
            post.createdAt, post.authorId, byteArrayOf(), post.images, post.portraits,
            if (inline) NativeOfflinePortableArchive.inlineReplyBody(post.readable) else post.readable))
    }

    private fun stageSubpost(parentId: Long, sub: NativeOfflineTrialSubfloorTargets.EncodedSubpost) {
        stagePortableSubpost(parentId, requireNotNull(sub.readable))
        synchronized(lock) {
            if (closed || cancelled) return
            sub.images.forEach(media::registerImageLocked)
            sub.portraits.forEach { media.registerPortraitLocked(it, fromSubfloor = true) }
        }
    }

    private fun stagePortableSubpost(parentId: Long, post: NativeOfflineTrialExportPost) {
        val key = parentId to post.postId
        val incoming = NativeOfflineArchiveDb.SubpostRecord(parentId, post.postId, post.createdAt, post.authorId,
            byteArrayOf(), NativeOfflinePortableArchive.encodePost(post))
        val existing = synchronized(lock) { pendingSubposts[key] }
        val merged = if (existing == null) incoming else incoming.copy(portable = mergePortable(incoming.portable, existing.portable))
        synchronized(lock) {
            if (closed || cancelled) return
            pendingSubposts[key] = merged
            post.author?.let { author ->
                pendingUsers[author.userId] = NativeOfflinePortableArchive.mergeAuthor(author, pendingUsers[author.userId])
            }
        }
    }

    fun originalReady(entry: NativeOfflineViewedOriginals.Entry) {
        synchronized(lock) {
            if (!isActiveForWrite()) return
            if (!media.recordOriginalLocked(entry)) return
        }
        scheduleFlush()
    }

    fun enqueueAvatarUrl(key: String, url: String, legacyType: Int? = null) {
        synchronized(lock) {
            if (!isActiveForWrite()) return
            if (!media.observeAvatarLocked(key, url, legacyType)) return
        }
        scheduleFlush()
    }

    fun enqueueLegacyImage(source: String, resourceType: Int) = accept {
        if (NativeOfflineTrialImageFiles.previewCacheSources(source).isEmpty()) return@accept
        input.execute {
            synchronized(lock) {
                if (!canCompleteAccepted() || !media.observeLegacyImageLocked(source, resourceType)) return@execute
            }
            scheduleFlush()
        }
    }

    fun enqueueGallery(
        photo: NativeOfflineGalleryTransfer.Photo,
        openStream: () -> InputStream?,
        completed: (Boolean) -> Unit,
    ): Boolean {
        if (photo.threadId != 0L && photo.threadId.toString() != threadId) return false
        return try { synchronized(lock) {
            if (!isActiveForWrite() || galleryQueued) return false
            galleryQueued = true
            input.submit(survivesCancellation = true) {
                var saved = false
                try {
                    saved = storeGallery(photo, openStream)
                } catch (failure: Exception) {
                    XposedCompat.logW("[$TAG] gallery write failed: ${failure.javaClass.simpleName}")
                } finally {
                    synchronized(lock) { galleryQueued = false }
                    completed(saved)
                }
                false
            }
            true
        } } catch (_: RejectedExecutionException) {
            synchronized(lock) { galleryQueued = false }
            false
        }
    }

    private fun storeGallery(photo: NativeOfflineGalleryTransfer.Photo, openStream: () -> InputStream?): Boolean {
        if (!canCompleteAccepted()) return false
        val (key, sourceUrl) = synchronized(lock) {
            if (!hasHeader) return false
            val resolvedKey = media.galleryKeyLocked(photo) ?: return false
            resolvedKey to media.imageSourceUrlLocked(resolvedKey)
        }
        commitPending()
        if (!canCompleteAccepted()) return false
        val stream = openStream() ?: return false
        val record = repository.storeGalleryFromStream(
            accountId, key, stream, System.nanoTime() + TimeUnit.SECONDS.toNanos(8), sourceUrl = sourceUrl,
        ) ?: return false
        synchronized(lock) {
            if (!canCompleteAccepted()) return false
            media.stageImageLocked(record)
        }
        commitPending()
        return canCompleteAccepted()
    }

    fun enqueueRenderedAvatar(key: String, encode: () -> ByteArray?, completed: (Boolean) -> Unit): Boolean = accept {
        input.submit(survivesCancellation = true) {
            var saved = false
            try {
                if (canCompleteAccepted()) encode()?.let { saved = storeRenderedAvatarOnWorker(key, it) }
            } finally { completed(saved) }
            false
        }
    }

    private fun storeRenderedAvatarOnWorker(key: String, bytes: ByteArray): Boolean {
        if (!canCompleteAccepted()) return false
        return runCatching {
            ensureInitialized()
            synchronized(lock) {
                if (closed || cancelled || !hasHeader) return@runCatching false
                if (media.hasStoredAvatarLocked(key)) return@runCatching true
            }
            val record = repository.storeAvatarFromBytes(accountId, key, bytes) ?: return@runCatching false
            synchronized(lock) {
                if (closed || cancelled) return@runCatching false
                media.stageAvatarLocked(record)
            }
            scheduleFlush()
            true
        }.onFailure { XposedCompat.logW("[$TAG] avatar write failed: ${it.javaClass.simpleName}: ${it.message}") }.getOrDefault(false)
    }

    fun finishAndFlush(onFinished: (Result<Summary>) -> Unit) {
        synchronized(lock) {
        finishing = true
        input.executeFinal {
            val result = runCatching {
                if (cancelled) {
                    return@runCatching Summary(
                        saved = false,
                        replyCount = 0,
                        subfloorCount = 0,
                        imageCount = 0,
                        encounteredImages = 0,
                        originalCount = 0,
                        addedReplyCount = 0,
                        addedSubreplyCount = 0,
                        addedImageCount = 0,
                    )
                }
                ensureInitialized()
                cancelScheduledFlush()
                flushNow()
                recheckOriginalsAndMissingMedia()
                flushNow()
                inputFailure?.let { throw it }
                if (!hasHeader || cancelled) {
                    Summary(saved = false, replyCount = 0, subfloorCount = 0, imageCount = 0, encounteredImages = 0,
                        originalCount = 0, addedReplyCount = 0, addedSubreplyCount = 0, addedImageCount = 0)
                } else {
                    val summary = repository.readSaveCounts(accountId, threadId, hostStamp)
                    val encountered = synchronized(lock) {
                        maxOf(media.trackedCount, summary?.mediaCount ?: 0)
                    }
                    Summary(
                        saved = summary != null,
                        replyCount = summary?.replyCount ?: 0,
                        subfloorCount = summary?.subfloorCount ?: 0,
                        imageCount = summary?.mediaCount ?: 0,
                        encounteredImages = encountered,
                        originalCount = summary?.originalCount ?: 0,
                        addedReplyCount = maxOf(0, (summary?.replyCount ?: 0) - (initialCounts?.replyCount ?: 0)),
                        addedSubreplyCount = maxOf(0, (summary?.subreplyCount ?: 0) - (initialCounts?.subreplyCount ?: 0)),
                        addedImageCount = maxOf(0, (summary?.mediaCount ?: 0) - (initialCounts?.mediaCount ?: 0)),
                    )
                }
            }
            synchronized(lock) {
                closed = true
                media.clearRequestsLocked()
                scheduledFlush?.cancel(false)
                scheduledFlush = null
            }
            onFinished(result)
        }
        }
    }

    fun cancel() {
        input.cancel()
        synchronized(lock) {
            closed = true
            cancelled = true
            scheduledFlush?.cancel(false)
            scheduledFlush = null
            pendingHeader = null
            pendingDefaultSortType = null
            pendingPosts.clear()
            pendingHotPages.clear()
            pendingUsers.clear()
            pendingSubposts.clear()
            pendingSubfloorHotPages.clear()
            media.cancelLocked()
        }
    }

    private fun isActiveForWrite(): Boolean = !closed && !cancelled && !finishing && isCurrent()
    private fun canCompleteAccepted(): Boolean = !closed && !cancelled && (finishing || isCurrent())

    private inline fun accept(enqueue: () -> Unit): Boolean = synchronized(lock) {
        if (!isActiveForWrite()) false else { enqueue(); true }
    }

    private fun ensureInitialized() {
        synchronized(lock) {
            if (initialized) return
        }
        repository.cleanupStaleTemps(accountId)
        val state = repository.readThreadState(accountId, threadId, hostStamp, includePostMetadata = false)
        val counts = repository.readSaveCounts(accountId, threadId, hostStamp)
        val environment = captureSaveInfo()
        val existingMedia = media.prepareExisting(state)
        synchronized(lock) {
            if (initialized) return
            hasHeader = hasHeader || state.hasHeader
            media.restoreExistingLocked(existingMedia)
            saveEnvironment = environment
            initialCounts = counts
            initialized = true
        }
    }

    private fun stagePost(encoded: NativeOfflineTargetsPost) {
        val incomingRecord = NativeOfflineArchiveDb.PostRecord(
            postId = encoded.postId,
            floor = encoded.floor,
            createdAt = encoded.createdAt,
            authorId = encoded.authorId,
            agreeNum = encoded.agreeNum,
            proto = byteArrayOf(),
            portable = NativeOfflinePortableArchive.encodePost(encoded.readable),
        )
        val pending = synchronized(lock) { pendingPosts[encoded.postId] }
        val merged = if (pending == null) {
            incomingRecord
        } else {
            mergePendingPost(pending, incomingRecord)
        }
        synchronized(lock) {
            if (closed || cancelled) return
            pendingPosts[encoded.postId] = merged
            encoded.images.forEach(media::registerImageLocked)
            encoded.portraits.forEach(media::registerPortraitLocked)
        }
    }

    private fun mergePendingPost(
        existing: NativeOfflineArchiveDb.PostRecord,
        incoming: NativeOfflineArchiveDb.PostRecord,
    ): NativeOfflineArchiveDb.PostRecord {
        return incoming.copy(
            agreeNum = maxOf(existing.agreeNum, incoming.agreeNum),
            portable = mergePortable(incoming.portable, existing.portable),
        )
    }

    private fun mergePortable(incoming: String?, existing: String?): String? {
        val fresh = incoming?.let(NativeOfflinePortableArchive::readPost) ?: return existing
        val prior = existing?.let(NativeOfflinePortableArchive::readPost) ?: return incoming
        return NativeOfflinePortableArchive.encodePost(NativeOfflinePortableArchive.mergePost(fresh, prior))
    }

    private fun stageUserLocked(user: NativeOfflineTrialTargets.EncodedUser) {
        user.readable?.let { author ->
            pendingUsers[user.userId] = NativeOfflinePortableArchive.mergeAuthor(author, pendingUsers[user.userId])
        }
        user.portraits.forEach(media::registerPortraitLocked)
    }

    private fun pendingMutationCountLocked(): Int =
        (if (pendingHeader != null) 1 else 0) +
            (if (pendingDefaultSortType != null) 1 else 0) +
            pendingPosts.size +
            pendingHotPages.sumOf { it.positions.size } +
            pendingSubposts.size +
            pendingSubfloorHotPages.sumOf { it.positions.size } +
            media.pendingRecordCount

    private fun scheduleFlush() {
        synchronized(lock) {
            if (closed || cancelled || scheduledFlush != null) return
            scheduledFlush = worker.schedule(
                {
                    synchronized(lock) { scheduledFlush = null }
                    if (isActiveForWrite()) runCatching {
                        if (flushNow(maxItems = 1, shortSlice = true) && isActiveForWrite()) scheduleFlush()
                    }
                        .onFailure { XposedCompat.logW("[$TAG] flush failed: ${it.javaClass.simpleName}: ${it.message}") }
                },
                if (pendingMutationCountLocked() > 0 || media.hasPendingAvatars) FLUSH_DEBOUNCE_MS else {
                    val next = media.nextImageReadyAt
                    maxOf(FLUSH_DEBOUNCE_MS, TimeUnit.NANOSECONDS.toMillis(next - nanoTime()))
                },
                TimeUnit.MILLISECONDS,
            )
        }
    }

    private fun cancelScheduledFlush() {
        synchronized(lock) {
            scheduledFlush?.cancel(false)
            scheduledFlush = null
        }
    }

    private fun flushDuringVisit() {
        commitPending()
        scheduleFlush()
    }

    private fun flushNow(): Boolean = flushNow(Int.MAX_VALUE, shortSlice = false)

    private fun flushNow(maxItems: Int, shortSlice: Boolean): Boolean {
        ensureInitialized()
        val readyForWrite = synchronized(lock) { hasHeader && !cancelled }
        if (!readyForWrite) return false
        commitPending()
        val moreMedia = media.processImages(deadlineNanos = nanoTime() +
            TimeUnit.MILLISECONDS.toNanos(if (shortSlice) 40 else 6000), maxItems = maxItems)
        commitPending()
        val moreAvatars = media.processAvatars(deadlineNanos = nanoTime() +
            TimeUnit.MILLISECONDS.toNanos(if (shortSlice) 40 else 4000), maxItems = maxItems)
        commitPending()
        return moreMedia || moreAvatars
    }

    private fun commitPending() {
        val now = System.currentTimeMillis()
        val snapshot = synchronized(lock) {
            if (!hasHeader || cancelled) return
            val header = pendingHeader
            val defaultSortType = pendingDefaultSortType
            val posts = pendingPosts.values.toList()
            val hotPages = pendingHotPages.toList()
            val users = HashMap(pendingUsers)
            val subposts = pendingSubposts.values.toList()
            val subfloorHotPages = pendingSubfloorHotPages.toList()
            val mediaBatch = media.takeBatchLocked()
            if (header == null && defaultSortType == null && posts.isEmpty() && hotPages.isEmpty() && users.isEmpty() &&
                subposts.isEmpty() && subfloorHotPages.isEmpty() && mediaBatch.isEmpty
            ) {
                return
            }
            pendingHeader = null
            pendingDefaultSortType = null
            pendingPosts.clear()
            pendingHotPages.clear()
            pendingUsers.clear()
            pendingSubposts.clear()
            pendingSubfloorHotPages.clear()
            StagedBatch(header, defaultSortType, posts, hotPages, users, subposts, subfloorHotPages, mediaBatch)
        }
        try {
            val allMediaKeys = LinkedHashSet<String>(snapshot.media.imageKeys).apply {
                snapshot.media.images.forEach { add(it.key) }
            }
            val allAvatarKeys = LinkedHashSet<String>(snapshot.media.avatarKeys).apply {
                snapshot.media.avatars.forEach { add(it.key) }
            }
            if (cancelled) return
            repository.applyPortableBatch(
                accountId, threadId,
                NativeOfflineArchiveDb.BatchWrite(
                    threadHeader = snapshot.header,
                    defaultSortType = snapshot.defaultSortType,
                    posts = snapshot.posts,
                    hotPages = snapshot.hotPages,
                    subposts = snapshot.subposts,
                    subfloorHotPages = snapshot.subfloorHotPages,
                    users = snapshot.users.values.map { author ->
                        NativeOfflineArchiveDb.UserRecord(author.userId, byteArrayOf(), now, NativeOfflinePortableArchive.encodeAuthor(author))
                    },
                    media = snapshot.media.images,
                    threadMediaKeys = allMediaKeys.toList(),
                    avatars = snapshot.media.avatars,
                    threadAvatarKeys = allAvatarKeys.toList(),
                    updatedAt = now,
                    lastSaveInfo = saveEnvironment?.copy(savedAt = now),
                ),
                imageKeyAliases = snapshot.media.keyAliases,
            )
        } catch (failure: Throwable) {
            restoreFailedBatch(snapshot)
            throw failure
        }
        synchronized(lock) {
            media.committedLocked(snapshot.media)
        }
    }

    private fun restoreFailedBatch(snapshot: StagedBatch) {
        synchronized(lock) {
            if (cancelled) return
            if (pendingHeader == null && snapshot.header != null) pendingHeader = snapshot.header
            if (pendingDefaultSortType == null && snapshot.defaultSortType != null) {
                pendingDefaultSortType = snapshot.defaultSortType
            }
            snapshot.posts.forEach { failed ->
                val newer = pendingPosts[failed.postId]
                pendingPosts[failed.postId] = if (newer == null) failed else mergePendingPost(failed, newer)
            }
            pendingHotPages.addAll(0, snapshot.hotPages)
            pendingSubfloorHotPages.addAll(0, snapshot.subfloorHotPages)
            snapshot.users.forEach { (uid, older) ->
                val newer = pendingUsers[uid]
                pendingUsers[uid] = if (newer == null) older else NativeOfflinePortableArchive.mergeAuthor(newer, older)
            }
            snapshot.subposts.forEach { reply ->
                val key = reply.parentPostId to reply.subpostId
                val newer = pendingSubposts[key]
                pendingSubposts[key] = if (newer == null) reply else newer.copy(portable = mergePortable(newer.portable, reply.portable))
            }
            media.restoreBatchLocked(snapshot.media)
        }
    }

    private fun recheckOriginalsAndMissingMedia() {
        if (!hasHeader || cancelled) return
        synchronized(lock) { media.recheckMissingLocked() }
        do {
            val moreMedia = media.processImages(deadlineNanos = nanoTime() + TimeUnit.SECONDS.toNanos(6), finishing = true)
            commitPending()
        } while (moreMedia && !cancelled)
        do {
            val moreAvatars = media.processAvatars(deadlineNanos = nanoTime() + TimeUnit.SECONDS.toNanos(8), retryMisses = true)
            commitPending()
        } while (moreAvatars && !cancelled)
    }

    private data class StagedBatch(
        val header: NativeOfflineArchiveDb.ThreadHeaderWrite?,
        val defaultSortType: Int?,
        val posts: List<NativeOfflineArchiveDb.PostRecord>,
        val hotPages: List<NativeOfflineArchiveDb.HotPageWrite>,
        val users: Map<Long, NativeOfflineTrialExportAuthor>,
        val subposts: List<NativeOfflineArchiveDb.SubpostRecord>,
        val subfloorHotPages: List<NativeOfflineArchiveDb.SubfloorHotPageWrite>,
        val media: NativeOfflineArchiveMediaCapture.Batch,
    )

    private companion object {
        const val TAG = "NativeOfflineArchiveSession"
        const val FLUSH_DEBOUNCE_MS = 350L
        const val BATCH_THRESHOLD = 20
    }

    private fun downloadedOriginalCandidates(image: NativeOfflineTrialTargets.Image): List<String> {
        return if (ConfigManager.snapshot().isPreferHighQualityImageEnabled) {
            ImageOriginalUrlPolicy.buildHighQualityCandidates(image.originalUrl, image.displayUrl)
        } else {
            listOfNotNull(image.originalUrl?.takeIf { it.isNotBlank() })
        }
    }
}

private typealias NativeOfflineTargetsPost = NativeOfflineTrialTargets.EncodedPost

/** Keeps observation order while allowing a large observation to yield the shared worker. */
private class NativeOfflineArchiveWorkQueue(
    private val worker: ScheduledExecutorService,
    private val onFailure: (Throwable) -> Unit,
) {
    private val lock = Any()
    private class Work(val step: () -> Boolean, val survivesCancellation: Boolean, val delayMillis: () -> Long)
    private val pending = ArrayDeque<Work>()
    private var running = false
    private var cancelled = false

    fun execute(action: () -> Unit) = submit { action(); false }
    fun executeFinal(action: () -> Unit) = submit(survivesCancellation = true) { action(); false }

    fun submit(survivesCancellation: Boolean = false, delayMillis: () -> Long = { 8L }, step: () -> Boolean) {
        synchronized(lock) {
            if (cancelled && !survivesCancellation) return
            pending.addLast(Work(step, survivesCancellation, delayMillis))
            if (!running) {
                running = true
                worker.execute(::runStep)
            }
        }
    }

    fun cancel() = synchronized(lock) {
        cancelled = true
        pending.removeAll { !it.survivesCancellation }
    }

    private fun runStep() {
        var completed = 0
        do {
            val work = synchronized(lock) {
                pending.peekFirst().also { if (it == null) running = false }
            } ?: return
            val more = try { work.step() } catch (failure: Throwable) { onFailure(failure); false }
            synchronized(lock) {
                if (!more && pending.peekFirst() === work) pending.removeFirst()
                if (pending.isEmpty()) {
                    running = false
                    return
                }
                if (more || ++completed >= 32) {
                    worker.schedule(::runStep, if (more) work.delayMillis() else 8L, TimeUnit.MILLISECONDS)
                    return
                }
            }
        } while (true)
    }
}
