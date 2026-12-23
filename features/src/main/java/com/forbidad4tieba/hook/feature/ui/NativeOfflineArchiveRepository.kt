package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.config.ModuleDataFiles
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportBlock
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportPost
import com.forbidad4tieba.hook.feature.ui.NativeOfflineArchivePathPolicy.PhotoBlob
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.concurrent.TimeUnit

internal class NativeOfflineArchiveRepository(
    private val root: File,
    private val dbFactory: (File) -> NativeOfflineArchiveDb = { AndroidSqliteArchiveDb(it) },
) {
    data class LoadedPortableThread(
        val thread: NativeOfflineArchiveDb.ThreadRecord,
        val content: NativeOfflinePortableArchive.Content,
        val media: List<NativeOfflineArchiveMedia>,
        val avatars: List<NativeOfflineArchiveMedia>,
        val hotOrders: List<NativeOfflineTrialTargets.HotOrder> = emptyList(),
        val subfloorHotOrders: List<NativeOfflineArchiveDb.SubfloorHotOrder> = emptyList(),
    )

    class PortableReaderArchive(
        private val database: NativeOfflineArchiveDb,
        val thread: NativeOfflineArchiveDb.ThreadRecord,
        val coverage: NativeOfflinePortableArchive.Coverage,
        val postHints: List<NativeOfflineTrialTargets.PostOrderHint>,
        val hotOrders: List<NativeOfflineTrialTargets.HotOrder>,
        val media: List<NativeOfflineArchiveMedia>,
        val avatars: List<NativeOfflineArchiveMedia>,
        val subfloorCounts: Map<Long, Int> = emptyMap(),
    ) {
        private val key = NativeOfflineArchiveDb.ThreadKey(thread.threadId, thread.hostStamp)

        data class SearchHit(val post: NativeOfflineTrialExportPost, val parentId: Long?, val parentFloor: Int, val page: Int)
        data class SearchPage(val hits: List<SearchHit>, val hasMore: Boolean)
        private val search = NativeOfflineReaderSearch(::searchRows)

        fun readPage(postIds: List<Long>): NativeOfflinePortableArchive.Content? = synchronized(database) {
            if (database.findGenerationId(key) == thread.generationId) {
                database.readPortablePage(thread.generationId, thread.hostStamp, postIds, coverage)
            } else null
        }

        fun readSubfloor(parentId: Long, order: NativeOfflineArchiveDb.SubfloorOrder, offset: Int, limit: Int): NativeOfflinePortableArchive.Content? = synchronized(database) {
            if (database.findGenerationId(key) == thread.generationId) database.readPortableSubfloor(key, parentId, order, offset, limit) else null
        }

        fun search(query: String, offset: Int, limit: Int, isCurrent: () -> Boolean = { true }): SearchPage {
            check(database.findGenerationId(key) == thread.generationId) { "Archive changed during search" }
            return search.page(query, offset, limit, isCurrent)
        }

        fun closeSearch() = search.close()

        private fun searchRows(isCurrent: () -> Boolean): Sequence<SearchHit> = sequence {
                for (from in postHints.indices step 24) {
                    check(isCurrent()) { "Reader search cancelled" }
                    val batch = postHints.subList(from, minOf(from + 24, postHints.size))
                    val page = readPage(batch.map { it.postId }) ?: error("Archive changed during search")
                    for (post in page.posts) {
                        yield(SearchHit(post, null, post.floor, 1))
                        val previews = LinkedHashMap<Long, NativeOfflineTrialExportPost>()
                        fun inline(rows: List<NativeOfflineTrialExportPost>) {
                            for (child in rows) {
                                previews.putIfAbsent(child.postId, child)
                                inline(child.subposts)
                            }
                        }
                        inline(post.subposts)
                        var start = 0
                        val count = subfloorCounts[post.postId] ?: 0
                        while (start < count) {
                            check(isCurrent()) { "Reader search cancelled" }
                            val children = readSubfloor(post.postId, NativeOfflineArchiveDb.SubfloorOrder.EARLIEST, start, 24)
                                ?.subposts?.get(post.postId) ?: error("Subfloor changed during search")
                            for (child in children) {
                                val merged = previews.remove(child.postId)?.let { NativeOfflinePortableArchive.mergeReplyForReading(child, it) } ?: child
                                yield(SearchHit(merged, post.postId, post.floor, start / 24 + 1))
                            }
                            start += 24
                        }
                        previews.values.sortedWith(compareBy({ if (it.createdAt > 0) it.createdAt else Int.MAX_VALUE }, { it.postId })).forEachIndexed { index, child ->
                            yield(SearchHit(child, post.postId, post.floor, if (count > 0) 0 else index / 24 + 1))
                        }
                    }
                }
        }
    }

    private var database: NativeOfflineArchiveDb? = null

    @Synchronized
    private fun db(accountId: String): NativeOfflineArchiveDb {
        validateIdentifier(accountId)
        database?.let { return it }
        return dbFactory(ModuleDataFiles.resolve(archiveDir(), DB_NAME)).also { database = it }
    }

    @Synchronized
    fun closeAll() {
        val open = database
        database = null
        open?.let { runCatching { it.close() } }
    }

    fun listThreads(accountId: String): List<NativeOfflineArchiveDb.ThreadSummary> = db(accountId).listThreads()

    fun occupiedBytes(): Long = if (!root.isDirectory) 0L else Files.walk(root.toPath()).use { paths ->
        paths.filter { Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) }.mapToLong { Files.size(it) }.sum()
    }

    fun readSaveCounts(accountId: String, threadId: String, hostStamp: String): NativeOfflineArchiveDb.SaveCounts? {
        validateIdentifier(threadId)
        validateHostStamp(hostStamp)
        return db(accountId).readSaveCounts(NativeOfflineArchiveDb.ThreadKey(threadId, hostStamp))
    }

    fun readThreadState(accountId: String, threadId: String, hostStamp: String, includePostMetadata: Boolean = true): NativeOfflineArchiveDb.ThreadState {
        validateIdentifier(threadId)
        validateHostStamp(hostStamp)
        return db(accountId).readThreadState(NativeOfflineArchiveDb.ThreadKey(threadId, hostStamp), includePostMetadata)
    }

    fun readMediaRecord(accountId: String, key: String): NativeOfflineArchiveDb.MediaRecord? {
        validateHashKey(key)
        return db(accountId).readMedia(key)
    }

    fun readAvatarRecord(accountId: String, key: String): NativeOfflineArchiveDb.AvatarRecord? {
        validateHashKey(key)
        return db(accountId).readAvatar(key)
    }

    fun readPortableThread(accountId: String, threadId: String, hostStamp: String): LoadedPortableThread? {
        validateIdentifier(threadId)
        validateHostStamp(hostStamp)
        val database = db(accountId)
        val key = NativeOfflineArchiveDb.ThreadKey(threadId, hostStamp)
        return synchronized(database) {
            val thread = database.readThread(key) ?: return null
            val content = database.readPortableContent(key) ?: return null
            val dir = archiveDir()
            LoadedPortableThread(
                thread,
                content,
                database.readThreadMedia(key).mapNotNull { resolveMedia(dir, it) },
                database.readThreadAvatars(key).mapNotNull { resolveAvatar(dir, it) },
                database.readHotOrders(key),
                database.readSubfloorHotOrders(key),
        )
        }
    }

    fun readPortableReaderArchive(accountId: String, threadId: String, hostStamp: String): PortableReaderArchive? {
        validateIdentifier(threadId)
        validateHostStamp(hostStamp)
        val database = db(accountId)
        val key = NativeOfflineArchiveDb.ThreadKey(threadId, hostStamp)
        return synchronized(database) {
            val thread = database.readThread(key) ?: return null
            val coverage = database.readPortableCoverage(thread.generationId).let {
                if (it.canRead) it else NativeOfflinePortableArchive.Coverage.PARTIAL
            }
            val subfloorCounts = database.readSubfloorCounts(key)
            val dir = archiveDir()
            PortableReaderArchive(
                database, thread, coverage, database.readPostOrder(thread.generationId, includeMissingParents = true), database.readHotOrders(key),
                database.readThreadMedia(key).mapNotNull { resolveMedia(dir, it) },
                database.readThreadAvatars(key).mapNotNull { resolveAvatar(dir, it) },
                subfloorCounts,
        )
        }
    }

    fun applyBatch(accountId: String, threadId: String, hostStamp: String, batch: NativeOfflineArchiveDb.BatchWrite) {
        validateIdentifier(threadId)
        validateHostStamp(hostStamp)
        db(accountId).applyBatch(NativeOfflineArchiveDb.ThreadKey(threadId, hostStamp), batch)
    }

    fun applyPortableBatch(
        accountId: String, threadId: String, batch: NativeOfflineArchiveDb.BatchWrite, importing: Boolean = false,
        imageKeyAliases: Map<String, String> = emptyMap(),
    ) {
        validateIdentifier(threadId)
        val stamp = NativeOfflinePortableArchive.STORAGE_KEY
        val database = db(accountId)
        val key = NativeOfflineArchiveDb.ThreadKey(threadId, stamp)
        synchronized(database) {
            val generationId = database.findGenerationId(key)
            val exists = generationId != null
            val header = batch.threadHeader
            require(header == null || header.hostStamp == stamp && header.headerProto.isEmpty())
            require(batch.subfloorMetas.isEmpty())
            if (!exists && header == null) return
            fun resolveKeys(post: NativeOfflineTrialExportPost): NativeOfflineTrialExportPost {
                if (imageKeyAliases.isEmpty()) return post
                return post.copy(content = post.content.map { block ->
                    if (block !is NativeOfflineTrialExportBlock.Image) block
                    else imageKeyAliases[block.key]?.let { block.copy(key = it) } ?: block
                }, subposts = post.subposts.map(::resolveKeys))
            }
            fun mergePost(json: String, id: Long, parent: Long?): NativeOfflineTrialExportPost? {
                val savedJson = generationId?.let { database.readStoredPost(it, id, parent) }
                if (imageKeyAliases.isEmpty() && savedJson == json) return null
                val incoming = resolveKeys(requireNotNull(NativeOfflinePortableArchive.readPost(json))).also { require(it.postId == id) }
                val saved = savedJson?.let(NativeOfflinePortableArchive::readPost)?.takeIf { it.postId == id }
                val merged = when {
                    saved == null -> incoming
                    importing -> NativeOfflinePortableArchive.mergePost(resolveKeys(saved), incoming)
                    else -> NativeOfflinePortableArchive.mergePost(incoming, resolveKeys(saved))
                }
                return merged.takeUnless { it == saved }
            }
            val posts = batch.posts.mapNotNull { row ->
                require(row.proto.isEmpty())
                val post = mergePost(requireNotNull(row.portable), row.postId, null) ?: return@mapNotNull null
                row.copy(floor = post.floor, createdAt = post.createdAt, authorId = post.authorId, portable = NativeOfflinePortableArchive.encodePost(post))
            }
            val replies = batch.subposts.mapNotNull { row ->
                require(row.proto.isEmpty())
                val reply = mergePost(requireNotNull(row.portable), row.subpostId, row.parentPostId) ?: return@mapNotNull null
                row.copy(createdAt = reply.createdAt, authorId = reply.authorId, portable = NativeOfflinePortableArchive.encodePost(reply))
            }
            val savedAuthors = database.readPortableAuthors(stamp, batch.users.mapTo(HashSet()) { it.userId })
            val authors = batch.users.mapNotNull { row ->
                require(row.proto.isEmpty())
                val incoming = requireNotNull(NativeOfflinePortableArchive.decodeAuthor(requireNotNull(row.portable), row.userId))
                val saved = savedAuthors[row.userId]
                val merged = if (importing && saved != null) NativeOfflinePortableArchive.mergeAuthor(saved, incoming)
                    else NativeOfflinePortableArchive.mergeAuthor(incoming, saved)
                if (merged == saved) null else row.copy(portable = NativeOfflinePortableArchive.encodeAuthor(merged))
            }
            val existingScopes = if (importing && exists) database.readHotOrders(key).filter { it.current }.mapTo(HashSet()) { it.onlyAuthor } else emptySet()
            val existingThread = if (exists && (importing || header != null || batch.defaultSortType != null || batch.firstSaveInfo != null || batch.lastSaveInfo != null)) database.readThread(key) else null
            val importedHeader = if (existingThread != null && header != null) {
                header.copy(title = header.title.takeIf { if (importing) existingThread.title.isBlank() else it != existingThread.title }.orEmpty(),
                    forumName = header.forumName.takeIf { if (importing) existingThread.forumName.isBlank() else it != existingThread.forumName }.orEmpty(),
                    defaultSortType = header.defaultSortType.takeUnless { importing || it == existingThread.defaultSortType })
                    .takeIf { it.title.isNotEmpty() || it.forumName.isNotEmpty() || it.defaultSortType != null || it.stage != existingThread.stage }
            } else header
            val linkedMedia = if (generationId != null && batch.threadMediaKeys.isNotEmpty()) database.readLinkedMediaKeys(generationId, batch.threadMediaKeys) else emptySet()
            val linkedAvatars = if (generationId != null && batch.threadAvatarKeys.isNotEmpty()) database.readLinkedAvatarKeys(generationId, batch.threadAvatarKeys) else emptySet()
            val userIds = (batch.threadUserIds + batch.users.map { it.userId }).distinct()
            val linkedUsers = if (generationId != null && userIds.isNotEmpty()) database.readLinkedUserIds(generationId, userIds) else emptySet()
            val hotPages = batch.hotPages.filterNot { it.onlyAuthor in existingScopes }.let { pages ->
                if (exists && pages.size == 1 && !NativeOfflineArchiveHotOrder.changes(database.readHotOrders(key), pages.single())) emptyList() else pages
            }
            val incomingSubpostIds = if (batch.subfloorHotPages.isEmpty()) emptyMap() else
                batch.subposts.groupBy { it.parentPostId }.mapValues { (_, rows) -> rows.mapTo(HashSet()) { it.subpostId } }
            val validSubpostIds = batch.subfloorHotPages.groupBy { it.parentId }.mapValues { (parentId, pages) ->
                val ids = pages.flatMap { it.positions.keys }.toSet()
                val incoming = incomingSubpostIds[parentId].orEmpty()
                val unresolved = ids - incoming
                incoming + (generationId?.takeIf { unresolved.isNotEmpty() }?.let { database.readSubpostIds(it, parentId, unresolved) }.orEmpty())
            }
            val subfloorRanks = if (exists && batch.subfloorHotPages.isNotEmpty())
                database.readSubfloorHotOrders(key, batch.subfloorHotPages.mapTo(HashSet()) { it.parentId }) else emptyList()
            val rankedParents = if (importing) subfloorRanks.filter { it.current }.mapTo(HashSet()) { it.parentId } else emptySet()
            val subfloorHotPages = buildList {
                val ranksByParent = subfloorRanks.groupBy { it.parentId }.mapValuesTo(HashMap()) { (_, ranks) -> ranks.toMutableList() }
                batch.subfloorHotPages.forEach { incoming ->
                    val page = incoming.copy(positions = incoming.positions.filterKeys { it in validSubpostIds[incoming.parentId].orEmpty() })
                    if (page.positions.isEmpty() && incoming.positions.isNotEmpty()) return@forEach
                    val currentRanks = ranksByParent.getOrPut(page.parentId) { ArrayList() }
                    if (page.parentId in rankedParents || !NativeOfflineArchiveSubfloorOrder.changes(currentRanks, page)) return@forEach
                    add(page)
                    currentRanks.removeAll { page.replacesRanking || it.page == page.page || it.postId in page.positions }
                    page.positions.forEach { (id, position) -> currentRanks += NativeOfflineArchiveDb.SubfloorHotOrder(page.parentId, id, page.page, position) }
                }
            }
            val merged = batch.copy(
                firstSaveInfo = null, lastSaveInfo = null,
                threadHeader = importedHeader,
                defaultSortType = batch.defaultSortType.takeUnless { importing && exists || it == existingThread?.defaultSortType },
                posts = posts, subposts = replies, users = authors,
                threadUserIds = userIds.filterNot(linkedUsers::contains),
                hotPages = hotPages,
                subfloorHotPages = subfloorHotPages,
                media = batch.media.filterNot { incoming -> database.readMedia(incoming.key)?.let { it.mergedWith(incoming) == it } == true },
                avatars = batch.avatars.filterNot { database.readAvatar(it.key) == it },
                threadMediaKeys = batch.threadMediaKeys.filterNot(linkedMedia::contains),
                threadAvatarKeys = batch.threadAvatarKeys.filterNot(linkedAvatars::contains),
            )
            val contentChanged = merged.hasChanges
            val latest = batch.lastSaveInfo?.takeIf { incoming ->
                if (importing) existingThread?.lastSaveInfo?.let { incoming.savedAt > it.savedAt } != false
                else contentChanged || !incoming.sameEnvironment(existingThread?.lastSaveInfo)
            }
            // An old archive's first version is unknown; a revisit must not invent it.
            val first = if (!exists) batch.firstSaveInfo ?: latest?.copy(savedAt = requireNotNull(header).savedAt) else null
            val updatedAt = if (importing && existingThread != null) maxOf(existingThread.updatedAt, batch.updatedAt) else batch.updatedAt
            if (contentChanged || first != null || latest != null) {
                database.applyBatch(key, merged.copy(firstSaveInfo = first, lastSaveInfo = latest, updatedAt = updatedAt))
            }
        }
    }

    fun commitMedia(
        accountId: String,
        threadId: String,
        hostStamp: String,
        records: Collection<NativeOfflineArchiveDb.MediaRecord>,
        updatedAt: Long = System.currentTimeMillis(),
    ) {
        if (records.isEmpty()) return
        applyBatch(
            accountId = accountId,
            threadId = threadId,
            hostStamp = hostStamp,
            batch = NativeOfflineArchiveDb.BatchWrite(
                media = records.toList(),
                threadMediaKeys = records.map { it.key }.distinct(),
                updatedAt = updatedAt,
            ),
        )
    }

    fun hasMediaFile(accountId: String, record: NativeOfflineArchiveDb.MediaRecord): Boolean {
        val dir = archiveDir()
        return existingFile(dir, record.relPath) != null
    }

    fun hasPreviewFile(accountId: String, record: NativeOfflineArchiveDb.MediaRecord): Boolean {
        val rel = record.previewRelPath ?: return false
        val dir = archiveDir()
        return existingFile(dir, rel) != null
    }

    fun hasAvatarFile(accountId: String, record: NativeOfflineArchiveDb.AvatarRecord): Boolean {
        if (!NativeOfflineArchivePathPolicy.isHashKey(record.key)) return false
        val dir = archiveDir()
        return existingFile(dir, record.relPath) != null
    }

    fun stageImportedImage(
        accountId: String,
        key: String,
        inline: File?,
        gallery: File?,
        original: File?,
        newFiles: MutableList<File>? = null,
        sourceUrl: String? = null,
    ): NativeOfflineArchiveDb.MediaRecord {
        validateHashKey(key)
        val dir = archiveDir()
        val existing = db(accountId).readMedia(key)?.let { resolveMedia(dir, it) }
        val prepared = listOfNotNull(existing?.file, existing?.preview, existing?.gallery).distinct().toMutableList()
        fun install(source: File?, stage: PhotoBlob): File? {
            if (source == null) return null
            val base = imageBaseFile(dir, key, stage)
            val target = importedTarget(base, source)
            // A retiring save may have written this stage without committing its record yet.
            existingFile(dir, relativePath(dir, target))?.let { prepared += it; return it }
            val existed = target.exists()
            return checkNotNull(NativeOfflineTrialImageFiles.copyWithExtension(
                source.inputStream(), base, NativeOfflineArchiveMedia.MAX_SINGLE_IMAGE_BYTES,
                Long.MAX_VALUE, stagingDirectory(dir), prepared,
            )).first.also {
                prepared += it
                if (!existed && it == target) newFiles?.add(it)
            }
        }
        val existingInline = existing?.preview ?: existing?.file?.takeIf { !existing.original && it != existing.gallery }
        val localInline = existingInline ?: install(inline, if (existing?.original == true) PhotoBlob.PREVIEW else PhotoBlob.DISPLAY)
        val localGallery = existing?.gallery ?: install(gallery, PhotoBlob.GALLERY)
        val localOriginal = existing?.file?.takeIf { existing.original } ?: install(original, PhotoBlob.ORIGINAL)
        val primary = checkNotNull(localOriginal ?: localInline ?: localGallery)
        val preview = localInline?.takeIf { it != primary || localOriginal != null || localGallery == primary }
        return NativeOfflineArchiveDb.MediaRecord(
            key, relativePath(dir, primary), localOriginal != null,
            preview?.let { relativePath(dir, it) }, primary.length(), preview?.length() ?: 0,
            localGallery?.let { relativePath(dir, it) }, localGallery?.length() ?: 0,
            sourceUrl = if (primary == existing?.file) {
                existing.sourceUrl ?: NativeOfflineArchiveMedia.normalizeSourceUrl(sourceUrl).takeIf {
                    !existing.original || original != null
                }
            } else NativeOfflineArchiveMedia.normalizeSourceUrl(sourceUrl),
        )
    }

    fun stageImportedAvatar(accountId: String, key: String, source: File, newFiles: MutableList<File>): NativeOfflineArchiveDb.AvatarRecord {
        validateHashKey(key)
        db(accountId).readAvatar(key)?.takeIf { hasAvatarFile(accountId, it) }?.let { return it }
        val dir = archiveDir()
        val base = avatarBaseFile(dir, key)
        val target = importedTarget(base, source)
        val existed = target.exists()
        val file = existingFile(dir, relativePath(dir, target)) ?: checkNotNull(NativeOfflineTrialImageFiles.copyWithExtension(
            source.inputStream(), base, NativeOfflineArchiveMedia.MAX_SINGLE_AVATAR_BYTES, Long.MAX_VALUE, stagingDirectory(dir),
        )).first.also { if (!existed) newFiles += it }
        return NativeOfflineArchiveDb.AvatarRecord(key, relativePath(dir, file), file.length())
    }

    private fun importedTarget(base: File, source: File): File {
        val header = ByteArray(16)
        val size = source.inputStream().use { it.read(header) }
        val extension = checkNotNull(NativeOfflineTrialImageFiles.detectExtension(header, size, source.length()))
        return File("${base.path}.$extension")
    }

    /** Import and save stages run on the same ordered worker. Only this import's new paths are eligible. */
    fun discardImportedFiles(accountId: String, files: List<File>, mediaKeys: List<String>, avatarKeys: List<String>) {
        if (files.isEmpty()) return
        val database = db(accountId)
        val referenced = HashSet<String>()
        mediaKeys.forEach { key -> database.readMedia(key)?.let { referenced += listOfNotNull(it.relPath, it.previewRelPath, it.galleryRelPath) } }
        avatarKeys.forEach { key -> database.readAvatar(key)?.let { referenced += it.relPath } }
        val dir = archiveDir()
        deleteOrphanFiles(dir, files.map { relativePath(dir, it) }.filter { it !in referenced })
    }

    fun storeImageFromStream(
        accountId: String,
        key: String,
        stream: InputStream,
        isOriginal: Boolean,
        deadlineNanos: Long,
        maxBytes: Long = NativeOfflineArchiveMedia.MAX_SINGLE_IMAGE_BYTES,
        sourceUrl: String? = null,
    ): NativeOfflineArchiveDb.MediaRecord? {
        var copying = false
        return try {
            storeImage(accountId, key, isOriginal, sourceUrl) { base, staging, reuseIdentical ->
                copying = true
                NativeOfflineTrialImageFiles.copyWithExtension(stream, base, maxBytes, deadlineNanos, staging, reuseIdentical)?.first
            }
        } finally {
            if (!copying) runCatching { stream.close() }
        }
    }

    fun storeImageFromUrl(
        accountId: String,
        key: String,
        url: String,
        deadlineNanos: Long,
        maxBytes: Long = NativeOfflineArchiveMedia.MAX_SINGLE_IMAGE_BYTES,
        sourceUrl: String? = url,
    ): NativeOfflineArchiveDb.MediaRecord? = storeImage(accountId, key, isOriginal = false, sourceUrl = sourceUrl) { base, staging, reuseIdentical ->
        NativeOfflineTrialImageFiles.downloadWithExtension(url, base, maxBytes, deadlineNanos, staging, reuseIdentical)?.first
    }

    private inline fun storeImage(
        accountId: String,
        key: String,
        isOriginal: Boolean,
        sourceUrl: String? = null,
        write: (File, File, List<File>) -> File?,
    ): NativeOfflineArchiveDb.MediaRecord? {
        validateIdentifier(accountId)
        validateHashKey(key)
        val dir = archiveDir()
        val existing = db(accountId).readMedia(key)
        val normalizedSourceUrl = NativeOfflineArchiveMedia.normalizeSourceUrl(sourceUrl)
        val currentFile = existing?.let { existingFile(dir, it.relPath) }
        val needsInline = existing?.needsInline == true && currentFile != null
        if (existing != null && currentFile != null && (existing.original || (!isOriginal && !needsInline))) {
            return if (!existing.original && existing.sourceUrl.isNullOrBlank() && normalizedSourceUrl != null) {
                existing.copy(sourceUrl = normalizedSourceUrl)
            } else {
                existing
            }
        }
        val savedPreview = existing?.previewRelPath?.let { existingFile(dir, it) }
        if (!isOriginal && existing?.original == true && savedPreview != null) {
            return existing
        }
        val gallery = existing?.galleryRelPath?.let { existingFile(dir, it) }
        val blob = when {
            isOriginal -> PhotoBlob.ORIGINAL
            existing?.original == true || needsInline -> PhotoBlob.PREVIEW
            else -> PhotoBlob.DISPLAY
        }
        val reuseIdentical = if (isOriginal) listOfNotNull(savedPreview, currentFile, gallery).distinct() else listOfNotNull(gallery)
        val written = write(imageBaseFile(dir, key, blob), stagingDirectory(dir), reuseIdentical) ?: return null
        val relPath = relativePath(dir, written)
        val size = written.length()
        if (size <= 0L) return null
        if (blob == PhotoBlob.PREVIEW && existing != null) {
            return existing.copy(
                previewRelPath = relPath,
                previewByteSize = size,
                sourceUrl = existing.sourceUrl ?: normalizedSourceUrl.takeUnless { existing.original },
            )
        }
        val previewRelPath = savedPreview?.let { existing?.previewRelPath }
            ?: currentFile?.takeUnless { needsInline }?.let { existing?.relPath }
        return NativeOfflineArchiveDb.MediaRecord(
            key = key,
            relPath = relPath,
            original = isOriginal,
            previewRelPath = previewRelPath,
            byteSize = size,
            previewByteSize = if (savedPreview != null) savedPreview.length() else currentFile?.takeUnless { needsInline }?.length() ?: 0L,
            galleryRelPath = existing?.galleryRelPath,
            galleryByteSize = existing?.galleryByteSize ?: 0L,
            sourceUrl = normalizedSourceUrl,
        )
    }

    fun storeGalleryFromStream(
        accountId: String,
        key: String,
        stream: InputStream,
        deadlineNanos: Long,
        sourceUrl: String? = null,
    ): NativeOfflineArchiveDb.MediaRecord? = stream.use {
        validateIdentifier(accountId)
        validateHashKey(key)
        val dir = archiveDir()
        val existing = db(accountId).readMedia(key)
        val normalizedSourceUrl = NativeOfflineArchiveMedia.normalizeSourceUrl(sourceUrl)
        val gallery = existing?.galleryRelPath?.let { existingFile(dir, it) }
        if (gallery != null) {
            return if (!existing.original && existing.sourceUrl.isNullOrBlank() && normalizedSourceUrl != null) {
                existing.copy(sourceUrl = normalizedSourceUrl)
            } else {
                existing
            }
        }
        val primary = existing?.let { existingFile(dir, it.relPath) }
        val preview = existing?.previewRelPath?.let { existingFile(dir, it) }
        val written = NativeOfflineTrialImageFiles.copyWithExtension(
            it, imageBaseFile(dir, key, PhotoBlob.GALLERY), NativeOfflineArchiveMedia.MAX_SINGLE_IMAGE_BYTES,
            deadlineNanos, stagingDirectory(dir), listOfNotNull(primary, preview).distinct(),
        )?.first ?: return null
        val path = relativePath(dir, written)
        val size = written.length().takeIf { it > 0L } ?: return null
        if (existing == null || (primary == null && !existing.original && preview == null)) {
            return NativeOfflineArchiveDb.MediaRecord(key, path, false, null, size, 0L, path, size, normalizedSourceUrl)
        }
        val coincidesWithInline = !existing.original && existing.previewRelPath == null && path == existing.relPath
        return existing.copy(
            previewRelPath = if (coincidesWithInline) path else existing.previewRelPath,
            previewByteSize = if (coincidesWithInline) size else existing.previewByteSize,
            galleryRelPath = path,
            galleryByteSize = size,
            sourceUrl = existing.sourceUrl ?: normalizedSourceUrl.takeUnless { existing.original },
        )
    }

    fun storePreviewFromStream(
        accountId: String,
        key: String,
        stream: InputStream,
        deadlineNanos: Long,
        maxBytes: Long = NativeOfflineArchiveMedia.MAX_SINGLE_IMAGE_BYTES,
    ): Pair<String, Long>? {
        var copying = false
        return try {
            validateIdentifier(accountId)
            validateHashKey(key)
            val dir = archiveDir()
            val base = imageBaseFile(dir, key, PhotoBlob.PREVIEW)
            val staging = stagingDirectory(dir)
            val reusable = galleryAndPrimary(accountId, dir, key)
            copying = true
            val written = NativeOfflineTrialImageFiles.copyWithExtension(
                stream, base, maxBytes, deadlineNanos, staging, reusable,
            ) ?: return null
            val size = written.first.length()
            if (size <= 0L) return null
            relativePath(dir, written.first) to size
        } finally {
            if (!copying) runCatching { stream.close() }
        }
    }

    fun storePreviewFromUrl(
        accountId: String,
        key: String,
        url: String,
        deadlineNanos: Long,
        maxBytes: Long = NativeOfflineArchiveMedia.MAX_SINGLE_IMAGE_BYTES,
    ): Pair<String, Long>? {
        validateIdentifier(accountId)
        validateHashKey(key)
        val dir = archiveDir()
        val base = imageBaseFile(dir, key, PhotoBlob.PREVIEW)
        val written = NativeOfflineTrialImageFiles.downloadWithExtension(
            url, base, maxBytes, deadlineNanos, stagingDirectory(dir), galleryAndPrimary(accountId, dir, key),
        ) ?: return null
        val size = written.first.length()
        if (size <= 0L) return null
        return relativePath(dir, written.first) to size
    }

    private fun galleryAndPrimary(accountId: String, dir: File, key: String): List<File> =
        db(accountId).readMedia(key)?.let { saved ->
            listOfNotNull(saved.galleryRelPath, saved.relPath).distinct().mapNotNull { existingFile(dir, it) }
        }.orEmpty()

    fun storeAvatarFromBytes(
        accountId: String,
        key: String,
        bytes: ByteArray,
        maxBytes: Long = NativeOfflineArchiveMedia.MAX_SINGLE_AVATAR_BYTES,
    ): NativeOfflineArchiveDb.AvatarRecord? {
        validateIdentifier(accountId)
        validateHashKey(key)
        val existing = db(accountId).readAvatar(key)
        if (existing != null && hasAvatarFile(accountId, existing)) return existing
        val dir = archiveDir()
        val base = avatarBaseFile(dir, key)
        val written = NativeOfflineTrialImageFiles.writeBytesWithExtension(bytes, base, maxBytes, stagingDirectory(dir)) ?: return null
        val size = written.first.length()
        if (size <= 0L) return null
        return NativeOfflineArchiveDb.AvatarRecord(key, relativePath(dir, written.first), size)
    }

    fun storeAvatarFromStream(
        accountId: String,
        key: String,
        stream: InputStream,
        deadlineNanos: Long,
        maxBytes: Long = NativeOfflineArchiveMedia.MAX_SINGLE_AVATAR_BYTES,
    ): NativeOfflineArchiveDb.AvatarRecord? {
        var copying = false
        return try {
            validateIdentifier(accountId)
            validateHashKey(key)
            val existing = db(accountId).readAvatar(key)
            if (existing != null && hasAvatarFile(accountId, existing)) return existing
            val dir = archiveDir()
            val base = avatarBaseFile(dir, key)
            val staging = stagingDirectory(dir)
            copying = true
            val written = NativeOfflineTrialImageFiles.copyWithExtension(stream, base, maxBytes, deadlineNanos, staging) ?: return null
            val size = written.first.length().takeIf { it > 0L } ?: return null
            NativeOfflineArchiveDb.AvatarRecord(key, relativePath(dir, written.first), size)
        } finally {
            if (!copying) runCatching { stream.close() }
        }
    }

    fun storeAvatarFromUrl(
        accountId: String,
        key: String,
        url: String,
        deadlineNanos: Long,
        maxBytes: Long = NativeOfflineArchiveMedia.MAX_SINGLE_AVATAR_BYTES,
    ): NativeOfflineArchiveDb.AvatarRecord? {
        validateIdentifier(accountId)
        validateHashKey(key)
        val existing = db(accountId).readAvatar(key)
        if (existing != null && hasAvatarFile(accountId, existing)) return existing
        val dir = archiveDir()
        val base = avatarBaseFile(dir, key)
        val written = NativeOfflineTrialImageFiles.downloadAvatarWithExtension(url, base, maxBytes, deadlineNanos, stagingDirectory(dir)) ?: return null
        val size = written.first.length()
        if (size <= 0L) return null
        return NativeOfflineArchiveDb.AvatarRecord(key, relativePath(dir, written.first), size)
    }

    fun deleteThread(accountId: String, threadId: String): Boolean {
        validateIdentifier(accountId)
        validateIdentifier(threadId)
        val result = db(accountId).deleteThread(threadId)
        val dir = archiveDir()
        deleteOrphanFiles(dir, result.orphanMediaPaths)
        deleteOrphanFiles(dir, result.orphanAvatarPaths)
        return result.deleted
    }

    fun deleteAll(accountId: String): Boolean {
        validateIdentifier(accountId)
        val result = db(accountId).deleteAllThreads()
        val dir = archiveDir()
        deleteOrphanFiles(dir, result.orphanMediaPaths)
        deleteOrphanFiles(dir, result.orphanAvatarPaths)
        runCatching { ModuleDataFiles.delete(dir, BLOBS_DIR) }
        return result.deleted
    }

    fun cleanupStaleTemps(accountId: String) {
        val cutoff = System.currentTimeMillis() - TimeUnit.MINUTES.toMillis(10)
        NativeOfflineTrialImageFiles.discardExpiredWrites(stagingDirectory(archiveDir()), cutoff)
    }

    fun archiveDir(): File = ModuleDataFiles.resolve(root, NativeOfflineArchivePathPolicy.LIBRARY_DIR)

    private fun deleteOrphanFiles(accountDir: File, paths: List<String>) {
        paths.forEach { rel ->
            runCatching {
                val target = ModuleDataFiles.resolve(accountDir, rel)
                Files.deleteIfExists(target.toPath())
                target.parentFile?.takeIf { it.isDirectory && it.list()?.isEmpty() == true }?.delete()
            }.onFailure { failure ->
                runCatching {
                    XposedCompat.logW("[NativeOfflineArchiveRepository] orphan cleanup failed: ${failure.javaClass.simpleName}")
                }
            }
        }
    }

    private fun resolveMedia(accountDir: File, record: NativeOfflineArchiveDb.MediaRecord): NativeOfflineArchiveMedia? {
        val gallery = record.galleryRelPath?.let { existingFile(accountDir, it) }
        val primary = if (record.relPath == record.galleryRelPath) gallery else existingFile(accountDir, record.relPath)
        val preview = when (record.previewRelPath) {
            null -> null
            record.relPath -> primary
            record.galleryRelPath -> gallery
            else -> existingFile(accountDir, record.previewRelPath)
        }
        val file = primary ?: preview ?: gallery ?: return null
        return NativeOfflineArchiveMedia(
            key = record.key,
            file = file,
            original = record.original && primary != null,
            preview = preview?.takeIf { primary != null },
            gallery = gallery,
            sourceUrl = record.sourceUrl,
        )
    }

    private fun resolveAvatar(accountDir: File, record: NativeOfflineArchiveDb.AvatarRecord): NativeOfflineArchiveMedia? {
        val file = existingFile(accountDir, record.relPath) ?: return null
        return NativeOfflineArchiveMedia(record.key, file, false, null)
    }

    private fun existingFile(accountDir: File, relPath: String): File? {
        val file = runCatching { ModuleDataFiles.resolve(accountDir, relPath) }.getOrNull() ?: return null
        return file.takeIf { Files.isRegularFile(it.toPath(), LinkOption.NOFOLLOW_LINKS) && it.length() > 0L }
    }

    private fun imageBaseFile(accountDir: File, key: String, blob: PhotoBlob): File =
        ModuleDataFiles.resolve(accountDir, NativeOfflineArchivePathPolicy.imageBaseRelativePath(key, blob))

    private fun stagingDirectory(accountDir: File): File = ModuleDataFiles.resolve(accountDir, "$BLOBS_DIR/.write-staging")

    private fun avatarBaseFile(accountDir: File, key: String): File {
        val shard = key.substring(0, 2)
        return ModuleDataFiles.resolve(accountDir, "$BLOBS_DIR/$AVATARS_DIR/$shard/$key")
    }

    private fun relativePath(accountDir: File, file: File): String =
        accountDir.toPath().toAbsolutePath().normalize()
            .relativize(file.toPath().toAbsolutePath().normalize())
            .toString()
            .replace('\\', '/')

    private fun validateIdentifier(value: String) {
        require(IDENTIFIER_PATTERN.matches(value)) { "Invalid archive identifier" }
    }

    private fun validateHashKey(key: String) {
        require(NativeOfflineArchivePathPolicy.isHashKey(key)) { "Invalid archive hash key" }
    }

    private fun validateHostStamp(value: String) {
        require(value.isNotBlank() && value.length <= MAX_HOST_STAMP_LENGTH) { "Invalid archive host stamp" }
    }

    companion object {
        /** Only current portable records are part of the development library. */
        fun selectLibrary(rows: List<NativeOfflineArchiveDb.ThreadSummary>): List<NativeOfflineArchiveDb.ThreadSummary> =
            rows.filter { it.hostStamp == NativeOfflinePortableArchive.STORAGE_KEY }.sortedByDescending { it.updatedAt }

        const val ROOT_DIR_NAME = NativeOfflineArchivePathPolicy.ROOT_DIR_NAME
        private const val DB_NAME = "archive.db"
        private const val BLOBS_DIR = "blobs"
        private const val AVATARS_DIR = "avatars"
        private const val MAX_HOST_STAMP_LENGTH = 512
        private val IDENTIFIER_PATTERN = Regex("[1-9][0-9]{0,23}")

    }
}
