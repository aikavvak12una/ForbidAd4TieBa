package com.forbidad4tieba.hook.feature.ui

import android.database.sqlite.SQLiteDatabase

/** Owns creation and validation of the current development schema. */
internal object NativeOfflineArchiveSchema {
    private const val LEGACY_VERSION = 12
    const val VERSION = 13

    private val legacyColumns = mapOf(
        "threads" to "generation_id thread_id title forum_name stage host_stamp header_proto default_sort_type saved_at updated_at first_save_info last_save_info",
        "posts" to "generation_id post_id floor created_at author_id agree_num post_proto updated_at portable_json",
        "subposts" to "generation_id parent_post_id subpost_id created_at author_id subpost_proto updated_at portable_json",
        "subfloor_meta" to "generation_id parent_post_id meta_proto updated_at",
        "users" to "host_stamp user_id user_proto updated_at portable_json",
        "media" to "media_key rel_path is_original preview_rel_path byte_size preview_byte_size gallery_rel_path gallery_byte_size",
        "avatars" to "avatar_key rel_path byte_size",
        "thread_media" to "generation_id media_key",
        "thread_avatars" to "generation_id avatar_key",
        "thread_users" to "generation_id user_id",
        "post_hot_order" to "generation_id only_author post_id hot_page hot_position is_current",
        "subpost_hot_order" to "generation_id parent_post_id subpost_id hot_page hot_position is_current",
    ).mapValues { (_, definition) -> definition.split(' ') }

    private val columns = mapOf(
        "threads" to "generation_id thread_id title forum_name stage host_stamp header_proto default_sort_type saved_at updated_at first_save_info last_save_info",
        "posts" to "generation_id post_id floor created_at author_id agree_num post_proto updated_at portable_json",
        "subposts" to "generation_id parent_post_id subpost_id created_at author_id subpost_proto updated_at portable_json",
        "subfloor_meta" to "generation_id parent_post_id meta_proto updated_at",
        "users" to "host_stamp user_id user_proto updated_at portable_json",
        "media" to "media_key rel_path is_original preview_rel_path byte_size preview_byte_size gallery_rel_path gallery_byte_size source_url",
        "avatars" to "avatar_key rel_path byte_size",
        "thread_media" to "generation_id media_key",
        "thread_avatars" to "generation_id avatar_key",
        "thread_users" to "generation_id user_id",
        "post_hot_order" to "generation_id only_author post_id hot_page hot_position is_current",
        "subpost_hot_order" to "generation_id parent_post_id subpost_id hot_page hot_position is_current",
    ).mapValues { (_, definition) -> definition.split(' ') }

    private fun existing(database: SQLiteDatabase, table: String): Set<String> =
        database.rawQuery("PRAGMA main.table_info($table)", null).use { cursor ->
            buildSet { while (cursor.moveToNext()) add(cursor.getString(1)) }
        }

    fun isSupportedVersion(version: Int): Boolean = version == LEGACY_VERSION || version == VERSION

    fun completeForVersion(database: SQLiteDatabase, version: Int): Boolean {
        val expected = when (version) {
            LEGACY_VERSION -> legacyColumns
            VERSION -> columns
            else -> return false
        }
        return expected.all { (table, required) -> existing(database, table).containsAll(required) }
    }

    fun complete(database: SQLiteDatabase): Boolean =
        columns.all { (table, required) -> existing(database, table).containsAll(required) }

