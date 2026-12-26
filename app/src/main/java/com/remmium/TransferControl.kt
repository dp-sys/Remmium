package com.remmium

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Semaphore

class ExpiredLink : Exception("Link expired; reopen source page")
class RangeUnavailable : Exception("Server does not accept byte ranges")

object SpeedLimit {
    private var updated = 0L
    private var available = 0.0
    private var previousLimit = 0
    @Synchronized fun take(bytes: Int, limit: Int): Int {
        if (limit <= 0) { previousLimit = 0; return bytes }
        val capacity = limit * 1024.0
        val now = SystemClock.elapsedRealtime()
        if (previousLimit != limit) { available = capacity / 10; updated = now; previousLimit = limit }
        available = (available + (now - updated) * capacity / 1000).coerceAtMost(capacity)
        updated = now
        val granted = minOf(bytes, available.toInt())
        available -= granted
        return granted
    }
}

class TransferControl(val context: Context, val db: DownloadDb, val record: DownloadRecord) {
    private val prefs = BrowserStore(context).prefs
    private val transferred = AtomicLong(0)
    var destination: android.net.Uri? = null
        private set
    private var spaceChecked = false
    private val last = AtomicLong(0)
    val threads get() = prefs.getInt("threads", 4).coerceIn(1, 16)
    val segmentSlots = Semaphore(threads)
    private val keys = ConcurrentHashMap<String, ByteArray>()
    @Volatile private var checkedAt = 0L
    @Volatile private var cachedState: String? = "running"
    var total: Long = -1
    var detectedMime = ""
    fun state() = db.stateOf(record.id)
    fun check() {
        val now = SystemClock.elapsedRealtime()
        if (now - checkedAt >= 100) { cachedState = state(); checkedAt = now }
        if (cachedState !in listOf("running", "stopping")) throw CancellationException("Transfer paused or canceled")
    }
    fun stopped() = state() == "stopping"

    fun initial(bytes: Long, totalBytes: Long) {
        transferred.set(bytes); total = totalBytes
        db.progress(record.id, bytes, total)
    }

    fun count(bytes: Int) {
        val value = transferred.addAndGet(bytes.toLong())
        val now = SystemClock.elapsedRealtime()
        val previous = last.get()
        if (now - previous > 600 && last.compareAndSet(previous, now)) {
            db.progress(record.id, value, total)
        }
        var remaining = bytes
        while (remaining > 0) {
            check()
            remaining -= SpeedLimit.take(remaining, prefs.getInt("speed", 0))
            if (remaining > 0) Thread.sleep(50)
        }
    }

    fun copy(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(32768)
        while (true) {
            check()
            val bytes = input.read(buffer)
            if (bytes < 0) break
            output.write(buffer, 0, bytes)
            count(bytes)
        }
    }

    fun finish() = db.progress(record.id, transferred.get(), total)
    fun preflight(directory: java.io.File, bytes: Long, workingCopies: Int) {
        if (spaceChecked) return
        destination = DownloadFolder.destination(context)
        DownloadFolder.preflight(context, directory, bytes, workingCopies, destination)
        spaceChecked = true
    }
    fun key(resource: MediaResource): ByteArray = keys.computeIfAbsent(resource.url) {
        MediaHttp.client.newCall(MediaHttp.request(resource.url, resource.headers).build()).execute().use { response ->
            if (response.code in listOf(401, 403, 410)) throw ExpiredLink()
            check(response.isSuccessful)
            val source = response.body!!.source()
            check(!source.request(17)) { "Invalid AES-128 key" }
            source.readByteArray().also { check(it.size == 16) }
        }
    }
}
