package com.forbidad4tieba.hook.feature.ui

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.forbidad4tieba.hook.feature.ui.NativeOfflineArchiveDb.SubfloorHotOrder
import com.forbidad4tieba.hook.feature.ui.NativeOfflineArchiveDb.SubfloorHotPageWrite

/** Stores server order independently for each parent; unranked replies remain readable. */
internal object NativeOfflineArchiveSubfloorOrder {
    private const val TABLE = "subpost_hot_order"
    private const val SCOPE = "generation_id = ? AND parent_post_id = ?"
    const val READ_JOIN = "LEFT JOIN subpost_hot_order h ON h.generation_id = subposts.generation_id " +
        "AND h.parent_post_id = subposts.parent_post_id AND h.subpost_id = subposts.subpost_id AND h.is_current = 1"
    const val READ_ORDER = "h.subpost_id IS NULL, h.hot_page, h.hot_position"

    fun changes(ranks: List<SubfloorHotOrder>, page: SubfloorHotPageWrite): Boolean {
        if (page.preview) {
            val current = ranks.filter { it.current && it.parentId == page.parentId }
            // A preview may seed or extend the same prefix, never displace a fuller server ranking.
            if (current.isNotEmpty() && (current.any { it.page != 1 } || page.positions.size <= current.size ||
                    current.any { page.positions[it.postId] != it.position })) return false
        }
        val current = ranks.filter { it.current && it.parentId == page.parentId && (page.replacesRanking || it.page == page.page) }
        return current.any { it.page != page.page } || current.associate { it.postId to it.position } != page.positions
    }

    fun read(database: SQLiteDatabase, generationId: Long, parentIds: Set<Long>?): List<SubfloorHotOrder> = buildList {
        val batches = parentIds?.sorted()?.chunked(800) ?: listOf(null)
        batches.forEach { parents ->
            val scope = parents?.joinToString(",", prefix = " AND parent_post_id IN (", postfix = ")") { "?" }.orEmpty()
            database.rawQuery(
                "SELECT parent_post_id, subpost_id, hot_page, hot_position, is_current FROM $TABLE WHERE generation_id = ?$scope " +
                    "ORDER BY parent_post_id, is_current DESC, hot_page, hot_position, subpost_id",
                (listOf(generationId.toString()) + parents.orEmpty().map(Long::toString)).toTypedArray(),
            ).use { cursor ->
                while (cursor.moveToNext()) add(SubfloorHotOrder(cursor.getLong(0), cursor.getLong(1), cursor.getInt(2), cursor.getInt(3), cursor.getInt(4) != 0))
            }
        }
    }

    fun applyPage(database: SQLiteDatabase, generationId: Long, page: SubfloorHotPageWrite) {
        val scope = arrayOf(generationId.toString(), page.parentId.toString())
        val displaced = ContentValues(1).apply { put("is_current", 0) }
        database.update(TABLE, displaced, "$SCOPE AND is_current = 1" + if (page.replacesRanking) "" else " AND hot_page = ?",
            if (page.replacesRanking) scope else scope + page.page.toString())
        page.positions.forEach { (postId, position) ->
            val values = ContentValues().apply {
                put("hot_page", page.page); put("hot_position", position); put("is_current", 1)
            }
            if (database.update(TABLE, values, "$SCOPE AND subpost_id = ?", scope + postId.toString()) == 0) {
                values.put("generation_id", generationId); values.put("parent_post_id", page.parentId); values.put("subpost_id", postId)
                database.insertOrThrow(TABLE, null, values)
            }
        }
    }
}
