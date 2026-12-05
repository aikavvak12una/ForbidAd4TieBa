package com.forbidad4tieba.hook.feature.ui

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets

internal object NativeOfflineArchiveHotOrder {
    private const val TABLE = "post_hot_order"
    private const val POST_KEY = "generation_id = ? AND only_author = ? AND post_id = ?"

    fun changes(ranks: List<NativeOfflineTrialTargets.HotOrder>, page: NativeOfflineArchiveDb.HotPageWrite): Boolean {
        val current = ranks.filter { it.current && it.onlyAuthor == page.onlyAuthor && (page.replacesRanking || it.page == page.page) }
        return current.any { it.page != page.page } || current.associate { it.postId to it.position } != page.positions
    }

    fun read(database: SQLiteDatabase, generationId: Long): List<NativeOfflineTrialTargets.HotOrder> = database.rawQuery(
        "SELECT only_author, post_id, hot_page, hot_position, is_current FROM $TABLE WHERE generation_id = ? " +
            "ORDER BY only_author, is_current DESC, hot_page, hot_position, post_id",
        arrayOf(generationId.toString()),
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                add(NativeOfflineTrialTargets.HotOrder(
                    onlyAuthor = cursor.getInt(0) != 0,
                    postId = cursor.getLong(1),
                    page = cursor.getInt(2),
                    position = cursor.getInt(3),
                    current = cursor.getInt(4) != 0,
                ))
            }
        }
    }

    fun applyPage(database: SQLiteDatabase, generationId: Long, page: NativeOfflineArchiveDb.HotPageWrite) {
        val generation = generationId.toString()
        val authorScope = if (page.onlyAuthor) "1" else "0"
        if (page.replacesRanking) {
            val displaced = ContentValues(1).apply { put("is_current", 0) }
            database.update(TABLE, displaced, "generation_id = ? AND only_author = ? AND is_current = 1", arrayOf(generation, authorScope))
        }
        val current = HashMap<Long, Int>()
        database.rawQuery(
            "SELECT post_id, hot_position FROM $TABLE " +
                "WHERE generation_id = ? AND only_author = ? AND is_current = 1 AND hot_page = ?",
            arrayOf(generation, authorScope, page.page.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) current[cursor.getLong(0)] = cursor.getInt(1)
        }
        page.positions.forEach { (postId, position) ->
            if (current.remove(postId) == position) return@forEach
            val values = ContentValues().apply {
                put("hot_page", page.page)
                put("hot_position", position)
                put("is_current", 1)
            }
            if (database.update(TABLE, values, POST_KEY, arrayOf(generation, authorScope, postId.toString())) == 0) {
                values.put("generation_id", generationId)
                values.put("only_author", if (page.onlyAuthor) 1 else 0)
                values.put("post_id", postId)
                database.insertOrThrow(TABLE, null, values)
            }
        }
        if (current.isEmpty()) return
        val displaced = ContentValues(1).apply { put("is_current", 0) }
        current.keys.forEach { postId ->
            database.update(TABLE, displaced, POST_KEY, arrayOf(generation, authorScope, postId.toString()))
        }
    }
}
