package com.remmium

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

data class TransferSpec(val name: String, val resource: MediaResource, val representation: String = "",
    val audio: MediaTrack? = null, val subtitle: MediaTrack? = null, val live: Boolean = false, val page: String = "", val mediaDownload: Boolean = false, val privateDownload: Boolean = false,
    val framePage: String = "", val frameId: String = "", val topPage: String = "", val privateSession: String = "") {
    val stream get() = resource.kind in listOf(MediaKind.HLS, MediaKind.DASH)
    fun json(): String = JSONObject().put("name", name).put("url", resource.url).put("kind", resource.kind.name)
        .put("headers", JSONObject(resource.headers)).put("size", resource.size).put("mime", resource.mime)
        .put("representation", representation).put("audio", track(audio)).put("subtitle", track(subtitle))
        .put("live", live).put("page", page).put("mediaDownload", mediaDownload).put("originalUrl", resource.originalUrl).put("privateDownload", privateDownload)
        .put("framePage", framePage).put("frameId", frameId).put("topPage", topPage).put("privateSession", privateSession).toString()

    companion object {
        private fun track(value: MediaTrack?) = value?.let { JSONObject().put("label", it.label).put("id", it.id).put("url", it.url).put("codec", it.codec).put("group", it.group).put("headers", JSONObject(it.headers)) }
        private fun readTrack(value: JSONObject?) = value?.let { json ->
            val h = json.optJSONObject("headers") ?: JSONObject()
            MediaTrack(json.optString("label"), json.optString("id"), json.optString("url"), json.optString("codec"), json.optString("group"), h.keys().asSequence().associateWith { h.getString(it) })
        }
        fun decode(text: String): TransferSpec {
            val j = JSONObject(text)
            val h = j.getJSONObject("headers")
            val headers = h.keys().asSequence().associateWith { h.getString(it) }
            val url = j.getString("url")
            val resource = MediaResource(url, MediaKind.valueOf(j.getString("kind")), headers, j.optLong("size", -1), j.optString("mime"), originalUrl = j.optString("originalUrl", url).ifBlank { url })
            return TransferSpec(j.getString("name"), resource, j.optString("representation"), readTrack(j.optJSONObject("audio")), readTrack(j.optJSONObject("subtitle")), j.optBoolean("live"), j.optString("page"), j.optBoolean("mediaDownload"), j.optBoolean("privateDownload", j.optString("page").isBlank() && resource.kind != MediaKind.BLOB), j.optString("framePage"), j.optString("frameId"), j.optString("topPage"), j.optString("privateSession"))
        }
        fun from(selection: MediaSelection, privateTab: Boolean = false): TransferSpec {
            val quality = selection.quality
            val stream = quality.resource.kind in listOf(MediaKind.HLS, MediaKind.DASH)
            val size = quality.size.takeIf { it > 0 } ?: if (stream) -1 else quality.resource.size
            return TransferSpec(selection.name, quality.resource.copy(size = size), quality.representation,
                selection.audio, selection.subtitle, selection.live, if (privateTab) "" else selection.sourcePage, true, privateTab,
                if (privateTab) "" else selection.player.page, selection.player.frame)
        }
    }
}

data class DownloadRecord(val id: Long, val spec: TransferSpec, val state: String, val done: Long, val total: Long,
    val validator: String, val result: List<String>, val reason: String)

