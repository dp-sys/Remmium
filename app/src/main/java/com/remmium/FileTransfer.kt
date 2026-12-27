package com.remmium

import kotlinx.coroutines.*
import okhttp3.Call
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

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
            control.preflight(directory, remote.size, 2)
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
        directory.listFiles()?.filter { it.name.startsWith("part-") || it.name == "output" }?.forEach {
            check(it.delete() || !it.exists()) { "Cannot remove partial download" }
        }
    }

    private suspend fun ranged(session: FileTransferSession, remote: Remote, directory: File, output: File, control: TransferControl, media: Boolean) = coroutineScope {
        val validator = "${remote.size}|${remote.validator}"
        val same = remote.validator.isNotBlank() && control.db.get(control.record.id)?.validator == validator
        if (!same) clearParts(directory)
        control.db.validator(control.record.id, validator)
        val count = minOf(control.threads.toLong(), (remote.size - 1) / 262144 + 1).toInt()
        val partSize = (remote.size - 1) / count + 1
        val parts = (0 until count).mapNotNull { index ->
            val start = index * partSize
            if (start >= remote.size) return@mapNotNull null
            val end = start + minOf(partSize, remote.size - start) - 1
            val file = File(directory, "part-${start}-${end}")
            if (file.length() > end - start + 1) check(file.delete())
            Triple(start, end, file)
        }
        val filenames = parts.map { it.third.name }.toSet()
        directory.listFiles()?.filter { it.name.startsWith("part-") && it.name !in filenames }?.forEach { check(it.delete()) }
        control.initial(parts.sumOf { it.third.length() }, remote.size)
        val first = AtomicReference<Exception?>()
        val pause = AtomicReference<Exception?>()
        val calls = ConcurrentHashMap.newKeySet<Call>()
        parts.map { (start, end, file) ->
            async(Dispatchers.IO) {
                if (file.length() == end - start + 1 || first.get() != null) return@async
                val from = start + file.length()
                val builder = session.request("range $start").header("Range", "bytes=$from-$end").header("Accept-Encoding", "identity")
                if (remote.validator.isNotBlank()) builder.header("If-Range", remote.validator)
                val call = session.client.newCall(builder.build())
                calls.add(call)
                try {
                    if (first.get() != null) return@async
                    call.execute().use { response ->
                        TransferResponse.verify(response, detectExpiry = false)
                        if (response.code != 206 || response.header("Content-Range") != "bytes $from-$end/${remote.size}") throw RangeUnavailable()
                        if (media) TransferResponse.validateMedia(response, from == 0L)
                        FileOutputStream(file, true).use { stream -> control.copy(response.body!!.byteStream(), stream) }
                    }
                    check(file.length() == end - start + 1) { "Incomplete byte range" }
                } catch (error: Exception) {
                    if (error is CancellationException || DownloadFolder.storageFull(error) || DownloadNetwork.disconnected(control.context, error))
                        pause.compareAndSet(null, error)
                    if (first.compareAndSet(null, error)) calls.forEach { it.cancel() }
                } finally { calls.remove(call) }
            }
        }.awaitAll()
        pause.get()?.let { throw it }
        first.get()?.let { throw it }
        output.outputStream().use { stream ->
            val buffer = ByteArray(65536)
            parts.forEach { (_, _, part) -> part.inputStream().use { input ->
                while (true) {
                    control.check()
                    val read = input.read(buffer)
                    if (read < 0) break
                    stream.write(buffer, 0, read)
                }
            } }
        }
        check(output.length() == remote.size) { "Incomplete range download" }
        if (media && output.inputStream().use { TransferResponse.htmlPrefix(it.readNBytesCompat(2048)) })
            throw InvalidMediaResponse("Server returned an HTML page instead of media.")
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
