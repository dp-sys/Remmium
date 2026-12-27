package com.remmium

import kotlinx.coroutines.*
import okhttp3.Call
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

object FileTransfer {
    private data class Remote(val size: Long, val validator: String, val mime: String)

    private fun inspect(session: FileTransferSession, media: Boolean): Remote {
        session.client.newCall(session.request("range probe").header("Range", "bytes=0-0").header("Accept-Encoding", "identity").build()).execute().use { response ->
            if (response.code == 200 || response.code == 416) throw RangeUnavailable()
            TransferResponse.verify(response, detectExpiry = false)
            if (media) TransferResponse.validateMedia(response, true)
            val size = Regex("bytes 0-0/(\\d+)", RegexOption.IGNORE_CASE).matchEntire(response.header("Content-Range").orEmpty())?.groupValues?.get(1)?.toLongOrNull()
            if (response.code != 206 || size == null || size <= 0) throw RangeUnavailable()
            val tag = response.header("ETag")?.takeUnless { it.startsWith("W/") } ?: response.header("Last-Modified").orEmpty()
            return Remote(size, tag, response.header("Content-Type").orEmpty())
        }
    }

    suspend fun download(resource: MediaResource, directory: File, control: TransferControl): File {
        val media = control.record.spec.mediaDownload || MediaHttp.classify(resource.url, resource.mime) == MediaKind.FILE ||
            MediaHttp.classify(control.record.spec.name, resource.mime) == MediaKind.FILE || resource.mime.startsWith("image/")
        val output = File(directory, "output")
        DownloadNetwork.requireConnection(control.context)
        val initial = WebViewTransfers.contextResource(control.record.spec, resource)
        val session = FileTransferSession(control.record.spec.copy(resource = initial), control.record.id)
        try {
            val remote = inspect(session, media)
            control.detectedMime = remote.mime
            ranged(session, remote, directory, output, control, media)
        } catch (error: Exception) {
            if (error is CancellationException || error is RegionRestricted || DownloadFolder.storageFull(error)) throw error
            if (DownloadNetwork.disconnected(control.context, error)) throw OfflineTransfer()
            if (control.state() !in listOf("running", "stopping")) throw CancellationException("Transfer paused or canceled")
            // All Range workers have finished before stale partial files are removed.
            clearParts(directory)
            control.db.validator(control.record.id, "")
            control.initial(0, -1)
            // A failed token/parallel session must not be reused for the new single GET.
            val fresh = WebViewTransfers.contextResource(control.record.spec, resource)
            val freshSession = FileTransferSession(control.record.spec.copy(resource = fresh), control.record.id)
            try { single(freshSession, resource, directory, output, control, media) }
            catch (failure: HttpTransferFailure) {
                if (failure.code != 403 || failure is RegionRestricted) throw failure
                if (DownloadNetwork.disconnected(control.context, failure)) throw OfflineTransfer()
                output.delete()
                try { WebViewTransfers.download(control, fresh, directory, output, media) }
                catch (fallback: Exception) {
                    if (fallback is CancellationException || DownloadFolder.storageFull(fallback)) throw fallback
                    if (DownloadNetwork.disconnected(control.context, fallback)) throw OfflineTransfer()
                    if (fallback is HttpTransferFailure) throw fallback
                    throw InvalidMediaResponse("${failure.message}. ${if (fallback is InvalidMediaResponse) fallback.message else "WebView transfer failed"}")
                }
            }
        }
        control.finish()
        return output
    }

    private fun clearParts(directory: File) {
        RangeProgress.delete(directory)
        directory.listFiles()?.filter { it.name.startsWith("part-") || it.name == "output" }?.forEach {
            check(it.delete() || !it.exists()) { "Cannot remove partial download" }
        }
    }

