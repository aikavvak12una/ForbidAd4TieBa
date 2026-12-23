package com.forbidad4tieba.hook.feature.ui

import android.content.ContentValues
import android.database.Cursor
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteBlobTooBigException
import android.database.sqlite.SQLiteDatabase
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportAuthor
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets
import java.io.Closeable
import java.io.File
import java.nio.file.Files
import org.json.JSONObject

internal interface NativeOfflineArchiveDb : Closeable {
    enum class SubfloorOrder { EARLIEST, HOT }
    data class ThreadKey(val threadId: String, val hostStamp: String)

    data class ThreadRecord(
        val generationId: Long,
        val threadId: String,
        val title: String,
        val forumName: String,
        val stage: Int,
        val hostStamp: String,
        val defaultSortType: Int = 0,
        val savedAt: Long,
        val updatedAt: Long,
        val firstSaveInfo: NativeOfflineArchiveSaveInfo? = null,
        val lastSaveInfo: NativeOfflineArchiveSaveInfo? = null,
    )

    data class ThreadSummary(
        val threadId: String,
        val title: String,
        val forumName: String,
        val hostStamp: String,
        val defaultSortType: Int = 0,
        val savedAt: Long,
        val updatedAt: Long,
        val replyCount: Int,
        val subfloorCount: Int,
        val mediaCount: Int,
        val originalCount: Int,
        val mediaBytes: Long,
        val hasHotOrder: Boolean,
        val portableCoverage: NativeOfflinePortableArchive.Coverage,
        val contentBytes: Long = 0L,
        val avatarBytes: Long = 0L,
    )

    data class SaveCounts(val replyCount: Int, val subfloorCount: Int, val mediaCount: Int, val originalCount: Int, val subreplyCount: Int)

    data class KnownPostState(
        val floor: Int,
        val authorId: Long?,
        val agreeNum: Long,
        val hasPortableContent: Boolean = false,
    )

    data class ThreadState(
        val hasHeader: Boolean,
        val posts: Map<Long, KnownPostState>,
        val mediaStates: Map<String, MediaRecord>,
        val avatars: List<AvatarRecord>,
    )

    data class PostRecord(
        val postId: Long,
        val floor: Int,
        val createdAt: Int,
        val authorId: Long?,
        val agreeNum: Long = 0L,
        val proto: ByteArray,
        val portable: String? = null,
    )

    data class SubfloorMetaRecord(
        val parentPostId: Long,
        val metaProto: ByteArray,
        val updatedAt: Long,
    )

    data class SubpostRecord(
        val parentPostId: Long,
        val subpostId: Long,
        val createdAt: Int,
        val authorId: Long? = null,
        val proto: ByteArray,
        val portable: String? = null,
    )

    data class UserRecord(
        val userId: Long,
        val proto: ByteArray,
        val updatedAt: Long,
        val portable: String? = null,
    )

    data class MediaRecord(
        val key: String,
        val relPath: String,
        val original: Boolean,
        val previewRelPath: String?,
        val byteSize: Long,
        val previewByteSize: Long,
        val galleryRelPath: String? = null,
        val galleryByteSize: Long = 0L,
        val sourceUrl: String? = null,
    ) {
        val needsInline: Boolean get() = !original && galleryRelPath == relPath && previewRelPath == null

        fun mergedWith(incoming: MediaRecord): MediaRecord {
            val primary = when {
                original && !incoming.original -> this
                incoming.needsInline && !needsInline -> this
                else -> incoming
            }
            val preview = when {
                incoming.previewRelPath != null -> incoming
                previewRelPath != null -> this
                else -> null
            }
            val inline = (if (original) incoming else this).takeIf { primary.original && !it.original && !it.needsInline }
            val gallery = if (incoming.galleryRelPath != null) incoming else this
            val mergedSourceUrl = primary.sourceUrl ?: if (original == incoming.original) {
                sourceUrl ?: incoming.sourceUrl
            } else null
            return primary.copy(
                previewRelPath = preview?.previewRelPath ?: inline?.relPath,
                previewByteSize = preview?.previewByteSize ?: inline?.byteSize ?: 0L,
                galleryRelPath = gallery.galleryRelPath,
                galleryByteSize = gallery.galleryByteSize,
                sourceUrl = mergedSourceUrl,
            )
        }
    }

    data class AvatarRecord(
        val key: String,
        val relPath: String,
        val byteSize: Long,
    )

    data class HotPageWrite(val onlyAuthor: Boolean, val page: Int, val positions: Map<Long, Int>, val replacesRanking: Boolean = false)
    data class SubfloorHotOrder(val parentId: Long, val postId: Long, val page: Int, val position: Int, val current: Boolean = true)
    data class SubfloorHotPageWrite(val parentId: Long, val page: Int, val positions: Map<Long, Int>, val replacesRanking: Boolean = false,
        val preview: Boolean = false)

    data class BatchWrite(
        val threadHeader: ThreadHeaderWrite? = null,
        val defaultSortType: Int? = null,
        val posts: List<PostRecord> = emptyList(),
        val hotPages: List<HotPageWrite> = emptyList(),
        val subfloorMetas: List<SubfloorMetaRecord> = emptyList(),
        val subposts: List<SubpostRecord> = emptyList(),
        val subfloorHotPages: List<SubfloorHotPageWrite> = emptyList(),
        val users: List<UserRecord> = emptyList(),
        val threadUserIds: List<Long> = emptyList(),
        val media: List<MediaRecord> = emptyList(),
        val threadMediaKeys: List<String> = emptyList(),
        val avatars: List<AvatarRecord> = emptyList(),
        val threadAvatarKeys: List<String> = emptyList(),
        val updatedAt: Long = System.currentTimeMillis(),
        val firstSaveInfo: NativeOfflineArchiveSaveInfo? = null,
        val lastSaveInfo: NativeOfflineArchiveSaveInfo? = null,
    ) {
        val hasChanges: Boolean get() = threadHeader != null || defaultSortType != null || firstSaveInfo != null || lastSaveInfo != null ||
            posts.isNotEmpty() || hotPages.isNotEmpty() || subfloorHotPages.isNotEmpty() || subfloorMetas.isNotEmpty() ||
            subposts.isNotEmpty() || users.isNotEmpty() || threadUserIds.isNotEmpty() || media.isNotEmpty() ||
            threadMediaKeys.isNotEmpty() || avatars.isNotEmpty() || threadAvatarKeys.isNotEmpty()
    }

    data class ThreadHeaderWrite(
        val title: String,
        val forumName: String,
        val stage: Int,
        val hostStamp: String,
        val headerProto: ByteArray,
        val defaultSortType: Int? = null,
        val savedAt: Long,
    )

