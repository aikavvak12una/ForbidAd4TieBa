package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets
import com.forbidad4tieba.hook.symbol.model.alternateOfflineImageKey
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.utils.toLowerHex
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import org.json.JSONArray
import org.json.JSONObject

internal object NativeOfflineArchiveTransfer {
    const val MODEL_PATH = "archive.json"
    const val BLOB_PREFIX = "assets/blobs/"
    private const val VERSION = 1
    private const val FORMAT = "fa4tb-portable-thread"
    private const val BUFFER_SIZE = 32 * 1024
    const val MAX_MODEL_BYTES = 24L * 1024 * 1024
    const val MAX_ARCHIVE_BYTES = 4L * 1024 * 1024 * 1024
    const val MAX_ENTRIES = 100_000
    private val identifier = Regex("[1-9][0-9]{0,23}")
    private val keyPattern = Regex("[0-9a-f]{64}")
    private val blobPath = Regex("${BLOB_PREFIX}[0-9a-f]{64}\\.(jpg|png|gif|webp)")

    data class Export(val model: String, val paths: Map<File, String>)

    fun export(saved: NativeOfflineArchiveRepository.LoadedPortableThread): Export {
        val content = saved.content
        val paths = LinkedHashMap<File, String>()
        fun path(file: File): String = paths.getOrPut(file) { "$BLOB_PREFIX${digest(file)}.${file.extension.lowercase()}" }
        val model = JSONObject().apply {
            put("format", FORMAT)
            put("version", VERSION)
            put("threadId", saved.thread.threadId)
            put("title", saved.thread.title)
            put("forum", saved.thread.forumName)
            put("savedAt", saved.thread.savedAt)
            put("updatedAt", saved.thread.updatedAt)
            saved.thread.firstSaveInfo?.let { put("firstSaveInfo", it.toJson()) }
            saved.thread.lastSaveInfo?.let { put("lastSaveInfo", it.toJson()) }
            put("sort", saved.thread.defaultSortType)
            put("posts", JSONArray(content.posts.map { post ->
                JSONObject(NativeOfflinePortableArchive.encodePost(post))
            }))
            put("replies", JSONArray(content.subposts.flatMap { (parent, children) ->
                children.map { reply -> JSONObject(NativeOfflinePortableArchive.encodePost(reply)).put("parent", parent) }
            }))
            put("hot", JSONArray(saved.hotOrders.filter { it.current }.map { rank ->
                JSONArray(listOf(rank.onlyAuthor, rank.postId, rank.page, rank.position))
            }))
            put("subfloorHot", JSONArray(saved.subfloorHotOrders.filter { it.current }.map { rank ->
                JSONArray(listOf(rank.parentId, rank.postId, rank.page, rank.position))
            }))
            put("media", JSONArray(saved.media.map { media ->
                JSONObject().apply {
                    put("key", media.key)
                    if (media.original) put("original", path(media.file))
                    val inline = media.preview ?: media.file.takeIf { !media.original && it != media.gallery }
                    inline?.let { put("inline", path(it)) }
                    media.gallery?.let { put("gallery", path(it)) }
                    NativeOfflineArchiveMedia.normalizeSourceUrl(media.sourceUrl)?.let { put("url", it) }
                }
            }))
            put("avatars", JSONArray(saved.avatars.map { avatar -> JSONArray(listOf(avatar.key, path(avatar.file))) }))
        }.toString()
        require(model.toByteArray(Charsets.UTF_8).size <= MAX_MODEL_BYTES)
        require(paths.size <= MAX_ENTRIES - 3 && paths.all { (file, path) ->
            blobPath.matches(path) && file.length() in 1..NativeOfflineArchiveMedia.MAX_SINGLE_IMAGE_BYTES
        })
        return Export(model, paths)
    }

