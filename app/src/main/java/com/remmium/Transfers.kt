package com.remmium

import android.content.Context
import kotlinx.coroutines.*
import java.io.File

object Transfers {
    suspend fun run(context: Context, db: DownloadDb, record: DownloadRecord) {
        val control = TransferControl(context, db, record)
        val spec = record.spec
        val directory = DownloadStorage.folder(context, record.id)
        var attempt = 0
        while (true) {
            try {
                control.check()
                if (spec.resource.kind != MediaKind.BLOB) DownloadNetwork.requireConnection(context)
                if (spec.resource.kind == MediaKind.BLOB) control.preflight(directory, File(directory, "blob").length(), 0)
                else if (spec.resource.kind != MediaKind.FILE) control.preflight(directory, spec.resource.size, 3)
                val output = when (spec.resource.kind) {
                    MediaKind.FILE -> StreamMuxer.Result(listOf(FileTransfer.download(spec.resource, directory, control)))
                    MediaKind.BLOB -> StreamMuxer.Result(listOf(File(directory, "blob").also { check(it.isFile) { "Blob source page closed" } }))
                    else -> stream(spec, directory, control)
                }
                control.check()
                val published = mutableListOf<String>()
                try {
                    output.files.forEachIndexed { index, file ->
                        val extension = when (spec.resource.kind) {
                            MediaKind.FILE -> android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(control.detectedMime.substringBefore(';')).takeIf { control.detectedMime.startsWith("image/") }
                                ?: DownloadStorage.extension(spec.resource.copy(mime = control.detectedMime.ifBlank { spec.resource.mime })).takeUnless { it == "bin" } ?: spec.name.substringAfterLast('.', "bin").takeIf { it.matches(Regex("[a-zA-Z0-9]{1,8}")) } ?: "bin"
                            MediaKind.BLOB -> DownloadStorage.extension(spec.resource).takeUnless { it == "bin" } ?: "mp4"
                            else -> file.extension.ifBlank { "mp4" }
                        }
                        val suffix = if (index == 0) "" else "-${file.nameWithoutExtension}"
                        val name = DownloadStorage.name(spec.copy(name = spec.name + suffix), extension)
                        published += DownloadStorage.publish(context, file, name, control.destination, control::check)
                    }
                    check(control.state() in listOf("running", "stopping")) { "Transfer interrupted" }
                } catch (e: Exception) {
                    published.forEach { runCatching { DownloadStorage.delete(context, it) } }
                    throw e
                }
                control.finish()
                if (!db.completeTransfer(record, published, output.reason, output.files.sumOf { it.length() })) {
                    published.forEach { runCatching { DownloadStorage.delete(context, it) } }
                    return
                }
                directory.deleteRecursively()
                return
            } catch (e: ExpiredLink) {
                if (control.state() in listOf("running", "stopping")) db.state(record.id, "expired", "${e.message} · Link expired. Refresh from page.")
                return
            } catch (e: CancellationException) {
                if (control.state() in listOf("running", "stopping")) db.state(record.id, "queued")
                throw e
            } catch (e: Exception) {
                if (control.state() !in listOf("running", "stopping")) return
                if (DownloadFolder.storageFull(e)) {
                    Downloads.pauseWithNotice(record.id, if (e is SpaceUnavailable) e.message.orEmpty() else "Storage filled up. Free space and resume.")
                    return
                }
                if (spec.resource.kind != MediaKind.BLOB && DownloadNetwork.disconnected(context, e)) {
                    Downloads.pauseWithNotice(record.id, OfflineTransfer().message.orEmpty()); return
                }
                attempt++
                val permanentHttp = e is HttpTransferFailure && e.code in 400..499 && e.code !in listOf(408, 429)
                if (spec.resource.kind == MediaKind.FILE || permanentHttp || attempt >= 3) {
                    val reason = when {
                        e is HttpTransferFailure || e is InvalidMediaResponse -> e.message.orEmpty()
                        e.message?.contains("DRM") == true || e.message?.contains("SAMPLE-AES") == true -> "DRM or SAMPLE-AES is not supported"
                        e is java.net.SocketTimeoutException -> "Connection timed out"
                        e is java.net.UnknownHostException -> "Host could not be resolved"
                        e is java.net.ConnectException -> "Connection could not be established"
                        e is javax.net.ssl.SSLException -> "Secure connection failed"
                        e.message?.contains("space") == true -> "Insufficient free space"
                        else -> "Transfer failed (${e.javaClass.simpleName})"
                    }
                    db.state(record.id, "failed", reason); return
                }
                delay(1000L shl attempt)
            }
        }
    }

    private suspend fun stream(spec: TransferSpec, directory: File, control: TransferControl): StreamMuxer.Result = coroutineScope {
        control.initial(directory.walkTopDown().filter { it.isFile && it.name.length == 24 }.sumOf { it.length() }, -1)
        val resource = spec.resource
        val requests = control.streamRequests
        val video = async(Dispatchers.IO) {
            StreamSegments.collect({
                if (resource.kind == MediaKind.HLS) HlsSegments.plan(resource, requests) else DashSegments.plan(resource, spec.representation, "video", requests)
            }, directory, control, "video")
        }
        val audio = if (resource.kind == MediaKind.HLS && spec.audio?.url.isNullOrBlank() || resource.kind == MediaKind.DASH && spec.audio?.id == spec.representation) null
            else async(Dispatchers.IO) {
                if (resource.kind == MediaKind.HLS) StreamSegments.collect({ HlsSegments.plan(resource.forUrl(spec.audio!!.url).copy(headers = spec.audio.headers.ifEmpty { resource.forUrl(spec.audio.url).headers }), requests) }, directory, control, "audio")
                else if (DashSegments.plan(resource, spec.audio?.id.orEmpty(), "audio", requests).segments.isNotEmpty())
                    StreamSegments.collect({ DashSegments.plan(resource, spec.audio?.id.orEmpty(), "audio", requests) }, directory, control, "audio") else null
            }
        val subtitle = spec.subtitle?.let { track ->
            async(Dispatchers.IO) {
                if (resource.kind == MediaKind.HLS && track.url.isNotBlank())
                    StreamSegments.collect({ HlsSegments.plan(resource.forUrl(track.url).copy(headers = track.headers.ifEmpty { resource.forUrl(track.url).headers }), requests) }, directory, control, "subtitles")
                else if (resource.kind == MediaKind.DASH)
                    StreamSegments.collect({ DashSegments.plan(resource, track.id, "text", requests) }, directory, control, "subtitles") else null
            }
        }
        val videoFiles = video.await()
        val audioFiles = audio?.await().orEmpty()
        val subtitleFiles = subtitle?.await().orEmpty()
        val merged = StreamMuxer.mux(videoFiles, audioFiles, directory, control)
        merged.copy(files = merged.files + subtitleFiles)
    }
}
