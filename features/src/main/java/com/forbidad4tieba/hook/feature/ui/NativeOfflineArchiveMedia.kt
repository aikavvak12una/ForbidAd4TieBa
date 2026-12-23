package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.feature.shared.ImageOriginalUrlPolicy
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets
import com.forbidad4tieba.hook.symbol.model.alternateOfflineImageKey
import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit

internal class NativeOfflineArchiveMedia(
    val key: String,
    val file: File,
    val original: Boolean,
    val preview: File? = null,
    val gallery: File? = null,
    val sourceUrl: String? = null,
) {
    val inlineFile: File get() = preview ?: file
    val fullFile: File get() = if (original) file else gallery ?: file
    val beforeOriginal: File? get() = if (!original) null else if (gallery != null) gallery.takeUnless { it == file } else preview

    companion object {
        const val MAX_SINGLE_IMAGE_BYTES = 64L * 1024 * 1024
        const val MAX_SINGLE_AVATAR_BYTES = 2L * 1024 * 1024
        const val MAX_SOURCE_URL_LENGTH = 2048

        fun normalizeSourceUrl(raw: String?): String? {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty() || trimmed.length > MAX_SOURCE_URL_LENGTH) return null
            if (!ImageOriginalUrlPolicy.isHttpUrl(trimmed)) return null
            if (trimmed.any { it.code < 0x20 || it.code == 0x7F }) return null
            return trimmed
        }
    }
}

/** Owns media evidence, cache lookup and retry state for one save visit.
 * The session owns admission, worker scheduling and commits. Both use the same lock,
 * so a content batch and its media references are detached and restored atomically.
 * Methods suffixed Locked require that shared lock; cache processing acquires it
 * only to detach or publish state and performs file transfers outside the lock.
 * No worker, repository read or cache lookup starts in this constructor.
 */