    data class DeleteResult(
        val deleted: Boolean,
        val orphanMediaPaths: List<String>,
        val orphanAvatarPaths: List<String>,
    )

    fun listThreads(): List<ThreadSummary>
    fun readSaveCounts(key: ThreadKey): SaveCounts?
    fun findGenerationId(key: ThreadKey): Long?
    fun readThread(key: ThreadKey): ThreadRecord?
    fun readThreadState(key: ThreadKey, includePostMetadata: Boolean = true): ThreadState
    fun readPostOrder(generationId: Long, includeMissingParents: Boolean = false): List<NativeOfflineTrialTargets.PostOrderHint>
    fun readPortableContent(key: ThreadKey): NativeOfflinePortableArchive.Content?
    fun readPortableCoverage(generationId: Long): NativeOfflinePortableArchive.Coverage
    fun readStoredPost(generationId: Long, postId: Long, parentId: Long?): String?
    fun readSubpostIds(generationId: Long, parentId: Long, ids: Collection<Long>): Set<Long>
    fun readPortableAuthors(hostStamp: String, userIds: Set<Long>): Map<Long, NativeOfflineTrialExportAuthor>
    fun readLinkedUserIds(generationId: Long, userIds: List<Long>): Set<Long>
    fun readLinkedMediaKeys(generationId: Long, keys: List<String>): Set<String>
    fun readLinkedAvatarKeys(generationId: Long, keys: List<String>): Set<String>
    fun readPortablePage(
        generationId: Long, hostStamp: String, postIds: List<Long>, coverage: NativeOfflinePortableArchive.Coverage,
    ): NativeOfflinePortableArchive.Content?
    fun readPortableSubfloor(key: ThreadKey, parentId: Long, order: SubfloorOrder, offset: Int, limit: Int): NativeOfflinePortableArchive.Content?
    fun readHotOrders(key: ThreadKey): List<NativeOfflineTrialTargets.HotOrder>
    fun readSubfloorHotOrders(key: ThreadKey, parentIds: Set<Long>? = null): List<SubfloorHotOrder>
    fun readSubfloorCounts(key: ThreadKey): Map<Long, Int>
    fun readMedia(key: String): MediaRecord?
    fun readThreadMedia(key: ThreadKey): List<MediaRecord>
    fun readAvatar(key: String): AvatarRecord?
    fun readThreadAvatars(key: ThreadKey): List<AvatarRecord>
    fun applyBatch(key: ThreadKey, batch: BatchWrite)
    fun deleteThread(threadId: String): DeleteResult
    fun deleteAllThreads(): DeleteResult
}

internal class AndroidSqliteArchiveDb(private val dbFile: File) : NativeOfflineArchiveDb {
    private val database: SQLiteDatabase

    init {
        dbFile.parentFile?.let { Files.createDirectories(it.toPath()) }
        database = SQLiteDatabase.openOrCreateDatabase(dbFile.path, null, preserveArchiveOnCorruption)
        try {
            require(database.version == 0 || NativeOfflineArchiveSchema.isSupportedVersion(database.version)) {
                "Unsupported offline archive schema: ${database.version}"
            }
            check(database.version == 0 || NativeOfflineArchiveSchema.completeForVersion(database, database.version)) {
                "Incomplete offline archive schema"
            }
            NativeOfflineArchiveSchema.configure(database)
            NativeOfflineArchiveSchema.initialize(database, POST_ASC_ORDER)
            check(NativeOfflineArchiveSchema.complete(database)) { "Incomplete offline archive schema" }
        } catch (failure: Throwable) {
            runCatching { database.close() }
            throw failure
        }
    }

    @Synchronized
    override fun listThreads(): List<NativeOfflineArchiveDb.ThreadSummary> {
        val sql = """
            SELECT
                t.thread_id,
                t.title,
                t.forum_name,
                t.host_stamp,
                t.default_sort_type,
                t.saved_at,
                t.updated_at,
                $SAVE_COUNT_COLUMNS,
                (SELECT COALESCE(SUM(m.byte_size + CASE WHEN m.preview_rel_path = m.rel_path THEN 0 ELSE m.preview_byte_size END
                    + CASE WHEN m.gallery_rel_path = m.rel_path OR m.gallery_rel_path = m.preview_rel_path
                        THEN 0 ELSE m.gallery_byte_size END), 0)
                    FROM thread_media tm JOIN media m ON m.media_key = tm.media_key
                    WHERE tm.generation_id = t.generation_id) AS media_bytes,
                EXISTS(SELECT 1 FROM post_hot_order h JOIN posts p
                    ON p.generation_id = h.generation_id AND p.post_id = h.post_id
                    WHERE h.generation_id = t.generation_id AND h.only_author = 0
                    AND p.floor != 1) AS has_hot_order,
                $PORTABLE_COVERAGE_COLUMNS,
                LENGTH(t.header_proto) +
                    COALESCE((SELECT SUM(LENGTH(p.post_proto) + COALESCE(LENGTH(CAST(p.portable_json AS BLOB)), 0)) FROM posts p WHERE p.generation_id = t.generation_id), 0) +
                    COALESCE((SELECT SUM(LENGTH(s.subpost_proto) + COALESCE(LENGTH(CAST(s.portable_json AS BLOB)), 0)) FROM subposts s WHERE s.generation_id = t.generation_id), 0) +
                    COALESCE((SELECT SUM(LENGTH(u.user_proto) + COALESCE(LENGTH(CAST(u.portable_json AS BLOB)), 0)) FROM users u JOIN thread_users tu ON tu.user_id = u.user_id WHERE tu.generation_id = t.generation_id AND u.host_stamp = t.host_stamp), 0),
                COALESCE((SELECT SUM(a.byte_size) FROM avatars a JOIN thread_avatars ta USING(avatar_key) WHERE ta.generation_id = t.generation_id), 0)
            FROM threads t
            ORDER BY t.updated_at DESC, t.thread_id DESC, t.host_stamp DESC
        """.trimIndent()
        val result = ArrayList<NativeOfflineArchiveDb.ThreadSummary>()
        database.rawQuery(sql, null).use { cursor ->
            while (cursor.moveToNext()) {
                result += NativeOfflineArchiveDb.ThreadSummary(
                    threadId = cursor.getString(0),
                    title = cursor.getString(1),
                    forumName = cursor.getString(2),
                    hostStamp = cursor.getString(3),
                    defaultSortType = cursor.getInt(4),
                    savedAt = cursor.getLong(5),
                    updatedAt = cursor.getLong(6),
                    replyCount = cursor.getInt(7),
                    subfloorCount = cursor.getInt(8),
                    mediaCount = cursor.getInt(9),
                    originalCount = cursor.getInt(10),
                    mediaBytes = cursor.getLong(11),
                    hasHotOrder = cursor.getInt(12) != 0,
                    portableCoverage = NativeOfflinePortableArchive.Coverage.fromPresence(cursor.getInt(13) != 0, cursor.getInt(14) != 0),
                    contentBytes = cursor.getLong(15), avatarBytes = cursor.getLong(16),
                )
            }
        }
        return result
    }

