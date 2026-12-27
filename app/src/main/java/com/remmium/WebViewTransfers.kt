package com.remmium

import android.util.Base64
import kotlinx.coroutines.*
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File

object WebViewTransfers {
    data class Reply(val url: String, val mime: String, val length: Long)
    private val bridges = mutableSetOf<WebViewDownloadBridge>()
    fun register(bridge: WebViewDownloadBridge) { bridges.add(bridge) }
    fun unregister(bridge: WebViewDownloadBridge) { bridges.remove(bridge) }

    private fun match(spec: TransferSpec) = bridges.mapNotNull { bridge -> bridge.match(spec)?.let { (frame, rank) -> Triple(bridge, frame, rank) } }.maxByOrNull { it.third }

    suspend fun contextResource(spec: TransferSpec, resource: MediaResource): MediaResource = withContext(Dispatchers.Main.immediate) {
        match(spec.copy(resource = resource))?.let { (bridge, frame, _) -> bridge.requestContext(frame, resource) } ?: resource
    }

    suspend fun download(control: TransferControl, resource: MediaResource, directory: File, output: File, media: Boolean) {
        output.outputStream().use { stream ->
            fetch(control, resource, media = media, onStart = { reply ->
                control.detectedMime = reply.mime
                control.preflight(directory, reply.length.takeIf { it >= 0 } ?: resource.size, 1)
                control.initial(0, reply.length)
            }) { bytes -> stream.write(bytes); control.count(bytes.size) }
        }
        control.finish()
    }

    suspend fun fetch(control: TransferControl, resource: MediaResource, range: ByteRange? = null, limit: Long = Long.MAX_VALUE,
        media: Boolean = true, onStart: (Reply) -> Unit = {}, write: (ByteArray) -> Unit): Reply {
        val spec = control.record.spec.copy(resource = resource)
        val url = resource.originalUrl.toHttpUrlOrNull() ?: throw InvalidMediaResponse("Invalid original URL.")
        if (unsupported(url.host)) throw InvalidMediaResponse("This media site is not supported.")
        val trace = TransferTrace(control.record.id, "WebView")
        val session = withContext(Dispatchers.Main.immediate) {
            match(spec)?.let { (bridge, frame, _) -> bridge.start(frame, spec, range) }
        } ?: throw InvalidMediaResponse("Open the source page and choose Refresh link from page to use the WebView fallback.")
        trace.webStart(url)
        try {
            val first = receive(session, control)
            if (first.optString("type") == "error") throw InvalidMediaResponse("WebView could not read the response (network or cross-origin restrictions).")
            if (first.optString("type") != "start") throw InvalidMediaResponse("Invalid WebView response.")
            val status = first.optInt("status")
            val final = first.optString("url").toHttpUrlOrNull()
            if (final != null) trace.response(status, final, null)
            if (status !in 200..299) {
                if (status == 0) throw InvalidMediaResponse("WebView could not read the cross-origin response.")
                if (first.optBoolean("region") && status in listOf(403, 451)) throw RegionRestricted(status, TransferResponse.reason(status))
                throw HttpTransferFailure(status, "${TransferResponse.reason(status)} (WebView)".trim())
            }
            if (final == null || unsupported(final.host)) throw InvalidMediaResponse("WebView media URL unavailable or unsupported.")
            val mime = first.optString("mime").take(150)
            if (media && TransferResponse.html(mime)) throw InvalidMediaResponse("WebView returned HTML instead of media.")
            val declared = first.optLong("total", -1).takeIf { it >= 0 } ?: -1
            val length = if (range != null) range.end - range.start + 1 else declared
            if (range != null && (status != 206 || !first.optString("range").startsWith("bytes ${range.start}-${range.end}/") || declared >= 0 && declared != length))
                throw InvalidMediaResponse("WebView did not return the requested byte range.")
            if (range == null && status == 206 && (length <= 0 || first.optString("range") != "bytes 0-${length - 1}/$length"))
                throw InvalidMediaResponse("WebView returned an incomplete HTTP 206 response.")
            if (length > limit) throw InvalidMediaResponse("WebView response is too large.")
            val reply = Reply(final.toString(), mime, length)
            onStart(reply)
            var offset = 0L
            val prefix = java.io.ByteArrayOutputStream(2048)
            while (true) {
                    val message = receive(session, control)
                    when (message.optString("type")) {
                        "chunk" -> {
                            val bytes = Base64.decode(message.optString("data"), Base64.DEFAULT)
                            if (bytes.isEmpty() || bytes.size > 32768 || message.optLong("offset", -1) != offset)
                                throw InvalidMediaResponse("Invalid WebView download chunk.")
                            if (bytes.size > limit - offset || length >= 0 && bytes.size > length - offset) throw InvalidMediaResponse("WebView response exceeded its length.")
                            if (media && prefix.size() < 2048) prefix.write(bytes, 0, minOf(bytes.size, 2048 - prefix.size()))
                            write(bytes)
                            withContext(Dispatchers.Main.immediate) { session.acknowledge(offset) }
                            offset += bytes.size
                        }
                        "complete" -> {
                            if (message.optLong("bytes", -1) != offset || length >= 0 && offset != length || media && offset == 0L)
                                throw InvalidMediaResponse("Incomplete WebView download.")
                            break
                        }
                        "error" -> throw InvalidMediaResponse("WebView streaming response unavailable or interrupted.")
                        else -> throw InvalidMediaResponse("Unexpected WebView download message.")
                    }
            }
            if (media && TransferResponse.htmlPrefix(prefix.toByteArray())) throw InvalidMediaResponse("WebView returned HTML instead of media.")
            return reply
        } finally {
            withContext(NonCancellable + Dispatchers.Main.immediate) { session.close() }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun receive(session: WebViewDownloadBridge.Session, control: TransferControl): org.json.JSONObject {
        try {
            return withTimeout(60_000) {
                var message: org.json.JSONObject? = null
                while (message == null) {
                    control.check()
                    DownloadNetwork.requireConnection(control.context)
                    message = select<org.json.JSONObject?> {
                        session.messages.onReceive { it }
                        onTimeout(500) { null }
                    }
                }
                message
            }
        } catch (_: TimeoutCancellationException) { throw InvalidMediaResponse("WebView download timed out.") }
    }
    private fun unsupported(host: String) = listOf("youtube.com", "youtu.be", "youtube-nocookie.com", "googlevideo.com").any { host == it || host.endsWith(".$it") }
}