    fun import(
        repository: NativeOfflineArchiveRepository,
        accountId: String,
        input: InputStream,
        stagingParent: File,
        isCurrent: () -> Boolean,
    ) {
        val staging = Files.createTempDirectory(stagingParent.toPath(), "offline-import-").toFile()
        try {
            val blobs = HashMap<String, File>()
            val seen = HashSet<String>()
            var model: JSONObject? = null
            var remaining = MAX_ARCHIVE_BYTES
            ZipInputStream(input.buffered(BUFFER_SIZE)).use { zip ->
                while (true) {
                    check(isCurrent()) { "Import account changed" }
                    val entry = zip.nextEntry ?: break
                    require(!entry.isDirectory && seen.add(entry.name) && seen.size <= MAX_ENTRIES) { "Invalid ZIP entry" }
                    val size = when {
                        entry.name == MODEL_PATH -> {
                            val data = ByteArrayOutputStream()
                            val size = copy(zip, data, minOf(remaining, MAX_MODEL_BYTES))
                            model = JSONObject(data.toString(Charsets.UTF_8.name()))
                            size
                        }
                        entry.name == "index.html" || entry.name == "manifest.json" ->
                            copy(zip, null, minOf(remaining, MAX_MODEL_BYTES * 2))
                        blobPath.matches(entry.name) -> {
                            val file = File(staging, entry.name.substringAfterLast('/'))
                            val fingerprint = MessageDigest.getInstance("SHA-256")
                            val size = file.outputStream().buffered(BUFFER_SIZE).use {
                                copy(zip, it, minOf(remaining, NativeOfflineArchiveMedia.MAX_SINGLE_IMAGE_BYTES), fingerprint)
                            }
                            require(fingerprint.digest().toLowerHex() == file.nameWithoutExtension) { "Blob digest mismatch" }
                            require(isImage(file)) { "Invalid archive image" }
                            blobs[entry.name] = file
                            size
                        }
                        else -> throw IllegalArgumentException("Unexpected archive entry")
                    }
                    remaining -= size
                    zip.closeEntry()
                }
            }
            restore(repository, accountId, requireNotNull(model), blobs, isCurrent)
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun restore(
        repository: NativeOfflineArchiveRepository,
        accountId: String,
        model: JSONObject,
        blobs: Map<String, File>,
        isCurrent: () -> Boolean,
    ) = apply(repository, accountId, prepare(model, blobs), isCurrent)

    internal class ImportPlan internal constructor(
        val threadId: String,
        internal val batch: NativeOfflineArchiveDb.BatchWrite,
        internal val images: List<ArchiveImage>,
        internal val avatars: List<Pair<String, File>>,
    )

    internal fun prepare(
        model: JSONObject,
        blobs: Map<String, File>,
    ): ImportPlan {
        require(model.opt("format") == FORMAT && model.opt("version") == VERSION)
        val threadId = model.getString("threadId").also { require(identifier.matches(it)) }
        val now = System.currentTimeMillis()
        fun optionalTimestamp(key: String): Long? = if (!model.has(key)) null else {
            strictTimestamp(model.get(key)).coerceAtMost(now)
        }
        fun environment(key: String): NativeOfflineArchiveSaveInfo? = if (model.has(key)) {
            val info = JSONObject(model.getJSONObject(key).toString())
            if (!info.has("savedAt")) info.put("savedAt", 0L)
            NativeOfflineArchiveSaveInfo.fromJson(info).let { parsed ->
                parsed.copy(savedAt = parsed.savedAt.coerceAtMost(now))
            }
        } else null
        val savedAt = optionalTimestamp("savedAt") ?: now
        val updatedAt = maxOf(savedAt, optionalTimestamp("updatedAt") ?: savedAt)
        val firstSaveInfo = environment("firstSaveInfo")
        val lastSaveInfo = environment("lastSaveInfo")
        val header = NativeOfflineArchiveDb.ThreadHeaderWrite(
            model.getString("title"), model.getString("forum"), 0, NativeOfflinePortableArchive.STORAGE_KEY, byteArrayOf(),
            defaultSortType = model.getInt("sort").also { require(it in 0..2) },
            savedAt = savedAt,
        )
        val postIds = HashSet<Long>()
        val posts = model.getJSONArray("posts").mapRows { index, rows ->
            val post = requireNotNull(NativeOfflinePortableArchive.readPost(rows.getJSONObject(index)))
            require(postIds.add(post.postId) && post.floor >= 0 && post.createdAt >= 0)
            NativeOfflineArchiveDb.PostRecord(post.postId, post.floor, post.createdAt, post.authorId,
                proto = byteArrayOf(), portable = NativeOfflinePortableArchive.encodePost(post), agreeNum = post.agreeCount ?: 0L)
        }
        require(posts.isNotEmpty())
        val replyIds = HashSet<Pair<Long, Long>>()
        val subposts = model.getJSONArray("replies").mapRows { index, rows ->
            val row = rows.getJSONObject(index)
            val parent = row.strictId("parent")
            val reply = requireNotNull(NativeOfflinePortableArchive.readPost(row))
            require(parent in postIds && replyIds.add(parent to reply.postId) && reply.createdAt >= 0)
            NativeOfflineArchiveDb.SubpostRecord(parent, reply.postId, reply.createdAt, reply.authorId,
                byteArrayOf(), NativeOfflinePortableArchive.encodePost(reply.copy(floor = 0)))
        }
        val rankedIds = HashSet<Pair<Boolean, Long>>()
        val ranks = model.getJSONArray("hot").mapRows { index, rows ->
            val row = rows.getJSONArray(index)
            val author = row.get(0) as? Boolean ?: error("Invalid ranking scope")
            val id = strictId(row.get(1))
            val page = row.get(2) as? Int ?: error("Invalid ranking page")
            val position = row.get(3) as? Int ?: error("Invalid ranking position")
            require(id in postIds && rankedIds.add(author to id) && page > 0 && position > 0)
            NativeOfflineTrialTargets.HotOrder(author, id, page, position)
        }.groupBy { it.onlyAuthor to it.page }.map { (scope, rows) ->
            require(rows.distinctBy { it.position }.size == rows.size)
            NativeOfflineArchiveDb.HotPageWrite(scope.first, scope.second, rows.associate { it.postId to it.position })
        }
        val mediaKeys = HashSet<String>()
        val rankedReplies = HashSet<Pair<Long, Long>>()
        val subfloorRanks = (if (model.has("subfloorHot")) model.getJSONArray("subfloorHot") else JSONArray()).mapRows { index, rows ->
            val row = rows.getJSONArray(index)
            val parent = strictId(row.get(0))
            val child = strictId(row.get(1))
            val page = row.get(2) as? Int ?: error("Invalid subfloor ranking page")
            val position = row.get(3) as? Int ?: error("Invalid subfloor ranking position")
            require(parent to child in replyIds && rankedReplies.add(parent to child) && page > 0 && position > 0)
            NativeOfflineArchiveDb.SubfloorHotOrder(parent, child, page, position)
        }.groupBy { it.parentId to it.page }.map { (scope, rows) ->
            require(rows.distinctBy { it.position }.size == rows.size)
            NativeOfflineArchiveDb.SubfloorHotPageWrite(scope.first, scope.second, rows.associate { it.postId to it.position })
        }
        val media = model.getJSONArray("media").mapRows { index, rows ->
            val row = rows.getJSONObject(index)
            val key = row.getString("key").also { require(keyPattern.matches(it) && mediaKeys.add(it)) }
            fun asset(name: String): File? = if (row.has(name)) blobs.getValue(row.getString(name)) else null
            val inline = asset("inline")
            val gallery = asset("gallery")
            val original = asset("original")
            require(inline != null || gallery != null || original != null)
            val sourceUrl = if (row.has("url") && !row.isNull("url")) {
                val rawUrl = row.get("url") as? String ?: throw IllegalArgumentException("Invalid archive media url")
                NativeOfflineArchiveMedia.normalizeSourceUrl(rawUrl)
                    ?: throw IllegalArgumentException("Invalid archive media url")
            } else {
                null
            }
            ArchiveImage(key, inline, gallery, original, sourceUrl)
        }
        val avatarKeys = HashSet<String>()
        val avatars = model.getJSONArray("avatars").mapRows { index, rows ->
            val row = rows.getJSONArray(index)
            val key = row.getString(0).also { require(keyPattern.matches(it) && avatarKeys.add(it)) }
            key to blobs.getValue(row.getString(1)).also { require(it.length() <= NativeOfflineArchiveMedia.MAX_SINGLE_AVATAR_BYTES) }
        }
        return ImportPlan(threadId, NativeOfflineArchiveDb.BatchWrite(
            threadHeader = header, posts = posts, subposts = subposts, hotPages = ranks, subfloorHotPages = subfloorRanks, updatedAt = updatedAt,
            firstSaveInfo = firstSaveInfo, lastSaveInfo = lastSaveInfo,
        ), media, avatars)
    }

    internal fun apply(repository: NativeOfflineArchiveRepository, accountId: String, plan: ImportPlan, isCurrent: () -> Boolean) {
        check(isCurrent()) { "Import account changed" }
        val aliases = HashMap<String, String>()
        if (plan.images.isNotEmpty()) {
            val local = repository.readThreadState(accountId, plan.threadId, NativeOfflinePortableArchive.STORAGE_KEY,
                includePostMetadata = false).mediaStates
            val incoming = plan.images.mapTo(HashSet()) { it.key }
            for (record in local.values) {
                val other = alternateOfflineImageKey(record.sourceUrl ?: continue, record.key) ?: continue
                if (other in incoming && other !in local && record.key !in incoming) aliases[other] = record.key
            }
            for (image in plan.images) {
                val other = alternateOfflineImageKey(image.sourceUrl ?: continue, image.key) ?: continue
                if (other in local && image.key !in local && other !in incoming) aliases[image.key] = other
            }
        }
        val newFiles = ArrayList<File>()
        try {
            val stagedMedia = plan.images.map { image ->
                check(isCurrent()) { "Import account changed" }
                repository.stageImportedImage(
                    accountId = accountId,
                    key = aliases[image.key] ?: image.key,
                    inline = image.inline,
                    gallery = image.gallery,
                    original = image.original,
                    newFiles = newFiles,
                    sourceUrl = image.sourceUrl,
                )
            }
            val stagedAvatars = plan.avatars.map { (key, file) ->
                check(isCurrent()) { "Import account changed" }
                repository.stageImportedAvatar(accountId, key, file, newFiles)
            }
            check(isCurrent()) { "Import account changed" }
            repository.applyPortableBatch(accountId, plan.threadId, plan.batch.copy(
                media = stagedMedia, threadMediaKeys = stagedMedia.map { it.key },
                avatars = stagedAvatars, threadAvatarKeys = stagedAvatars.map { it.key },
            ), importing = true, imageKeyAliases = aliases)
        } catch (failure: Throwable) {
            runCatching { repository.discardImportedFiles(accountId, newFiles, plan.images.map { aliases[it.key] ?: it.key }, plan.avatars.map { it.first }) }
                .onFailure {
                    failure.addSuppressed(it)
                    XposedCompat.logW("[NativeOfflineArchiveTransfer] import cleanup failed: ${it.javaClass.simpleName}")
                }
            throw failure
        }
    }

    internal data class ArchiveImage(
        val key: String,
        val inline: File?,
        val gallery: File?,
        val original: File?,
        val sourceUrl: String? = null,
    )

    private inline fun <Value> JSONArray.mapRows(read: (Int, JSONArray) -> Value): List<Value> =
        List(length()) { index -> read(index, this) }

    private fun JSONObject.strictId(field: String): Long = strictId(get(field))

    private fun strictId(value: Any): Long = when (value) {
        is Int -> value.toLong()
        is Long -> value
        else -> error("Invalid archive identity")
    }.also { require(it > 0L) }

    private fun strictTimestamp(value: Any): Long = when (value) {
        is Int -> value.toLong()
        is Long -> value
        else -> throw IllegalArgumentException("Invalid archive timestamp")
    }.also { require(it > 0L) { "Invalid archive timestamp" } }

    private fun isImage(file: File): Boolean = file.inputStream().use {
        val header = ByteArray(16)
        val count = it.read(header)
        NativeOfflineTrialImageFiles.detectExtension(header, count, file.length()) == file.extension
    }

    private fun digest(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { copy(it, null, NativeOfflineArchiveMedia.MAX_SINGLE_IMAGE_BYTES, md) }
        return md.digest().toLowerHex()
    }

    private fun copy(input: InputStream, output: OutputStream?, limit: Long, digest: MessageDigest? = null): Long {
        val buffer = ByteArray(BUFFER_SIZE)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read == -1) return total
            total += read
            require(total <= limit) { "Archive exceeds safe import bounds" }
            digest?.update(buffer, 0, read)
            output?.write(buffer, 0, read)
        }
    }
}