    @Synchronized
    override fun readSaveCounts(key: NativeOfflineArchiveDb.ThreadKey): NativeOfflineArchiveDb.SaveCounts? =
        database.rawQuery(
            "SELECT $SAVE_COUNT_COLUMNS, (SELECT COUNT(*) FROM subposts s WHERE s.generation_id = t.generation_id) " +
                "FROM threads t WHERE t.thread_id = ? AND t.host_stamp = ?",
            arrayOf(key.threadId, key.hostStamp),
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                NativeOfflineArchiveDb.SaveCounts(cursor.getInt(0), cursor.getInt(1), cursor.getInt(2), cursor.getInt(3), cursor.getInt(4))
            } else null
        }

    @Synchronized
    override fun readThread(key: NativeOfflineArchiveDb.ThreadKey): NativeOfflineArchiveDb.ThreadRecord? {
        database.rawQuery(
            "SELECT generation_id, thread_id, title, forum_name, stage, host_stamp, default_sort_type, saved_at, updated_at, first_save_info, last_save_info " +
                "FROM threads WHERE thread_id = ? AND host_stamp = ?",
            arrayOf(key.threadId, key.hostStamp),
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            return NativeOfflineArchiveDb.ThreadRecord(
                generationId = cursor.getLong(0),
                threadId = cursor.getString(1),
                title = cursor.getString(2),
                forumName = cursor.getString(3),
                stage = cursor.getInt(4),
                hostStamp = cursor.getString(5),
                defaultSortType = cursor.getInt(6),
                savedAt = cursor.getLong(7),
                updatedAt = cursor.getLong(8),
                firstSaveInfo = cursor.getString(9)?.let { NativeOfflineArchiveSaveInfo.fromJson(JSONObject(it)) },
                lastSaveInfo = cursor.getString(10)?.let { NativeOfflineArchiveSaveInfo.fromJson(JSONObject(it)) },
            )
        }
    }

    @Synchronized
    override fun readThreadState(key: NativeOfflineArchiveDb.ThreadKey, includePostMetadata: Boolean): NativeOfflineArchiveDb.ThreadState {
        val generationId = findGenerationId(key) ?: return NativeOfflineArchiveDb.ThreadState(
            hasHeader = false,
            posts = emptyMap(),
            mediaStates = emptyMap(),
            avatars = emptyList(),
        )
        val postStates = HashMap<Long, NativeOfflineArchiveDb.KnownPostState>()
        if (includePostMetadata) database.rawQuery(
            "SELECT post_id, floor, author_id, agree_num, portable_json IS NOT NULL FROM posts WHERE generation_id = ?",
            arrayOf(generationId.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                postStates[cursor.getLong(0)] = NativeOfflineArchiveDb.KnownPostState(
                    floor = cursor.getInt(1),
                    authorId = if (cursor.isNull(2)) null else cursor.getLong(2),
                    agreeNum = cursor.getLong(3),
                    hasPortableContent = cursor.getInt(4) != 0,
                )
            }
        }
        val mediaStates = HashMap<String, NativeOfflineArchiveDb.MediaRecord>()
        database.rawQuery(
            """
            SELECT $MEDIA_COLUMNS
            FROM thread_media tm JOIN media m ON m.media_key = tm.media_key
            WHERE tm.generation_id = ?
            """.trimIndent(),
            arrayOf(generationId.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val record = readMediaRow(cursor)
                mediaStates[record.key] = record
            }
        }
        return NativeOfflineArchiveDb.ThreadState(
            hasHeader = true,
            posts = postStates,
            mediaStates = mediaStates,
            avatars = readGenerationAvatars(generationId),
        )
    }

    @Synchronized
    override fun readPostOrder(generationId: Long, includeMissingParents: Boolean): List<NativeOfflineTrialTargets.PostOrderHint> = buildList {
        val missingParents = if (includeMissingParents) """
            UNION ALL
            SELECT parents.parent_post_id, 0, 0, NULL
            FROM (SELECT DISTINCT parent_post_id FROM subposts WHERE generation_id = ?1) AS parents
            WHERE NOT EXISTS (
                SELECT 1 FROM posts WHERE generation_id = ?1 AND post_id = parents.parent_post_id
            )
        """.trimIndent() else ""
        database.rawQuery("SELECT post_id, floor, created_at, author_id FROM posts WHERE generation_id = ?1 $missingParents",
            arrayOf(generationId.toString())).use { cursor ->
            while (cursor.moveToNext()) {
                add(NativeOfflineTrialTargets.PostOrderHint(
                    cursor.getLong(0), cursor.getInt(1), cursor.getInt(2), if (cursor.isNull(3)) null else cursor.getLong(3),
                ))
            }
        }
    }

    @Synchronized
    override fun readPortableCoverage(generationId: Long): NativeOfflinePortableArchive.Coverage = database.rawQuery(
        "SELECT $PORTABLE_COVERAGE_COLUMNS FROM threads t WHERE t.generation_id = ?", arrayOf(generationId.toString()),
    ).use { cursor ->
        if (cursor.moveToFirst()) {
            NativeOfflinePortableArchive.Coverage.fromPresence(cursor.getInt(0) != 0, cursor.getInt(1) != 0)
        } else NativeOfflinePortableArchive.Coverage.NONE
    }

    @Synchronized
    override fun readPortableContent(key: NativeOfflineArchiveDb.ThreadKey): NativeOfflinePortableArchive.Content? {
        val generationId = findGenerationId(key) ?: return null
        return readPortableRows(generationId, null).result { readPortableAuthors(key.hostStamp, it) }
    }

    @Synchronized
    override fun readStoredPost(generationId: Long, postId: Long, parentId: Long?): String? {
        return if (parentId == null) {
            readStoredJson("posts", "generation_id = ? AND post_id = ?", listOf(generationId, postId))
        } else {
            readStoredJson("subposts", "generation_id = ? AND parent_post_id = ? AND subpost_id = ?", listOf(generationId, parentId, postId))
        }
    }

    @Synchronized
    override fun readSubpostIds(generationId: Long, parentId: Long, ids: Collection<Long>): Set<Long> = buildSet {
        ids.distinct().chunked(800).forEach { batch ->
            database.rawQuery("SELECT subpost_id FROM subposts WHERE generation_id = ? AND parent_post_id = ? " +
                "AND subpost_id IN (${batch.placeholders()})",
                (listOf(generationId.toString(), parentId.toString()) + batch.map(Long::toString)).toTypedArray()).use { cursor ->
                while (cursor.moveToNext()) add(cursor.getLong(0))
            }
        }
    }

    @Synchronized
    override fun readLinkedUserIds(generationId: Long, userIds: List<Long>): Set<Long> =
        readLinkedKeys("thread_users", "user_id", generationId, userIds.map(Long::toString)).mapTo(HashSet(), String::toLong)

    @Synchronized
    override fun readLinkedMediaKeys(generationId: Long, keys: List<String>): Set<String> =
        readLinkedKeys("thread_media", "media_key", generationId, keys)

    @Synchronized
    override fun readLinkedAvatarKeys(generationId: Long, keys: List<String>): Set<String> =
        readLinkedKeys("thread_avatars", "avatar_key", generationId, keys)

    private fun readLinkedKeys(table: String, column: String, generationId: Long, keys: List<String>): Set<String> = buildSet {
        keys.distinct().chunked(800).forEach { batch ->
            database.rawQuery("SELECT $column FROM $table WHERE generation_id = ? AND $column IN (${batch.placeholders()})",
                (listOf(generationId.toString()) + batch).toTypedArray()).use { cursor ->
                while (cursor.moveToNext()) add(cursor.getString(0))
            }
        }
    }

    private fun readStoredJson(table: String, selection: String, args: List<Long>): String? = database.compileStatement(
        "SELECT (SELECT portable_json FROM $table WHERE $selection)",
    ).use { statement ->
        args.forEachIndexed { index, value -> statement.bindLong(index + 1, value) }
        statement.simpleQueryForString()
    }

    @Synchronized
    override fun readPortablePage(
        generationId: Long, hostStamp: String, postIds: List<Long>, coverage: NativeOfflinePortableArchive.Coverage,
    ): NativeOfflinePortableArchive.Content? {
        require(postIds.isNotEmpty())
        return readPortableRows(generationId, postIds, includeChildren = hostStamp != NativeOfflinePortableArchive.STORAGE_KEY)
            .result(coverage) { readPortableAuthors(hostStamp, it) }
    }

    @Synchronized
    override fun readPortableSubfloor(
        key: NativeOfflineArchiveDb.ThreadKey, parentId: Long, order: NativeOfflineArchiveDb.SubfloorOrder, offset: Int, limit: Int,
    ): NativeOfflinePortableArchive.Content? {
        val generationId = findGenerationId(key) ?: return null
        require(offset >= 0 && limit > 0)
        return readPortableRows(generationId, listOf(parentId), childWindow = SubfloorWindow(order, offset, limit))
            .result(NativeOfflinePortableArchive.Coverage.COMPLETE) { readPortableAuthors(key.hostStamp, it) }
    }

    @Synchronized
    override fun readSubfloorHotOrders(key: NativeOfflineArchiveDb.ThreadKey, parentIds: Set<Long>?): List<NativeOfflineArchiveDb.SubfloorHotOrder> =
        findGenerationId(key)?.let { NativeOfflineArchiveSubfloorOrder.read(database, it, parentIds) }.orEmpty()

    @Synchronized
    override fun readPortableAuthors(hostStamp: String, userIds: Set<Long>): Map<Long, NativeOfflineTrialExportAuthor> =
        retryOversizedPortableRows { viaScalar ->
            buildMap {
                userIds.chunked(500).forEach { ids ->
                    forEachPortableRow(
                        "users", "user_id", "WHERE host_stamp = ? AND user_id IN (${ids.placeholders()}) AND portable_json IS NOT NULL",
                        (listOf(hostStamp) + ids.map(Long::toString)).toTypedArray(), viaScalar,
                    ) { cursor, json ->
                        json?.let { NativeOfflinePortableArchive.decodeAuthor(it, cursor.getLong(0)) }?.let { put(it.userId, it) }
                    }
                }
            }
        }

    private data class SubfloorWindow(val order: NativeOfflineArchiveDb.SubfloorOrder, val offset: Int, val limit: Int)

    private fun readPortableRows(
        generationId: Long, postIds: List<Long>?, includeChildren: Boolean = true, childWindow: SubfloorWindow? = null,
    ): NativeOfflinePortableArchive.ContentReader = retryOversizedPortableRows { viaScalar ->
        val ids = postIds.orEmpty().map(Long::toString)
        val args = (listOf(generationId.toString()) + ids).toTypedArray()
        val postScope = if (ids.isEmpty()) "" else " AND post_id IN (${ids.placeholders()})"
        val childScope = if (ids.isEmpty()) "" else " AND subposts.parent_post_id IN (${ids.placeholders()})"
        val postOrder = if (ids.isEmpty()) " ORDER BY $POST_ASC_ORDER" else ""
        val reader = NativeOfflinePortableArchive.ContentReader()
        forEachPortableRow(
            "posts", "post_id, floor, created_at, author_id", "WHERE generation_id = ?$postScope$postOrder", args, viaScalar,
        ) { cursor, json ->
            reader.add(
                postId = cursor.getLong(0), floor = cursor.getInt(1), createdAt = cursor.getInt(2),
                authorId = if (cursor.isNull(3)) null else cursor.getLong(3), json = json,
            )
        }
        if (includeChildren) forEachPortableRow(
            "subposts", "subposts.parent_post_id, subposts.subpost_id, created_at, author_id",
            "WHERE subposts.generation_id = ?$childScope ORDER BY subposts.parent_post_id, " + when (childWindow?.order) {
                NativeOfflineArchiveDb.SubfloorOrder.HOT -> NativeOfflineArchiveSubfloorOrder.READ_ORDER + ", " + SUBPOST_ASC_ORDER
                NativeOfflineArchiveDb.SubfloorOrder.EARLIEST, null -> SUBPOST_ASC_ORDER
            } + if (childWindow == null) "" else " LIMIT ${childWindow.limit} OFFSET ${childWindow.offset}", args, viaScalar,
            join = if (childWindow?.order == NativeOfflineArchiveDb.SubfloorOrder.HOT) NativeOfflineArchiveSubfloorOrder.READ_JOIN else "",
        ) { cursor, json ->
            reader.add(
                postId = cursor.getLong(1), floor = 0, createdAt = cursor.getInt(2),
                authorId = if (cursor.isNull(3)) null else cursor.getLong(3), json = json, parentPostId = cursor.getLong(0),
            )
        }
        if (!includeChildren) postIds.orEmpty().forEach(reader::addAbsentParent)
        reader
    }

    private inline fun <Result> retryOversizedPortableRows(read: (Boolean) -> Result): Result = try {
        read(false)
    } catch (_: SQLiteBlobTooBigException) {
        read(true)
    }

    private inline fun forEachPortableRow(
        table: String, columns: String, selection: String, args: Array<String>, viaScalar: Boolean,
        join: String = "",
        consume: (Cursor, String?) -> Unit,
    ) {
        val projection = if (viaScalar) "CASE WHEN $table.portable_json IS NOT NULL THEN $table.rowid END" else "$table.portable_json"
        database.rawQuery("SELECT $columns, $projection FROM $table $join $selection", args).use { cursor ->
            val column = cursor.columnCount - 1
            if (!viaScalar) {
                while (cursor.moveToNext()) consume(cursor, cursor.getString(column))
            } else {
                database.compileStatement("SELECT portable_json FROM $table WHERE rowid = ?").use { body ->
                    while (cursor.moveToNext()) {
                        val json = if (cursor.isNull(column)) null else {
                            body.bindLong(1, cursor.getLong(column))
                            body.simpleQueryForString()
                        }
                        consume(cursor, json)
                    }
                }
            }
        }
    }

    @Synchronized
    override fun readHotOrders(key: NativeOfflineArchiveDb.ThreadKey): List<NativeOfflineTrialTargets.HotOrder> {
        val generationId = findGenerationId(key) ?: return emptyList()
        return NativeOfflineArchiveHotOrder.read(database, generationId)
    }

    @Synchronized
    override fun readSubfloorCounts(key: NativeOfflineArchiveDb.ThreadKey): Map<Long, Int> {
        val generationId = findGenerationId(key) ?: return emptyMap()
        return readSubfloorCounts(generationId)
    }

    private fun readSubfloorCounts(generationId: Long, parentArgs: List<String> = emptyList()): Map<Long, Int> {
        val parentFilter = if (parentArgs.isEmpty()) "" else "AND parent_post_id IN (${parentArgs.placeholders()})"
        val sql = """
            SELECT parent_post_id, COUNT(*)
            FROM subposts
            WHERE generation_id = ? $parentFilter
            GROUP BY parent_post_id
        """.trimIndent()
        val result = LinkedHashMap<Long, Int>()
        database.rawQuery(sql, (listOf(generationId.toString()) + parentArgs).toTypedArray()).use { cursor ->
            while (cursor.moveToNext()) {
                result[cursor.getLong(0)] = cursor.getInt(1)
            }
        }
        return result
    }

    @Synchronized
    override fun readMedia(key: String): NativeOfflineArchiveDb.MediaRecord? = readMediaInternal(key)

    @Synchronized
    override fun readThreadMedia(key: NativeOfflineArchiveDb.ThreadKey): List<NativeOfflineArchiveDb.MediaRecord> {
        val generationId = findGenerationId(key) ?: return emptyList()
        val sql = """
            SELECT $MEDIA_COLUMNS
            FROM thread_media tm JOIN media m ON m.media_key = tm.media_key
            WHERE tm.generation_id = ?
            ORDER BY tm.rowid ASC
        """.trimIndent()
        val result = ArrayList<NativeOfflineArchiveDb.MediaRecord>()
        database.rawQuery(sql, arrayOf(generationId.toString())).use { cursor ->
            while (cursor.moveToNext()) {
                result += readMediaRow(cursor)
            }
        }
        return result
    }

    @Synchronized
    override fun readAvatar(key: String): NativeOfflineArchiveDb.AvatarRecord? {
        database.rawQuery(
            "SELECT avatar_key, rel_path, byte_size FROM avatars WHERE avatar_key = ?",
            arrayOf(key),
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            return NativeOfflineArchiveDb.AvatarRecord(
                key = cursor.getString(0),
                relPath = cursor.getString(1),
                byteSize = cursor.getLong(2),
            )
        }
    }

    @Synchronized
    override fun readThreadAvatars(key: NativeOfflineArchiveDb.ThreadKey): List<NativeOfflineArchiveDb.AvatarRecord> {
        val generationId = findGenerationId(key) ?: return emptyList()
        return readGenerationAvatars(generationId)
    }

    private fun readGenerationAvatars(generationId: Long): List<NativeOfflineArchiveDb.AvatarRecord> {
        val sql = """
            SELECT a.avatar_key, a.rel_path, a.byte_size
            FROM thread_avatars ta JOIN avatars a ON a.avatar_key = ta.avatar_key
            WHERE ta.generation_id = ?
        """.trimIndent()
        val result = ArrayList<NativeOfflineArchiveDb.AvatarRecord>()
        database.rawQuery(sql, arrayOf(generationId.toString())).use { cursor ->
            while (cursor.moveToNext()) {
                result += NativeOfflineArchiveDb.AvatarRecord(
                    key = cursor.getString(0),
                    relPath = cursor.getString(1),
                    byteSize = cursor.getLong(2),
                )
            }
        }
        return result
    }

    @Synchronized
    override fun applyBatch(key: NativeOfflineArchiveDb.ThreadKey, batch: NativeOfflineArchiveDb.BatchWrite) {
        if (!batch.hasChanges) return
        database.beginTransactionNonExclusive()
        try {
            val header = batch.threadHeader
            if (header != null) require(header.hostStamp == key.hostStamp)
            var generationId = findGenerationId(key)
            if (header != null) {
                if (generationId == null) {
                    val values = ContentValues().apply {
                        put("thread_id", key.threadId)
                        put("host_stamp", header.hostStamp)
                        put("title", header.title)
                        put("forum_name", header.forumName)
                        put("stage", header.stage)
                        put("header_proto", header.headerProto)
                        put("default_sort_type", header.defaultSortType ?: 0)
                        put("saved_at", header.savedAt)
                        put("updated_at", batch.updatedAt)
                    }
                    database.insertOrThrow("threads", null, values)
                    generationId = findGenerationId(key)
                } else {
                    val values = ContentValues().apply {
                        if (header.title.isNotEmpty()) put("title", header.title)
                        if (header.forumName.isNotEmpty()) put("forum_name", header.forumName)
                        put("stage", header.stage)
                        put("header_proto", header.headerProto)
                        if (header.defaultSortType != null) put("default_sort_type", header.defaultSortType)
                        put("updated_at", batch.updatedAt)
                    }
                    database.update("threads", values, "generation_id = ?", arrayOf(generationId.toString()))
                }
            }
            batch.users.forEach { user ->
                val values = ContentValues().apply {
                    put("host_stamp", key.hostStamp)
                    put("user_id", user.userId)
                    put("user_proto", user.proto)
                    user.portable?.let { put("portable_json", it) }
                    put("updated_at", user.updatedAt)
                }
                if (database.update("users", values, "host_stamp = ? AND user_id = ?", arrayOf(key.hostStamp, user.userId.toString())) == 0) {
                    database.insertOrThrow("users", null, values)
                }
            }
            if (batch.media.isNotEmpty()) {
                val existingMedia = if (batch.media.size > 1) {
                    readMediaBatchInternal(batch.media.mapTo(LinkedHashSet(batch.media.size)) { it.key })
                } else {
                    null
                }
                batch.media.forEach { media ->
                    val existing = if (existingMedia != null) existingMedia[media.key] else readMediaInternal(media.key)
                    val merged = existing?.mergedWith(media) ?: media
                    val values = ContentValues().apply {
                        put("rel_path", merged.relPath)
                        put("is_original", if (merged.original) 1 else 0)
                        put("preview_rel_path", merged.previewRelPath)
                        put("byte_size", merged.byteSize)
                        put("preview_byte_size", merged.previewByteSize)
                        put("gallery_rel_path", merged.galleryRelPath)
                        put("gallery_byte_size", merged.galleryByteSize)
                        put("source_url", merged.sourceUrl)
                    }
                    if (existing == null) {
                        values.put("media_key", media.key)
                        database.insertOrThrow("media", null, values)
                    } else {
                        database.update("media", values, "media_key = ?", arrayOf(media.key))
                    }
                    existingMedia?.put(media.key, merged)
                }
            }
            if (batch.avatars.isNotEmpty()) {
                database.compileStatement("UPDATE avatars SET rel_path = ?, byte_size = ? WHERE avatar_key = ?").use { updateAvatar ->
                    database.compileStatement("INSERT INTO avatars(avatar_key, rel_path, byte_size) VALUES (?, ?, ?)").use { insertAvatar ->
                        batch.avatars.forEach { avatar ->
                            updateAvatar.bindString(1, avatar.relPath)
                            updateAvatar.bindLong(2, avatar.byteSize)
                            updateAvatar.bindString(3, avatar.key)
                            if (updateAvatar.executeUpdateDelete() == 0) {
                                insertAvatar.bindString(1, avatar.key)
                                insertAvatar.bindString(2, avatar.relPath)
                                insertAvatar.bindLong(3, avatar.byteSize)
                                insertAvatar.executeInsert()
                            }
                        }
                    }
                }
            }
            if (generationId != null) {
                val generationArg = generationId.toString()
                if (batch.posts.isNotEmpty()) {
                    val existingPosts = if (batch.posts.size > 1) {
                        readPostMetaBatchInternal(generationId, batch.posts.mapTo(LinkedHashSet(batch.posts.size)) { it.postId })
                    } else {
                        null
                    }
                    batch.posts.forEach { post ->
                        val existing = if (existingPosts != null) existingPosts[post.postId] else readPostMetaInternal(generationId, post.postId)
                        if (existing == null) {
                            val values = ContentValues().apply {
                                put("generation_id", generationId)
                                put("post_id", post.postId)
                                put("floor", post.floor)
                                put("created_at", post.createdAt)
                                if (post.authorId != null) put("author_id", post.authorId) else putNull("author_id")
                                put("agree_num", post.agreeNum)
                                put("post_proto", post.proto)
                                post.portable?.let { put("portable_json", it) }
                                put("updated_at", batch.updatedAt)
                            }
                            database.insertOrThrow("posts", null, values)
                            existingPosts?.put(
                                post.postId,
                                NativeOfflineArchiveDb.KnownPostState(
                                    floor = post.floor,
                                    authorId = post.authorId,
                                    agreeNum = post.agreeNum,
                                ),
                            )
                        } else {
                            val replaceMetadata = shouldReplacePostMetadata(existing.floor, post.floor)
                            val nextFloor = if (replaceMetadata) post.floor else existing.floor
                            val nextAuthorId = if (post.authorId != null && (replaceMetadata || existing.authorId == null)) {
                                post.authorId
                            } else {
                                existing.authorId
                            }
                            val nextAgreeNum = maxOf(existing.agreeNum, post.agreeNum)
                            val values = ContentValues().apply {
                                if (replaceMetadata) {
                                    put("floor", post.floor)
                                    if (post.createdAt > 0) put("created_at", post.createdAt)
                                }
                                put("post_proto", post.proto)
                                post.portable?.let { put("portable_json", it) }
                                if (post.authorId != null && (replaceMetadata || existing.authorId == null)) {
                                    put("author_id", post.authorId)
                                }
                                if (post.agreeNum > existing.agreeNum) {
                                    put("agree_num", post.agreeNum)
                                }
                                put("updated_at", batch.updatedAt)
                            }
                            database.update(
                                "posts",
                                values,
                                "generation_id = ? AND post_id = ?",
                                arrayOf(generationArg, post.postId.toString()),
                            )
                            existingPosts?.put(
                                post.postId,
                                NativeOfflineArchiveDb.KnownPostState(
                                    floor = nextFloor,
                                    authorId = nextAuthorId,
                                    agreeNum = nextAgreeNum,
                                ),
                            )
                        }
                    }
                }
                batch.hotPages.forEach { NativeOfflineArchiveHotOrder.applyPage(database, generationId, it) }
                if (batch.subfloorMetas.isNotEmpty()) {
                    database.compileStatement(
                        "INSERT OR REPLACE INTO subfloor_meta(generation_id, parent_post_id, meta_proto, updated_at) VALUES (?, ?, ?, ?)",
                    ).use { stmt ->
                        batch.subfloorMetas.forEach { meta ->
                            stmt.bindLong(1, generationId)
                            stmt.bindLong(2, meta.parentPostId)
                            stmt.bindBlob(3, meta.metaProto)
                            stmt.bindLong(4, meta.updatedAt)
                            stmt.executeInsert()
                        }
                    }
                }
                batch.subposts.forEach { subpost ->
                    val values = ContentValues().apply {
                        put("generation_id", generationId)
                        put("parent_post_id", subpost.parentPostId)
                        put("subpost_id", subpost.subpostId)
                        put("created_at", subpost.createdAt)
                        if (subpost.authorId != null) put("author_id", subpost.authorId) else putNull("author_id")
                        put("subpost_proto", subpost.proto)
                        subpost.portable?.let { put("portable_json", it) }
                        put("updated_at", batch.updatedAt)
                    }
                    val inserted = database.insertWithOnConflict("subposts", null, values, SQLiteDatabase.CONFLICT_IGNORE)
                    if (inserted == -1L) {
                        val patch = ContentValues().apply {
                            if (subpost.authorId != null) put("author_id", subpost.authorId)
                            if (subpost.createdAt > 0) put("created_at", subpost.createdAt)
                            put("subpost_proto", subpost.proto)
                            subpost.portable?.let { put("portable_json", it) }
                            put("updated_at", batch.updatedAt)
                        }
                        database.update(
                            "subposts",
                            patch,
                            "generation_id = ? AND parent_post_id = ? AND subpost_id = ?",
                            arrayOf(generationArg, subpost.parentPostId.toString(), subpost.subpostId.toString()),
                        )
                    }
                }
                batch.subfloorHotPages.forEach { NativeOfflineArchiveSubfloorOrder.applyPage(database, generationId, it) }
                if (batch.threadMediaKeys.isNotEmpty()) {
                    database.compileStatement("INSERT OR IGNORE INTO thread_media(generation_id, media_key) VALUES (?, ?)").use { stmt ->
                        batch.threadMediaKeys.forEach { mediaKey ->
                            stmt.bindLong(1, generationId)
                            stmt.bindString(2, mediaKey)
                            stmt.executeInsert()
                        }
                    }
                }
                if (batch.threadAvatarKeys.isNotEmpty()) {
                    database.compileStatement("INSERT OR IGNORE INTO thread_avatars(generation_id, avatar_key) VALUES (?, ?)").use { stmt ->
                        batch.threadAvatarKeys.forEach { avatarKey ->
                            stmt.bindLong(1, generationId)
                            stmt.bindString(2, avatarKey)
                            stmt.executeInsert()
                        }
                    }
                }
                if (batch.threadUserIds.isNotEmpty() || batch.users.isNotEmpty()) {
                    val userIdsToLink = LinkedHashSet<Long>(batch.threadUserIds.size + batch.users.size)
                    userIdsToLink.addAll(batch.threadUserIds)
                    batch.users.forEach { userIdsToLink += it.userId }
                    database.compileStatement("INSERT OR IGNORE INTO thread_users(generation_id, user_id) VALUES (?, ?)").use { stmt ->
                        userIdsToLink.forEach { uid ->
                            stmt.bindLong(1, generationId)
                            stmt.bindLong(2, uid)
                            stmt.executeInsert()
                        }
                    }
                }
            if (batch.defaultSortType != null || header == null || batch.firstSaveInfo != null || batch.lastSaveInfo != null) {
                val touch = ContentValues().apply {
                    batch.defaultSortType?.let { put("default_sort_type", it) }
                    batch.firstSaveInfo?.let { put("first_save_info", it.toJson().toString()) }
                    batch.lastSaveInfo?.let { put("last_save_info", it.toJson().toString()) }
                    if (header == null) put("updated_at", batch.updatedAt)
                }
                database.update("threads", touch, "generation_id = ?", arrayOf(generationArg))
            }
            }
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
    }

    @Synchronized
    override fun deleteThread(threadId: String): NativeOfflineArchiveDb.DeleteResult {
        var deleted = false
        val orphanMedia = ArrayList<String>()
        val orphanAvatars = ArrayList<String>()
        database.beginTransactionNonExclusive()
        try {
            deleted = database.delete("threads", "thread_id = ?", arrayOf(threadId)) > 0
            collectAndPurgeOrphans(orphanMedia, orphanAvatars)
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
        runCatching { NativeOfflineArchiveSchema.execPragmaQuery(database, "PRAGMA incremental_vacuum(64)") }
        return NativeOfflineArchiveDb.DeleteResult(deleted, orphanMedia, orphanAvatars)
    }

    @Synchronized
    override fun deleteAllThreads(): NativeOfflineArchiveDb.DeleteResult {
        var deleted = false
        val orphanMedia = ArrayList<String>()
        val orphanAvatars = ArrayList<String>()
        database.beginTransactionNonExclusive()
        try {
            deleted = database.delete("threads", null, null) > 0
            collectAndPurgeOrphans(orphanMedia, orphanAvatars)
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
        runCatching { NativeOfflineArchiveSchema.execPragmaQuery(database, "PRAGMA incremental_vacuum") }
        return NativeOfflineArchiveDb.DeleteResult(deleted, orphanMedia, orphanAvatars)
    }

    @Synchronized
    override fun close() {
        if (database.isOpen) database.close()
    }

    private fun readMediaInternal(key: String): NativeOfflineArchiveDb.MediaRecord? {
        database.rawQuery(
            "SELECT $MEDIA_COLUMNS FROM media m WHERE m.media_key = ?",
            arrayOf(key),
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            return readMediaRow(cursor)
        }
    }

    private fun readMediaRow(cursor: android.database.Cursor) = NativeOfflineArchiveDb.MediaRecord(
        key = cursor.getString(0),
        relPath = cursor.getString(1),
        original = cursor.getInt(2) != 0,
        previewRelPath = cursor.getString(3),
        byteSize = cursor.getLong(4),
        previewByteSize = cursor.getLong(5),
        galleryRelPath = cursor.getString(6),
        galleryByteSize = cursor.getLong(7),
        sourceUrl = cursor.getString(8),
    )

    private fun readPostMetaInternal(generationId: Long, postId: Long): NativeOfflineArchiveDb.KnownPostState? {
        database.rawQuery(
            "SELECT floor, author_id, agree_num FROM posts WHERE generation_id = ? AND post_id = ?",
            arrayOf(generationId.toString(), postId.toString()),
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            return NativeOfflineArchiveDb.KnownPostState(
                floor = cursor.getInt(0),
                authorId = if (cursor.isNull(1)) null else cursor.getLong(1),
                agreeNum = cursor.getLong(2),
            )
        }
    }

    private fun readMediaBatchInternal(keys: Set<String>): HashMap<String, NativeOfflineArchiveDb.MediaRecord> {
        val result = HashMap<String, NativeOfflineArchiveDb.MediaRecord>(keys.size)
        keys.chunked(800).forEach { chunk ->
            database.rawQuery(
                "SELECT $MEDIA_COLUMNS FROM media m WHERE m.media_key IN (${chunk.placeholders()})",
                chunk.toTypedArray(),
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val record = readMediaRow(cursor)
                    result[record.key] = record
                }
            }
        }
        return result
    }

    private fun readPostMetaBatchInternal(
        generationId: Long,
        postIds: Set<Long>,
    ): HashMap<Long, NativeOfflineArchiveDb.KnownPostState> {
        val result = HashMap<Long, NativeOfflineArchiveDb.KnownPostState>(postIds.size)
        val genArg = generationId.toString()
        postIds.chunked(800).forEach { chunk ->
            val args = Array(chunk.size + 1) { index -> if (index == 0) genArg else chunk[index - 1].toString() }
            database.rawQuery(
                "SELECT post_id, floor, author_id, agree_num FROM posts WHERE generation_id = ? AND post_id IN (${chunk.placeholders()})",
                args,
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    result[cursor.getLong(0)] = NativeOfflineArchiveDb.KnownPostState(
                        floor = cursor.getInt(1),
                        authorId = if (cursor.isNull(2)) null else cursor.getLong(2),
                        agreeNum = cursor.getLong(3),
                    )
                }
            }
        }
        return result
    }

    private fun collectAndPurgeOrphans(orphanMedia: MutableList<String>, orphanAvatars: MutableList<String>) {
        var hasOrphanMedia = false
        database.rawQuery(
            """
            SELECT m.rel_path, m.preview_rel_path, m.gallery_rel_path
            FROM media m
            WHERE NOT EXISTS (SELECT 1 FROM thread_media tm WHERE tm.media_key = m.media_key)
            """.trimIndent(),
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                hasOrphanMedia = true
                val primary = cursor.getString(0)
                val preview = cursor.getString(1)
                val gallery = cursor.getString(2)
                if (primary != null) orphanMedia += primary
                if (preview != null && preview != primary) orphanMedia += preview
                if (gallery != null && gallery != primary && gallery != preview) orphanMedia += gallery
            }
        }
        if (hasOrphanMedia) {
            database.execSQL(
                "DELETE FROM media WHERE NOT EXISTS (SELECT 1 FROM thread_media tm WHERE tm.media_key = media.media_key)",
            )
        }
        var hasOrphanAvatars = false
        database.rawQuery(
            """
            SELECT a.rel_path
            FROM avatars a
            WHERE NOT EXISTS (SELECT 1 FROM thread_avatars ta WHERE ta.avatar_key = a.avatar_key)
            """.trimIndent(),
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                hasOrphanAvatars = true
                orphanAvatars += cursor.getString(0)
            }
        }
        if (hasOrphanAvatars) {
            database.execSQL(
                "DELETE FROM avatars WHERE NOT EXISTS (SELECT 1 FROM thread_avatars ta WHERE ta.avatar_key = avatars.avatar_key)",
            )
        }
        database.execSQL(
            """
            DELETE FROM users
            WHERE NOT EXISTS (
                SELECT 1 FROM posts p JOIN threads t ON t.generation_id = p.generation_id
                WHERE p.author_id = users.user_id AND t.host_stamp = users.host_stamp
            ) AND NOT EXISTS (
                SELECT 1 FROM subposts s JOIN threads t ON t.generation_id = s.generation_id
                WHERE s.author_id = users.user_id AND t.host_stamp = users.host_stamp
            ) AND NOT EXISTS (
                SELECT 1 FROM thread_users tu JOIN threads t ON t.generation_id = tu.generation_id
                WHERE tu.user_id = users.user_id AND t.host_stamp = users.host_stamp
            )
            """.trimIndent(),
        )
    }

    @Synchronized
    override fun findGenerationId(key: NativeOfflineArchiveDb.ThreadKey): Long? {
        database.rawQuery(
            "SELECT generation_id FROM threads WHERE thread_id = ? AND host_stamp = ? LIMIT 1",
            arrayOf(key.threadId, key.hostStamp),
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getLong(0) else null
        }
    }

    private fun Collection<*>.placeholders(): String = joinToString(",") { "?" }

    companion object {
        const val SCHEMA_VERSION = NativeOfflineArchiveSchema.VERSION
        private val preserveArchiveOnCorruption = DatabaseErrorHandler { }
        private const val MEDIA_COLUMNS = "m.media_key, m.rel_path, m.is_original, m.preview_rel_path, " +
            "m.byte_size, m.preview_byte_size, m.gallery_rel_path, m.gallery_byte_size, m.source_url"
        private const val SAVE_COUNT_COLUMNS = """
            (SELECT COUNT(*) FROM posts p WHERE p.generation_id = t.generation_id AND p.floor != 1) AS reply_count,
            (SELECT COUNT(DISTINCT s.parent_post_id) FROM subposts s WHERE s.generation_id = t.generation_id) AS subfloor_count,
            (SELECT COUNT(*) FROM thread_media tm WHERE tm.generation_id = t.generation_id) AS media_count,
            (SELECT COUNT(*) FROM thread_media tm JOIN media m ON m.media_key = tm.media_key
                WHERE tm.generation_id = t.generation_id AND m.is_original = 1) AS original_count
        """
        private const val PORTABLE_COVERAGE_COLUMNS = """
            EXISTS(SELECT 1 FROM posts p WHERE p.generation_id = t.generation_id AND p.portable_json IS NOT NULL) OR
            EXISTS(SELECT 1 FROM subposts s WHERE s.generation_id = t.generation_id AND s.portable_json IS NOT NULL) AS has_portable_content,
            NOT EXISTS(SELECT 1 FROM posts p WHERE p.generation_id = t.generation_id) OR
            EXISTS(SELECT 1 FROM posts p WHERE p.generation_id = t.generation_id AND p.portable_json IS NULL) OR
            EXISTS(SELECT 1 FROM subposts s WHERE s.generation_id = t.generation_id AND
                (s.portable_json IS NULL OR NOT EXISTS(SELECT 1 FROM posts p
                    WHERE p.generation_id = s.generation_id AND p.post_id = s.parent_post_id))) AS has_portable_gap
        """
        private const val POST_ASC_ORDER = "CASE WHEN floor = 1 THEN 0 WHEN floor > 1 THEN 1 ELSE 2 END, " +
            "CASE WHEN floor > 0 THEN floor ELSE 2147483647 END, " +
            "CASE WHEN created_at > 0 THEN created_at ELSE 2147483647 END, post_id"
        private const val SUBPOST_TIME = "CASE WHEN created_at > 0 THEN created_at ELSE 2147483647 END"
        private const val SUBPOST_ASC_ORDER = "$SUBPOST_TIME, subposts.subpost_id"

        fun shouldReplacePostMetadata(existingFloor: Int, incomingFloor: Int): Boolean = when {
            existingFloor == 1 -> incomingFloor == 1
            existingFloor > 1 -> false
            else -> incomingFloor > 0
        }

        fun shouldUpgradePost(
            existing: NativeOfflineArchiveDb.KnownPostState,
            incoming: NativeOfflineArchiveDb.PostRecord,
        ): Boolean = shouldReplacePostMetadata(existing.floor, incoming.floor) ||
            (existing.authorId == null && incoming.authorId != null) ||
            (incoming.agreeNum > existing.agreeNum)
    }
}
