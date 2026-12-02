package com.etuza.mediadownloader

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local metadata database. Video/audio bytes remain in ETUZA/Media files;
 * SQLite stores catalogue entries, transfer state, playback history and settings.
 */
class EtuzaDatabase private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "etuza_media.db", null, 1) {

    companion object {
        @Volatile private var instance: EtuzaDatabase? = null
        fun get(context: Context): EtuzaDatabase =
            instance ?: synchronized(this) {
                instance ?: EtuzaDatabase(context).also { instance = it }
            }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE media (
                id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                category TEXT NOT NULL DEFAULT 'Movies',
                telegram_url TEXT NOT NULL DEFAULT '',
                download_url TEXT NOT NULL DEFAULT '',
                poster_url TEXT NOT NULL DEFAULT '',
                updated_at INTEGER NOT NULL
            )
        """.trimIndent())
        db.execSQL("""
            CREATE TABLE downloads (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                media_id TEXT NOT NULL DEFAULT '',
                title TEXT NOT NULL,
                source_url TEXT NOT NULL,
                file_path TEXT NOT NULL,
                bytes_downloaded INTEGER NOT NULL DEFAULT 0,
                total_bytes INTEGER NOT NULL DEFAULT -1,
                status TEXT NOT NULL DEFAULT 'queued',
                updated_at INTEGER NOT NULL,
                UNIQUE(source_url)
            )
        """.trimIndent())
        db.execSQL("""
            CREATE TABLE playback_history (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                media_id TEXT NOT NULL DEFAULT '',
                title TEXT NOT NULL,
                file_path TEXT NOT NULL DEFAULT '',
                position_ms INTEGER NOT NULL DEFAULT 0,
                played_at INTEGER NOT NULL
            )
        """.trimIndent())
        db.execSQL("""
            CREATE TABLE settings (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            )
        """.trimIndent())
        db.execSQL("CREATE INDEX idx_downloads_status ON downloads(status)")
        db.execSQL("CREATE INDEX idx_history_played ON playback_history(played_at DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Keep this explicit when a future schema version is introduced.
    }

    @Synchronized
    fun saveCatalogue(items: JSONArray) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("media", null, null)
            val now = System.currentTimeMillis()
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val title = item.optString("title", item.optString("name", "Media"))
                val telegram = item.optString("telegram_url", item.optString("url", ""))
                val id = item.optString("id").ifBlank { telegram.ifBlank { "$title#$i" } }
                val values = ContentValues().apply {
                    put("id", id); put("title", title)
                    put("category", item.optString("category", item.optString("type", "Movies")))
                    put("telegram_url", telegram)
                    put("download_url", item.optString("download_url", item.optString("media_url", "")))
                    put("poster_url", item.optString("poster_url", ""))
                    put("updated_at", now)
                }
                db.insertWithOnConflict("media", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    @Synchronized
    fun loadCatalogue(): JSONArray {
        val result = JSONArray()
        readableDatabase.rawQuery(
            "SELECT title, category, telegram_url, download_url, poster_url, id FROM media ORDER BY title",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.put(JSONObject()
                    .put("title", cursor.getString(0))
                    .put("category", cursor.getString(1))
                    .put("telegram_url", cursor.getString(2))
                    .put("download_url", cursor.getString(3))
                    .put("poster_url", cursor.getString(4))
                    .put("id", cursor.getString(5)))
            }
        }
        return result
    }

    @Synchronized
    fun recordDownload(title: String, url: String, path: String, bytes: Long, total: Long, state: String) {
        val values = ContentValues().apply {
            put("title", title); put("source_url", url); put("file_path", path)
            put("bytes_downloaded", bytes); put("total_bytes", total)
            put("status", state); put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("downloads", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun saveSetting(key: String, value: String) {
        val values = ContentValues().apply { put("key", key); put("value", value) }
        writableDatabase.insertWithOnConflict("settings", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getSetting(key: String): String? =
        readableDatabase.rawQuery("SELECT value FROM settings WHERE key=?", arrayOf(key)).use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    fun recordPlayback(title: String, path: String, positionMs: Long = 0L) {
        val values = ContentValues().apply {
            put("title", title); put("file_path", path); put("position_ms", positionMs)
            put("played_at", System.currentTimeMillis())
        }
        writableDatabase.insert("playback_history", null, values)
    }
}
