package com.remmium

import kotlinx.coroutines.*
import java.io.File
import java.io.FileOutputStream

object FileTransfer {
    private data class Remote(val size: Long, val validator: String, val ranges: Boolean, val mime: String = "")

    private fun verify(response: okhttp3.Response) {
        if (response.code in listOf(401, 403, 410)) throw ExpiredLink()
        check(response.isSuccessful) { "HTTP ${response.code}" }
    }

    private fun inspect(resource: MediaResource): Remote {
        MediaHttp.client.newCall(MediaHttp.request(resource.url, resource.headers).header("Range", "bytes=0-0").header("Accept-Encoding", "identity").build()).execute().use { response ->
            if (response.code == 416 && response.header("Content-Range") == "bytes */0") return Remote(0, "", false)
            verify(response)
            val total = response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                ?: response.header("Content-Length")?.toLongOrNull() ?: -1
            val tag = response.header("ETag")?.takeUnless { it.startsWith("W/") } ?: response.header("Last-Modified").orEmpty()
            return Remote(total, tag, response.code == 206 && total > 0, response.header("Content-Type").orEmpty())
        }
    }

    suspend fun download(resource: MediaResource, directory: File, control: TransferControl): File = coroutineScope {
        val remote = inspect(resource)
        control.detectedMime = remote.mime
        control.preflight(directory, remote.size.takeIf { it >= 0 } ?: resource.size, if (remote.ranges) 2 else 1)
        val output = File(directory, "output")
        val validator = "${remote.size}|${remote.validator}"
        val same = remote.validator.isNotBlank() && control.db.get(control.record.id)?.validator == validator
        if (!same) directory.listFiles()?.filter { it.name.startsWith("part-") || it.name == "output" }?.forEach { it.delete() }
        control.db.validator(control.record.id, validator)
        if (!remote.ranges || remote.size <= 0) {
            control.initial(0, remote.size)
            single(resource, output, control)
        } else {
            val count = minOf(control.threads.toLong(), ((remote.size + 262143) / 262144).coerceAtLeast(1)).toInt()
            val partSize = (remote.size + count - 1) / count
            val parts = (0 until count).map { index ->
                val start = index * partSize
                val end = minOf(remote.size - 1, start + partSize - 1)
                val file = File(directory, "part-${start}-${end}")
                if (file.length() > end - start + 1) file.delete()
                Triple(start, end, file)
            }
            control.initial(parts.sumOf { it.third.length() }, remote.size)
            try {
                supervisorScope { parts.map { (start, end, file) ->
                    async(Dispatchers.IO) {
                        if (file.length() == end - start + 1) return@async
                        val from = start + file.length()
                        val builder = MediaHttp.request(resource.url, resource.headers).header("Range", "bytes=$from-$end").header("Accept-Encoding", "identity")
                        if (remote.validator.isNotBlank()) builder.header("If-Range", remote.validator)
                        MediaHttp.client.newCall(builder.build()).execute().use { response ->
                            if (response.code == 200 || response.code == 416) throw RangeUnavailable()
                            verify(response)
                            check(response.code == 206 && response.header("Content-Range") == "bytes $from-$end/${remote.size}") { "Unexpected byte range" }
                            FileOutputStream(file, true).use { stream -> control.copy(response.body!!.byteStream(), stream) }
                        }
                        check(file.length() == end - start + 1) { "Incomplete byte range" }
                    }
                }.awaitAll() }
                output.outputStream().use { stream -> parts.forEach { (_, _, part) -> part.inputStream().use { it.copyTo(stream) } } }
            } catch (error: RangeUnavailable) {
                control.initial(0, remote.size)
                single(resource, output, control)
            }
        }
        control.finish()
        output
    }

    private fun single(resource: MediaResource, file: File, control: TransferControl) {
        MediaHttp.client.newCall(MediaHttp.request(resource.url, resource.headers).build()).execute().use { response ->
            verify(response)
            file.outputStream().use { stream -> control.copy(response.body!!.byteStream(), stream) }
            check(response.body!!.contentLength() < 0 || response.body!!.contentLength() == file.length()) { "Incomplete download" }
        }
    }
}
