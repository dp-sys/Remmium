package com.remmium

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class LibraryEntry(val id: Long, val kind: String, val title: String, val url: String, val folder: String, val time: Long)

class LibraryDb(context: Context) : SQLiteOpenHelper(context, "library.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE entries (id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT NOT NULL, title TEXT NOT NULL, url TEXT NOT NULL, folder TEXT NOT NULL, time INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX entry_kind_time ON entries(kind,time)")
        db.execSQL("CREATE TABLE folders(name TEXT PRIMARY KEY)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
    fun entries(kind: String): List<LibraryEntry> = readableDatabase.rawQuery("SELECT id,kind,title,url,folder,time FROM entries WHERE kind=? ORDER BY time DESC", arrayOf(kind)).use { c ->
        buildList { while (c.moveToNext()) add(LibraryEntry(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getLong(5))) }
    }
    fun add(kind: String, title: String, url: String, folder: String = "", id: Long? = null, time: Long = System.currentTimeMillis()) {
        require(kind in listOf("history", "bookmark", "shortcut", "search"))
        val values = ContentValues().apply { put("kind", kind); put("title", title); put("url", url); put("folder", folder); put("time", time) }
        if (id != null) writableDatabase.update("entries", values, "id=?", arrayOf(id.toString()))
        else if (kind !in listOf("history", "search") || writableDatabase.update("entries", values, "kind=? AND url=?", arrayOf(kind, url)) == 0) writableDatabase.insert("entries", null, values)
    }
    fun folders(): List<String> = readableDatabase.rawQuery("SELECT name FROM folders ORDER BY name", null).use { c ->
        buildList { add(""); while (c.moveToNext()) add(c.getString(0)) }
    }
    fun folder(name: String) {
        if (name.isNotBlank()) writableDatabase.insertWithOnConflict("folders", null, ContentValues().apply { put("name", name.trim().take(100)) }, SQLiteDatabase.CONFLICT_IGNORE)
    }
    fun removeFolder(name: String) {
        writableDatabase.beginTransaction()
        try {
            writableDatabase.update("entries", ContentValues().apply { put("folder", "") }, "kind='bookmark' AND folder=?", arrayOf(name))
            writableDatabase.delete("folders", "name=?", arrayOf(name))
            writableDatabase.setTransactionSuccessful()
        } finally { writableDatabase.endTransaction() }
    }
    fun delete(id: Long) = writableDatabase.delete("entries", "id=?", arrayOf(id.toString()))
    fun clearHistory(since: Long) = writableDatabase.delete("entries", "kind IN ('history','search') AND time>=?", arrayOf(since.toString()))
    fun suggestions(): List<LibraryEntry> = readableDatabase.rawQuery(
        "SELECT id,kind,title,url,folder,time FROM entries WHERE kind IN ('bookmark','shortcut') OR id IN (SELECT id FROM entries WHERE kind='history' ORDER BY time DESC LIMIT 500) OR id IN (SELECT id FROM entries WHERE kind='search' ORDER BY time DESC LIMIT 100) ORDER BY time DESC", null
    ).use { c ->
        buildList { while (c.moveToNext()) add(LibraryEntry(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getLong(5))) }
    }
    fun restore(bookmarks: List<LibraryEntry>?, shortcuts: List<LibraryEntry>?, folders: List<String>?, history: List<LibraryEntry>? = null) {
        writableDatabase.beginTransaction()
        try {
            if (bookmarks != null) {
                writableDatabase.delete("entries", "kind='bookmark'", null)
                writableDatabase.delete("folders", null, null)
                folders.orEmpty().forEach { folder(it) }
            }
            if (shortcuts != null) writableDatabase.delete("entries", "kind='shortcut'", null)
            if (history != null) writableDatabase.delete("entries", "kind IN ('history','search')", null)
            (bookmarks.orEmpty() + shortcuts.orEmpty() + history.orEmpty()).forEach { add(it.kind, it.title, it.url, it.folder, time = it.time) }
            writableDatabase.setTransactionSuccessful()
        } finally { writableDatabase.endTransaction() }
    }
}
