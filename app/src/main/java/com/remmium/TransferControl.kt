package com.remmium

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicLong

class ExpiredLink : Exception("Link expired; reopen source page")
class RangeUnavailable : Exception("Server does not accept byte ranges")

object SpeedLimit {
    private var next = 0L
    @Synchronized fun delayFor(bytes: Int, limit: Int): Long {
        if (limit <= 0) { next = 0; return 0 }
        val now = SystemClock.elapsedRealtime()
        if (next < now) next = now
        next += bytes * 1000L / (limit * 1024)
        return (next - now).coerceAtLeast(0)
    }
}

class TransferControl(val context: Context, val db: DownloadDb, val record: DownloadRecord) {
    private val prefs = BrowserStore(context).prefs
    private val transferred = AtomicLong(0)
    private val last = AtomicLong(0)
    val threads get() = prefs.getInt("threads", 4).coerceIn(1, 16)
    var total: Long = -1
    fun state() = db.get(record.id)?.state
    fun check() {
        if (state() !in listOf("running", "stopping")) throw CancellationException("Transfer paused or canceled")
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
        if (now - previous > 600 && last.compareAndSet(previous, now)) db.progress(record.id, value, total)
        val delay = SpeedLimit.delayFor(bytes, prefs.getInt("speed", 0))
        if (delay > 0) Thread.sleep(delay)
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
}