    private suspend fun ranged(session: FileTransferSession, remote: Remote, directory: File, output: File, control: TransferControl, media: Boolean) = coroutineScope {
        val validator = "${remote.size}|${remote.validator}"
        val same = remote.validator.isNotBlank() && control.db.get(control.record.id)?.validator == validator
        if (!same) clearParts(directory)
        control.db.validator(control.record.id, validator)
        val progress = RangeProgress.open(directory, remote.size, control.threads)
        progress.migrateLegacy(control)
        control.preflight(directory, remote.size, 1, progress.received)
        control.initial(progress.received, remote.size)
        val first = AtomicReference<Exception?>()
        val pause = AtomicReference<Exception?>()
        val calls = ConcurrentHashMap.newKeySet<Call>()
        val slots = Semaphore(control.threads)
        progress.ranges.map { range ->
            async(Dispatchers.IO) {
                slots.withPermit {
                    if (range.done == range.length || first.get() != null) return@withPermit
                    val start = range.start
                    val end = range.end
                    val from = start + range.done
                    val builder = session.request("range $start").header("Range", "bytes=$from-$end").header("Accept-Encoding", "identity")
                    if (remote.validator.isNotBlank()) builder.header("If-Range", remote.validator)
                    val call = session.client.newCall(builder.build())
                    calls.add(call)
                    try {
                        if (first.get() != null) return@withPermit
                        call.execute().use { response ->
                            TransferResponse.verify(response, detectExpiry = false)
                            if (response.code != 206 || response.header("Content-Range") != "bytes $from-$end/${remote.size}") throw RangeUnavailable()
                            if (media) TransferResponse.validateMedia(response, from == 0L)
                            copyRange(response.body!!.byteStream(), progress, range, control)
                        }
                        check(range.done == range.length) { "Incomplete byte range" }
                    } catch (error: Exception) {
                        if (error is CancellationException || DownloadFolder.storageFull(error) || DownloadNetwork.disconnected(control.context, error))
                            pause.compareAndSet(null, error)
                        if (first.compareAndSet(null, error)) calls.forEach { it.cancel() }
                    } finally { calls.remove(call) }
                }
            }
        }.awaitAll()
        pause.get()?.let { throw it }
        first.get()?.let { throw it }
        check(progress.ranges.all { it.done == it.length } && output.length() == remote.size) { "Incomplete range download" }
        if (media && output.inputStream().use { TransferResponse.htmlPrefix(it.readNBytesCompat(2048)) })
            throw InvalidMediaResponse("Server returned an HTML page instead of media.")
    }

    private fun copyRange(input: java.io.InputStream, progress: RangeProgress, range: RangeProgress.Range, control: TransferControl) {
        RandomAccessFile(progress.output, "rw").use { file ->
            var done = range.done
            var complete = false
            file.seek(range.start + done)
            val buffer = ByteArray(32768)
            try {
                while (done < range.length) {
                    control.check()
                    val read = input.read(buffer, 0, minOf(buffer.size.toLong(), range.length - done).toInt())
                    if (read < 0) throw RangeUnavailable()
                    file.write(buffer, 0, read)
                    done += read
                    if (done < range.length && done - range.done >= 1_048_576) progress.checkpoint(range, file, done)
                    control.count(read)
                }
                if (input.read() != -1) throw RangeUnavailable()
                complete = true
            } finally {
                if (complete || done < range.length) progress.checkpoint(range, file, done)
            }
        }
    }

    private fun single(session: FileTransferSession, resource: MediaResource, directory: File, file: File, control: TransferControl, media: Boolean) {
        DownloadNetwork.requireConnection(control.context)
        session.client.newCall(session.request("single GET").build()).execute().use { response ->
            TransferResponse.verify(response)
            if (media) TransferResponse.validateMedia(response, true)
            val body = response.body ?: throw InvalidMediaResponse("Empty HTTP ${response.code} response.")
            val length = body.contentLength()
            if (response.code == 206 && (length <= 0 || response.header("Content-Range") != "bytes 0-${length - 1}/$length"))
                throw InvalidMediaResponse("HTTP 206: incomplete response to normal download.")
            control.detectedMime = response.header("Content-Type").orEmpty()
            control.preflight(directory, length.takeIf { it >= 0 } ?: resource.size, 1)
            control.initial(0, length)
            file.outputStream().use { stream -> control.copy(body.byteStream(), stream) }
            if (length >= 0 && length != file.length()) throw InvalidMediaResponse("HTTP ${response.code}: incomplete download (expected $length bytes, received ${file.length()}).")
            if (media && file.length() == 0L) throw InvalidMediaResponse("HTTP ${response.code}: empty media response.")
        }
    }

    private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
        val bytes = ByteArray(limit)
        var offset = 0
        while (offset < limit) {
            val read = read(bytes, offset, limit - offset)
            if (read <= 0) break
            offset += read
        }
        return bytes.copyOf(offset)
    }
}