internal class NativeOfflineArchiveMediaCapture(
    private val repository: NativeOfflineArchiveRepository,
    private val accountId: String,
    private val viewedOriginals: NativeOfflineViewedOriginals,
    private val lock: Any,
    private val nanoTime: () -> Long,
    private val hasHeader: () -> Boolean,
    private val isClosed: () -> Boolean,
    private val isCancelled: () -> Boolean,
    private val isCurrent: () -> Boolean,
    private val openCachedPreview: ((String, Long) -> InputStream?)?,
    private val openCachedLegacyAvatar: ((String, Int, Long) -> InputStream?)?,
    private val storeAvatarFromUrl: (String, String, String, Long, Long) -> NativeOfflineArchiveDb.AvatarRecord?,
    private val openCachedOriginal: ((NativeOfflineViewedOriginals.Entry, Long?) -> InputStream?)?,
    private val openDownloadedOriginal: ((NativeOfflineTrialTargets.Image, Long) -> InputStream?)?,
    private val openCachedLegacyImage: ((String, Int, Long) -> InputStream?)?,
    private val downloadedOriginalCandidates: (NativeOfflineTrialTargets.Image) -> List<String>,
) {
    data class Batch(
        val images: List<NativeOfflineArchiveDb.MediaRecord>,
        val imageKeys: List<String>,
        val avatars: List<NativeOfflineArchiveDb.AvatarRecord>,
        val avatarKeys: List<String>,
        val keyAliases: Map<String, String>,
    ) {
        val isEmpty: Boolean get() = images.isEmpty() && imageKeys.isEmpty() && avatars.isEmpty() && avatarKeys.isEmpty()
    }

    data class Existing(
        val images: Map<String, NativeOfflineArchiveDb.MediaRecord>,
        val avatars: Set<String>,
    )

    private val knownMedia = HashMap<String, NativeOfflineArchiveDb.MediaRecord>()
    private val keyAliases = HashMap<String, String>()
    private val canonicalKeys = HashMap<String, String>()
    private val knownAvatars = HashSet<String>()
    private val trackedImages = LinkedHashMap<String, NativeOfflineTrialTargets.Image>()
    private data class AvatarRequest(val source: String, val legacyType: Int? = null)
    private val pendingAvatarRequests = LinkedHashMap<String, AvatarRequest>()
    private val missedAvatarRequests = LinkedHashMap<String, AvatarRequest>()
    private val avatarNetworkFetches = HashMap<String, Boolean>()
    private val subfloorAvatarFetches = HashSet<String>()
    private val legacyAvatarTypes = LinkedHashSet<Int>()
    private val legacyImageTypes = LinkedHashMap<String, Int>()

    private val pendingMediaRecords = LinkedHashMap<String, NativeOfflineArchiveDb.MediaRecord>()
    private val pendingThreadMediaKeys = LinkedHashSet<String>()
    private val pendingAvatarRecords = LinkedHashMap<String, NativeOfflineArchiveDb.AvatarRecord>()
    private val pendingThreadAvatarKeys = LinkedHashSet<String>()
    private val pendingImageWork = LinkedHashMap<String, NativeOfflineTrialTargets.Image>()
    private val imageRetryCounts = HashMap<String, Int>()
    private val imageRetryAfter = HashMap<String, Long>()

    val trackedCount: Int get() = synchronized(lock) { trackedImages.size }
    val pendingRecordCount: Int get() = synchronized(lock) { pendingMediaRecords.size + pendingAvatarRecords.size }
    val hasPendingAvatars: Boolean get() = synchronized(lock) { pendingAvatarRequests.isNotEmpty() }
    val nextImageReadyAt: Long get() = synchronized(lock) {
        pendingImageWork.keys.minOfOrNull { imageRetryAfter[it] ?: 0L } ?: 0L
    }

    fun prepareExisting(state: NativeOfflineArchiveDb.ThreadState): Existing {
        val images = HashMap<String, NativeOfflineArchiveDb.MediaRecord>()
        state.mediaStates.forEach { (key, record) ->
            if (repository.hasMediaFile(accountId, record)) {
                val preview = record.previewRelPath?.takeIf { repository.hasPreviewFile(accountId, record) }
                images[key] = if (preview == record.previewRelPath) record
                    else record.copy(previewRelPath = null, previewByteSize = 0L)
            }
        }
        val avatars = state.avatars.filter { repository.hasAvatarFile(accountId, it) }.mapTo(HashSet()) { it.key }
        return Existing(images, avatars)
    }

    fun restoreExistingLocked(existing: Existing) {
        knownMedia.putAll(existing.images)
        knownAvatars.addAll(existing.avatars)
    }

    fun recordOriginalLocked(entry: NativeOfflineViewedOriginals.Entry): Boolean {
        if (!viewedOriginals.record(entry)) return false
        trackedImages.forEach { (key, image) ->
            val loaded = viewedOriginals.read(canonicalKeys[key] ?: key, image.picId, image.postId, image.originSize)
            if (loaded?.md5 == entry.md5) pendingImageWork[key] = image
        }
        return true
    }

    fun observeAvatarLocked(key: String, url: String, legacyType: Int?): Boolean {
        val request = AvatarRequest(url, legacyType)
        if (legacyType != null) legacyAvatarTypes += legacyType
        if (avatarStagedLocked(key) || pendingAvatarRequests[key] == request || missedAvatarRequests[key] == request) return false
        avatarNetworkFetches.putIfAbsent(key, false)
        missedAvatarRequests.remove(key)
        pendingAvatarRequests[key] = request
        return true
    }

    fun observeLegacyImageLocked(source: String, resourceType: Int): Boolean {
        if (legacyImageTypes.put(source, resourceType) == resourceType) return false
        trackedImages.values.forEach { image ->
            if (source == image.displayUrl || source in image.displayAliases) {
                imageRetryCounts.remove(image.key)
                imageRetryAfter.remove(image.key)
                registerImageLocked(image)
            }
        }
        return true
    }

    fun galleryKeyLocked(photo: NativeOfflineGalleryTransfer.Photo): String? =
        photo.keys.mapNotNull { trackedImages[keyAliases[it] ?: it] }.filter { image ->
            (photo.postId == 0L || image.postId == photo.postId) &&
                (photo.picId == null || image.picId == null || image.picId == photo.picId)
        }.distinctBy { it.key }.singleOrNull()?.key

    fun imageSourceUrlLocked(key: String): String? =
        trackedImages[key]?.let { image ->
            NativeOfflineArchiveMedia.normalizeSourceUrl(image.displayUrl)
        }

    fun stageImageLocked(record: NativeOfflineArchiveDb.MediaRecord) {
        pendingMediaRecords[record.key] = record
        pendingThreadMediaKeys += record.key
    }

    fun hasStoredAvatarLocked(key: String): Boolean = key in knownAvatars || key in pendingAvatarRecords

    fun stageAvatarLocked(record: NativeOfflineArchiveDb.AvatarRecord) {
        pendingAvatarRequests.remove(record.key)
        missedAvatarRequests.remove(record.key)
        pendingAvatarRecords[record.key] = record
        pendingThreadAvatarKeys += record.key
    }

    fun takeBatchLocked(): Batch = Batch(pendingMediaRecords.values.toList(), pendingThreadMediaKeys.toList(),
        pendingAvatarRecords.values.toList(), pendingThreadAvatarKeys.toList(), keyAliases.toMap()).also {
        pendingMediaRecords.clear()
        pendingThreadMediaKeys.clear()
        pendingAvatarRecords.clear()
        pendingThreadAvatarKeys.clear()
    }

    fun restoreBatchLocked(batch: Batch) {
        batch.images.forEach { pendingMediaRecords.putIfAbsent(it.key, it) }
        pendingThreadMediaKeys.addAll(batch.imageKeys)
        batch.avatars.forEach { pendingAvatarRecords.putIfAbsent(it.key, it) }
        pendingThreadAvatarKeys.addAll(batch.avatarKeys)
    }

    fun committedLocked(batch: Batch) {
        batch.images.forEach { knownMedia[it.key] = it }
        batch.avatars.forEach { knownAvatars += it.key }
        knownAvatars.addAll(batch.avatarKeys)
    }

    fun recheckMissingLocked() {
        imageRetryCounts.clear()
        imageRetryAfter.clear()
        trackedImages.values.forEach { image ->
            val saved = pendingMediaRecords[image.key] ?: knownMedia[image.key]
            if (saved == null || !saved.original || (image.longPicture && saved.previewRelPath == null)) {
                pendingImageWork[image.key] = image
            }
        }
    }

    fun clearRequestsLocked() {
        pendingAvatarRequests.clear()
        missedAvatarRequests.clear()
        avatarNetworkFetches.clear()
        subfloorAvatarFetches.clear()
        legacyAvatarTypes.clear()
        legacyImageTypes.clear()
    }

    fun cancelLocked() {
        pendingMediaRecords.clear()
        pendingThreadMediaKeys.clear()
        pendingAvatarRecords.clear()
        pendingThreadAvatarKeys.clear()
        pendingImageWork.clear()
        imageRetryCounts.clear()
        imageRetryAfter.clear()
        clearRequestsLocked()
    }

    fun registerImageLocked(observation: NativeOfflineTrialTargets.Image) {
        val key = observation.key
        val legacy = sequenceOf(observation.originalUrl, observation.displayUrl).filterNotNull()
            .plus(observation.displayAliases).distinct().mapNotNull { alternateOfflineImageKey(it, key) }.toList()
        val storedKey = keyAliases[key] ?: if (key in knownMedia || key in trackedImages) key else {
            legacy.firstOrNull { knownMedia[it]?.original == true } ?: legacy.firstOrNull(knownMedia::containsKey) ?: key
        }
        if (storedKey != key) {
            keyAliases[key] = storedKey
            canonicalKeys[storedKey] = key
        }
        for (old in legacy) if (old != storedKey) keyAliases[old] = storedKey
        val image = if (storedKey == key) observation else observation.copy(key = storedKey)
        val prior = trackedImages[image.key]
        val observed = image.copy(displayAliases = (image.displayAliases + prior?.displayAliases.orEmpty()).distinct(),
            originalUrl = image.originalUrl ?: prior?.originalUrl, picId = image.picId ?: prior?.picId,
            originSize = image.originSize ?: prior?.originSize, longPicture = image.longPicture || prior?.longPicture == true)
        trackedImages[image.key] = observed
        val saved = pendingMediaRecords[image.key] ?: knownMedia[image.key]
        if (prior != observed) {
            imageRetryCounts.remove(image.key)
            imageRetryAfter.remove(image.key)
        }
        if (saved != null && saved.sourceUrl.isNullOrBlank()) {
            val updated = saved.withObservedSource(observed)
            if (updated !== saved) stageImageLocked(updated)
        }
        if (saved == null || saved.needsInline || (observed.longPicture && saved.original && saved.previewRelPath == null)) {
            if (imageRetryCounts.getOrDefault(image.key, 0) <= IMAGE_RETRY_LIMIT) pendingImageWork[image.key] = observed
        } else if (image.key !in knownMedia) {
            pendingThreadMediaKeys += image.key
        }
    }

    private fun NativeOfflineArchiveDb.MediaRecord.withObservedSource(
        image: NativeOfflineTrialTargets.Image,
    ): NativeOfflineArchiveDb.MediaRecord {
        if (!sourceUrl.isNullOrBlank()) return this
        val url = NativeOfflineArchiveMedia.normalizeSourceUrl(if (original) image.originalUrl else image.displayUrl)
            ?: return this
        // A filename key alone cannot distinguish a resized URL from the actual original.
        // Older HEIF/AVIF keys include the full host and path, which can still be checked.
        if (original) {
            val canonical = canonicalKeys[key] ?: return this
            if ('?' in url || '#' in url || alternateOfflineImageKey(url, canonical) != key) return this
        }
        return copy(sourceUrl = url)
    }

    fun registerPortraitLocked(portrait: String, fromSubfloor: Boolean = false) {
        val url = NativeOfflineTrialImageFiles.avatarUrl(portrait) ?: return
        val key = NativeOfflineTrialImageFiles.avatarKey(url) ?: return
        if (avatarStagedLocked(key)) return
        avatarNetworkFetches.putIfAbsent(key, false)
        if (fromSubfloor && subfloorAvatarFetches.add(key)) {
            missedAvatarRequests.remove(key)?.let { pendingAvatarRequests.putIfAbsent(key, it) }
        }
        if (key in missedAvatarRequests) return
        pendingAvatarRequests.putIfAbsent(key, AvatarRequest(url))
    }

    private fun avatarStagedLocked(key: String): Boolean =
        key in knownAvatars || key in pendingThreadAvatarKeys

    fun processImages(deadlineNanos: Long, maxItems: Int = Int.MAX_VALUE, finishing: Boolean = false): Boolean {
        val batch = synchronized(lock) {
            if (!hasHeader() || isCancelled() || pendingImageWork.isEmpty()) return false
            val copy = ArrayList<NativeOfflineTrialTargets.Image>()
            val iterator = pendingImageWork.entries.iterator()
            while (iterator.hasNext() && copy.size < maxItems) {
                val entry = iterator.next()
                if (!finishing && nanoTime() < (imageRetryAfter[entry.key] ?: 0L)) continue
                copy += entry.value
                iterator.remove()
            }
            copy
        }
        var next = 0
        var retryQueued = false
        try {
            while (next < batch.size && nanoTime() < deadlineNanos) {
                if (isCancelled()) return false
                val image = batch[next]
                // A short slice limits admission; an admitted file retains its bounded transfer window.
                val transferDeadline = if (maxItems == 1) nanoTime() + TimeUnit.SECONDS.toNanos(6) else deadlineNanos
                val stored = archiveSingleImage(image, transferDeadline)
                if (stored != null) {
                    synchronized(lock) {
                        if (isCancelled()) return false
                        imageRetryCounts.remove(image.key)
                        imageRetryAfter.remove(image.key)
                        pendingMediaRecords[image.key] = stored
                        pendingThreadMediaKeys += image.key
                    }
                } else {
                    synchronized(lock) {
                        val retries = imageRetryCounts.getOrDefault(image.key, 0)
                        imageRetryCounts[image.key] = retries + 1
                        if (!isClosed() && !isCancelled() && retries < IMAGE_RETRY_LIMIT) {
                            imageRetryAfter[image.key] = nanoTime() + TimeUnit.MILLISECONDS.toNanos(IMAGE_RETRY_DELAYS[retries])
                            pendingImageWork[image.key] = image
                            retryQueued = true
                        }
                    }
                }
                next++
            }
        } finally {
            if (next < batch.size) synchronized(lock) {
                if (!isClosed() && !isCancelled()) batch.subList(next, batch.size).forEach { pendingImageWork.putIfAbsent(it.key, it) }
            }
        }
        return next < batch.size || retryQueued || synchronized(lock) { pendingImageWork.isNotEmpty() }
    }

    private fun archiveSingleImage(
        image: NativeOfflineTrialTargets.Image,
        deadlineNanos: Long,
    ): NativeOfflineArchiveDb.MediaRecord? {
        val existing = repository.readMediaRecord(accountId, image.key)?.takeIf { repository.hasMediaFile(accountId, it) }
        val distinctDisplay = image.displayUrl != image.originalUrl
        val needSeparatePreview = image.longPicture && distinctDisplay
        if (existing != null && existing.original) {
            val withUrl = existing.withObservedSource(image)
            if (needSeparatePreview && !repository.hasPreviewFile(accountId, existing)) {
                val preview = readCachedPreview(image, deadlineNanos)
                if (preview != null) {
                    return withUrl.copy(previewRelPath = preview.first, previewByteSize = preview.second)
                }
            }
            return withUrl
        }
        val viewedEntry = viewedOriginals.read(
            imageKey = canonicalKeys[image.key] ?: image.key,
            picId = image.picId,
            postId = image.postId,
            originSize = image.originSize,
        )
        fun storeOriginal(stream: InputStream, url: String?): NativeOfflineArchiveDb.MediaRecord? {
            val stored = repository.storeImageFromStream(
                accountId, image.key, stream, isOriginal = true, deadlineNanos = deadlineNanos, sourceUrl = url,
            ) ?: return null
            if (distinctDisplay && stored.previewRelPath == null) {
                val preview = readCachedPreview(image, deadlineNanos)
                if (preview != null) return stored.copy(previewRelPath = preview.first, previewByteSize = preview.second)
            }
            return stored
        }
        if (viewedEntry != null) {
            val expectedSize = if (viewedEntry.matchedBySize) image.originSize else null
            openCachedOriginal?.invoke(viewedEntry, expectedSize)?.let { stream ->
                // Older receipts carry only the cache name. Never assume the protocol URL was loaded.
                val source = viewedEntry.sourceUrl ?: ImageOriginalUrlPolicy
                    .buildHighQualityCandidates(image.originalUrl, image.displayUrl)
                    .singleOrNull { viewedEntry.md5.equals(ImageOriginalUrlPolicy.originalCacheName(it), ignoreCase = true) }
                storeOriginal(stream, source)?.let { return it }
            }
        }
        if (openDownloadedOriginal != null) {
            for (url in downloadedOriginalCandidates(image)) {
                if (nanoTime() >= deadlineNanos || isCancelled()) break
                val stream = openDownloadedOriginal(image.copy(originalUrl = url), NativeOfflineArchiveMedia.MAX_SINGLE_IMAGE_BYTES)
                    ?: continue
                storeOriginal(stream, url)?.let { return it }
            }
        }
        if (existing != null && !existing.needsInline) {
            return existing.withObservedSource(image)
        }
        return storeCachedDisplay(image, deadlineNanos) { stream, url ->
            repository.storeImageFromStream(
                accountId, image.key, stream, isOriginal = false, deadlineNanos = deadlineNanos, sourceUrl = url,
            )
        } ?: existing
    }

    private fun readCachedPreview(
        image: NativeOfflineTrialTargets.Image,
        deadlineNanos: Long,
    ): Pair<String, Long>? = storeCachedDisplay(image, deadlineNanos) { stream, _ ->
        repository.storePreviewFromStream(accountId, image.key, stream, deadlineNanos)
    }

    private fun <T : Any> storeCachedDisplay(
        image: NativeOfflineTrialTargets.Image,
        deadlineNanos: Long,
        store: (InputStream, String) -> T?,
    ): T? {
        val sources = sequenceOf(image.displayUrl).plus(image.displayAliases)
            .flatMap { NativeOfflineTrialImageFiles.previewCacheSources(it).asSequence() }.distinct()
        for (url in sources) {
            if (nanoTime() >= deadlineNanos) return null
            openCachedPreview?.invoke(url, NativeOfflineArchiveMedia.MAX_SINGLE_IMAGE_BYTES)?.let { stream ->
                store(stream, url)?.let { return it }
            }
            // Older views may have left the page. The exact URL can still be cached under a
            // resource type restored from another image on this page; no disk scan is needed.
            val legacyTypes = synchronized(lock) {
                (listOfNotNull(legacyImageTypes[url]) + legacyImageTypes.values).distinct()
            }
            for (type in legacyTypes) {
                if (nanoTime() >= deadlineNanos) return null
                val stream = openCachedLegacyImage?.invoke(url, type, NativeOfflineArchiveMedia.MAX_SINGLE_IMAGE_BYTES) ?: continue
                store(stream, url)?.let { return it }
            }
        }
        return null
    }

    fun processAvatars(deadlineNanos: Long, retryMisses: Boolean = false, maxItems: Int = Int.MAX_VALUE): Boolean {
        val batch = synchronized(lock) {
            if (!hasHeader() || isCancelled()) return false
            if (retryMisses) {
                missedAvatarRequests.forEach(pendingAvatarRequests::putIfAbsent)
                missedAvatarRequests.clear()
            }
            if (pendingAvatarRequests.isEmpty()) return false
            val copy = ArrayList<Pair<String, AvatarRequest>>()
            val iterator = pendingAvatarRequests.entries.iterator()
            while (iterator.hasNext() && copy.size < maxItems) {
                val entry = iterator.next()
                copy += entry.key to entry.value
                iterator.remove()
            }
            copy
        }
        var next = 0
        try {
            while (next < batch.size && nanoTime() < deadlineNanos) {
                if (isCancelled()) return false
                val (key, request) = batch[next]
                val existing = repository.readAvatarRecord(accountId, key)?.takeIf { repository.hasAvatarFile(accountId, it) }
                // The batch deadline controls admission; a started avatar gets its own bounded transfer window.
                val avatarDeadline = nanoTime() + TimeUnit.MILLISECONDS.toNanos(2L * NativeOfflineTrialImageFiles.AVATAR_TIMEOUT_MS)
                val stored = if (existing == null) archiveAvatar(key, request, avatarDeadline, retryMisses) else null
                synchronized(lock) {
                    if (isCancelled()) return false
                    if (existing != null || stored != null) {
                        pendingAvatarRequests.remove(key)
                        stored?.let { pendingAvatarRecords[key] = it }
                        pendingThreadAvatarKeys += key
                    } else if (!retryMisses && key in avatarNetworkFetches && avatarNetworkFetches[key] == false) {
                        if (pendingAvatarRequests[key] == request) pendingAvatarRequests.remove(key)
                        if (key !in pendingAvatarRequests) missedAvatarRequests[key] = request
                    }
                }
                next++
            }
        } finally {
            if (next < batch.size) synchronized(lock) {
                if (!isClosed() && !isCancelled()) {
                    batch.subList(next, batch.size).forEach { (key, request) -> pendingAvatarRequests.putIfAbsent(key, request) }
                }
            }
        }
        return next in 1 until batch.size || synchronized(lock) { pendingAvatarRequests.isNotEmpty() }
    }

    private fun archiveAvatar(
        key: String,
        request: AvatarRequest,
        deadlineNanos: Long,
        retryMisses: Boolean,
    ): NativeOfflineArchiveDb.AvatarRecord? {
        val limit = NativeOfflineArchiveMedia.MAX_SINGLE_AVATAR_BYTES
        val types = synchronized(lock) { listOfNotNull(request.legacyType).plus(legacyAvatarTypes).distinct() }
        for (type in types) {
            if (nanoTime() >= deadlineNanos) return null
            val stream = openCachedLegacyAvatar?.invoke(request.source, type, limit)
            if (stream != null) repository.storeAvatarFromStream(accountId, key, stream, deadlineNanos)?.let { return it }
        }
        val open = openCachedPreview
        if (open != null) {
            for (source in NativeOfflineTrialImageFiles.avatarCacheSources(request.source)) {
                if (nanoTime() >= deadlineNanos) return null
                val stream = open(source, limit) ?: continue
                repository.storeAvatarFromStream(accountId, key, stream, deadlineNanos)?.let { return it }
            }
        }
        // The expanded subfloor page renders avatars in WebView, outside the native image caches.
        if (nanoTime() >= deadlineNanos || !isCurrent()) return null
        val claimed = synchronized(lock) {
            val eligible = retryMisses || key in subfloorAvatarFetches
            eligible && !isCancelled() && avatarNetworkFetches.replace(key, false, true) == true
        }
        if (!claimed) return null
        val url = NativeOfflineTrialImageFiles.avatarUrl(request.source) ?: return null
        return storeAvatarFromUrl(accountId, key, url, deadlineNanos, limit)
    }

    private companion object {
        const val IMAGE_RETRY_LIMIT = 3
        val IMAGE_RETRY_DELAYS = longArrayOf(1_000L, 4_000L, 12_000L)
    }
}