class DownloadDb(context: Context) : SQLiteOpenHelper(context, ProfileStorage.name(context, "downloads.db"), null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE downloads (id INTEGER PRIMARY KEY AUTOINCREMENT, spec TEXT NOT NULL, state TEXT NOT NULL, done INTEGER DEFAULT 0, total INTEGER DEFAULT -1, validator TEXT DEFAULT '', result TEXT DEFAULT '[]', reason TEXT DEFAULT '')")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun insert(spec: TransferSpec, state: String = "queued"): Long = writableDatabase.insertOrThrow("downloads", null, ContentValues().apply {
        put("spec", spec.json()); put("state", state); put("total", if (spec.stream) -1L else spec.resource.size)
    })

    private fun read(cursor: Cursor) = DownloadRecord(cursor.getLong(0), TransferSpec.decode(cursor.getString(1)), cursor.getString(2), cursor.getLong(3), cursor.getLong(4), cursor.getString(5),
        JSONArray(cursor.getString(6)).let { a -> List(a.length()) { a.getString(it) } }, cursor.getString(7))

    fun all(): List<DownloadRecord> = readableDatabase.rawQuery("SELECT * FROM downloads ORDER BY id DESC", null).use { c ->
        buildList { while (c.moveToNext()) add(read(c)) }
    }
    fun get(id: Long): DownloadRecord? = readableDatabase.rawQuery("SELECT * FROM downloads WHERE id=?", arrayOf(id.toString())).use { c ->
        if (c.moveToFirst()) read(c) else null
    }
    fun stateOf(id: Long): String? = readableDatabase.rawQuery("SELECT state FROM downloads WHERE id=?", arrayOf(id.toString())).use { if (it.moveToFirst()) it.getString(0) else null }
    fun queued(): List<DownloadRecord> = all().filter { it.state == "queued" }.reversed()
    fun recover() {
        writableDatabase.execSQL("UPDATE downloads SET state='queued' WHERE state IN ('running','stopping')")
        writableDatabase.execSQL("UPDATE downloads SET state='failed', reason='Blob source page closed' WHERE state='receiving'")
        writableDatabase.execSQL("UPDATE downloads SET state='failed', reason='Previous request failed. Retry to see the HTTP response.' WHERE state='expired' AND reason='Link expired. Refresh from source page.'")
    }
    fun state(id: Long, state: String, reason: String = "") = update(id, ContentValues().apply { put("state", state); put("reason", reason) })
    fun pauseIfActive(id: Long, reason: String) = writableDatabase.update("downloads", ContentValues().apply { put("state", "paused"); put("reason", reason) },
        "id=? AND state IN ('running','stopping','queued','receiving')", arrayOf(id.toString())) == 1
    fun queueIfRetryable(id: Long) = writableDatabase.update("downloads", ContentValues().apply { put("state", "queued"); put("reason", "") }, "id=? AND state IN ('paused','failed','expired','canceled')", arrayOf(id.toString())) == 1
    fun claim(id: Long) = writableDatabase.update("downloads", ContentValues().apply { put("state", "running"); put("reason", "") }, "id=? AND state='queued'", arrayOf(id.toString())) == 1
    fun progress(id: Long, done: Long, total: Long) = update(id, ContentValues().apply { put("done", done); put("total", total) })
    fun validator(id: Long, value: String) = update(id, ContentValues().apply { put("validator", value) })
    fun complete(id: Long, uris: List<String>, reason: String) = update(id, ContentValues().apply {
        put("result", JSONArray(uris).toString()); put("state", "completed"); put("reason", reason)
    })
    fun completeTransfer(record: DownloadRecord, uris: List<String>, reason: String, size: Long): Boolean {
        if (record.spec.privateDownload) return writableDatabase.delete("downloads", "id=? AND state IN ('running','stopping')", arrayOf(record.id.toString())) == 1
        val sanitized = record.spec.copy(resource = record.spec.resource.copy(url = "about:blank", originalUrl = "about:blank", headers = emptyMap()), audio = null, subtitle = null, page = "", framePage = "", frameId = "", topPage = "")
        return writableDatabase.update("downloads", ContentValues().apply {
            put("result", JSONArray(uris).toString()); put("state", "completed"); put("reason", reason); put("spec", sanitized.json()); put("validator", "")
            put("done", size); put("total", size)
        }, "id=? AND state IN ('running','stopping')", arrayOf(record.id.toString())) == 1
    }
    fun replace(id: Long, spec: TransferSpec, state: String = "queued") = update(id, ContentValues().apply {
        if (get(id)?.spec?.resource?.originalUrl != spec.resource.originalUrl) put("validator", "")
        put("spec", spec.json()); put("state", state); put("reason", "")
    })
    fun rename(id: Long, spec: TransferSpec) = update(id, ContentValues().apply { put("spec", spec.json()) })
    fun delete(id: Long) = writableDatabase.delete("downloads", "id=?", arrayOf(id.toString()))
    fun closePrivateSessions(session: String? = null, except: String? = null) {
        val database = writableDatabase
        database.beginTransaction()
        try {
            all().filter { it.spec.privateDownload && (session == null || it.spec.privateSession == session) && it.spec.privateSession != except && it.spec.privateSession.isNotBlank() }.forEach { record ->
                update(record.id, ContentValues().apply { put("spec", record.spec.copy(privateSession = "").json()) })
            }
            database.setTransactionSuccessful()
        } finally { database.endTransaction() }
    }
    fun deletePrivateTerminal(id: Long): Boolean {
        val database = writableDatabase
        database.beginTransaction()
        try {
            val record = get(id)
            val deleted = record?.spec?.privateDownload == true && (record.state == "completed" || record.spec.privateSession.isBlank()) &&
                database.delete("downloads", "id=? AND state IN ('completed','paused','failed','expired','canceled')", arrayOf(id.toString())) == 1
            database.setTransactionSuccessful()
            return deleted
        } finally { database.endTransaction() }
    }
    private fun update(id: Long, values: ContentValues) = writableDatabase.update("downloads", values, "id=?", arrayOf(id.toString()))
}