    fun configure(db: SQLiteDatabase) {
        val autoVacuum = db.rawQuery("PRAGMA auto_vacuum", null).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
        if (autoVacuum != 2) {
            val pageCount = db.rawQuery("PRAGMA page_count", null).use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else 0L
            }
            if (pageCount == 0L) {
                db.execSQL("PRAGMA auto_vacuum = INCREMENTAL")
            }
        }
        db.enableWriteAheadLogging()
        execPragmaQuery(db, "PRAGMA journal_mode = WAL")
        db.execSQL("PRAGMA synchronous = NORMAL")
        db.setForeignKeyConstraintsEnabled(true)
        execPragmaQuery(db, "PRAGMA busy_timeout = 5000")
    }

    fun execPragmaQuery(db: SQLiteDatabase, sql: String) {
        db.rawQuery(sql, null).use { cursor ->
            while (cursor.moveToNext()) Unit
        }
    }

    fun initialize(db: SQLiteDatabase, postAscOrder: String) {
        if (db.version == VERSION) return
        if (db.version == LEGACY_VERSION) {
            migrateFrom12To13(db)
            return
        }
        require(db.version == 0) { "Unsupported offline archive schema: ${db.version}" }
        db.beginTransaction()
        try {
            db.execSQL(
                """
                CREATE TABLE threads (
                    generation_id INTEGER PRIMARY KEY AUTOINCREMENT,
                    thread_id TEXT NOT NULL,
                    title TEXT NOT NULL DEFAULT '',
                    forum_name TEXT NOT NULL DEFAULT '',
                    stage INTEGER NOT NULL,
                    host_stamp TEXT NOT NULL,
                    header_proto BLOB NOT NULL,
                    default_sort_type INTEGER NOT NULL DEFAULT 0,
                    saved_at INTEGER NOT NULL,
                    updated_at INTEGER NOT NULL,
                    first_save_info TEXT,
                    last_save_info TEXT,
                    UNIQUE (thread_id, host_stamp)
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE posts (
                    generation_id INTEGER NOT NULL,
                    post_id INTEGER NOT NULL,
                    floor INTEGER NOT NULL DEFAULT 0,
                    created_at INTEGER NOT NULL DEFAULT 0,
                    author_id INTEGER,
                    hot_page INTEGER,
                    hot_position INTEGER,
                    agree_num INTEGER NOT NULL DEFAULT 0,
                    post_proto BLOB NOT NULL,
                    updated_at INTEGER NOT NULL,
                    portable_json TEXT,
                    PRIMARY KEY (generation_id, post_id),
                    FOREIGN KEY (generation_id) REFERENCES threads(generation_id) ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE subfloor_meta (
                    generation_id INTEGER NOT NULL,
                    parent_post_id INTEGER NOT NULL,
                    meta_proto BLOB NOT NULL,
                    updated_at INTEGER NOT NULL,
                    PRIMARY KEY (generation_id, parent_post_id),
                    FOREIGN KEY (generation_id) REFERENCES threads(generation_id) ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE subposts (
                    generation_id INTEGER NOT NULL,
                    parent_post_id INTEGER NOT NULL,
                    subpost_id INTEGER NOT NULL,
                    created_at INTEGER NOT NULL DEFAULT 0,
                    author_id INTEGER,
                    subpost_proto BLOB NOT NULL,
                    updated_at INTEGER NOT NULL,
                    portable_json TEXT,
                    PRIMARY KEY (generation_id, parent_post_id, subpost_id),
                    FOREIGN KEY (generation_id) REFERENCES threads(generation_id) ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE users (
                    host_stamp TEXT NOT NULL,
                    user_id INTEGER NOT NULL,
                    user_proto BLOB NOT NULL,
                    updated_at INTEGER NOT NULL,
                    portable_json TEXT,
                    PRIMARY KEY (host_stamp, user_id)
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE media (
                    media_key TEXT PRIMARY KEY NOT NULL,
                    rel_path TEXT NOT NULL,
                    is_original INTEGER NOT NULL DEFAULT 0,
                    preview_rel_path TEXT,
                    byte_size INTEGER NOT NULL,
                    preview_byte_size INTEGER NOT NULL DEFAULT 0,
                    gallery_rel_path TEXT,
                    gallery_byte_size INTEGER NOT NULL DEFAULT 0,
                    source_url TEXT
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE avatars (
                    avatar_key TEXT PRIMARY KEY NOT NULL,
                    rel_path TEXT NOT NULL,
                    byte_size INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE thread_media (
                    generation_id INTEGER NOT NULL,
                    media_key TEXT NOT NULL,
                    PRIMARY KEY (generation_id, media_key),
                    FOREIGN KEY (generation_id) REFERENCES threads(generation_id) ON DELETE CASCADE,
                    FOREIGN KEY (media_key) REFERENCES media(media_key) ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE thread_avatars (
                    generation_id INTEGER NOT NULL,
                    avatar_key TEXT NOT NULL,
                    PRIMARY KEY (generation_id, avatar_key),
                    FOREIGN KEY (generation_id) REFERENCES threads(generation_id) ON DELETE CASCADE,
                    FOREIGN KEY (avatar_key) REFERENCES avatars(avatar_key) ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE thread_users (
                    generation_id INTEGER NOT NULL,
                    user_id INTEGER NOT NULL,
                    PRIMARY KEY (generation_id, user_id),
                    FOREIGN KEY (generation_id) REFERENCES threads(generation_id) ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE post_hot_order (
                    generation_id INTEGER NOT NULL,
                    only_author INTEGER NOT NULL CHECK (only_author IN (0, 1)),
                    post_id INTEGER NOT NULL,
                    hot_page INTEGER NOT NULL CHECK (hot_page > 0),
                    hot_position INTEGER NOT NULL CHECK (hot_position > 0),
                    is_current INTEGER NOT NULL DEFAULT 1 CHECK (is_current IN (0, 1)),
                    PRIMARY KEY (generation_id, only_author, post_id),
                    FOREIGN KEY (generation_id, post_id) REFERENCES posts(generation_id, post_id) ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX idx_hot_order_read ON post_hot_order(generation_id, only_author, is_current DESC, hot_page, hot_position, post_id)")
            createSubfloorOrder(db)
            db.execSQL("CREATE INDEX idx_posts_author ON posts(author_id)")
            db.execSQL("CREATE INDEX idx_posts_thread_order ON posts(generation_id, $postAscOrder)")
            db.execSQL("CREATE INDEX idx_subposts_author ON subposts(author_id)")
            db.execSQL("CREATE INDEX idx_subposts_parent_order ON subposts(generation_id, parent_post_id, created_at, subpost_id)")
            db.execSQL("CREATE INDEX idx_thread_avatars_key ON thread_avatars(avatar_key)")
            db.execSQL("CREATE INDEX idx_thread_media_key ON thread_media(media_key)")
            db.execSQL("CREATE INDEX idx_thread_users_uid ON thread_users(user_id)")
            db.execSQL("CREATE INDEX idx_threads_host_updated ON threads(host_stamp, updated_at DESC, thread_id DESC)")
            db.version = VERSION
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun migrateFrom12To13(db: SQLiteDatabase) {
        db.beginTransaction()
        try {
            if ("source_url" !in existing(db, "media")) {
                db.execSQL("ALTER TABLE media ADD COLUMN source_url TEXT")
            }
            db.version = VERSION
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun createSubfloorOrder(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE subpost_hot_order (
                generation_id INTEGER NOT NULL,
                parent_post_id INTEGER NOT NULL,
                subpost_id INTEGER NOT NULL,
                hot_page INTEGER NOT NULL CHECK (hot_page > 0),
                hot_position INTEGER NOT NULL CHECK (hot_position > 0),
                is_current INTEGER NOT NULL DEFAULT 1 CHECK (is_current IN (0, 1)),
                PRIMARY KEY (generation_id, parent_post_id, subpost_id),
                FOREIGN KEY (generation_id, parent_post_id, subpost_id)
                    REFERENCES subposts(generation_id, parent_post_id, subpost_id) ON DELETE CASCADE
            )
        """.trimIndent())
        db.execSQL("CREATE INDEX idx_subpost_hot_read ON subpost_hot_order(generation_id, parent_post_id, is_current, hot_page, hot_position)")
    }
}
