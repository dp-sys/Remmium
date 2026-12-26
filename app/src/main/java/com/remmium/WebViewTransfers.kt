package com.remmium

import android.util.Base64
import kotlinx.coroutines.*
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File

object WebViewTransfers {
    private val bridges = mutableSetOf<WebViewDownloadBridge>()
    fun register(bridge: WebViewDownloadBridge) { bridges.add(bridge) }
    fun unregister(bridge: WebViewDownloadBridge) { bridges.remove(bridge) }

    suspend fun download(control: TransferControl, resource: MediaResource, directory: File, output: File, media: Boolean) {
        val spec = control.record.spec
        val url = resource.originalUrl.toHttpUrlOrNull() ?: throw InvalidMediaResponse("Invalid original URL.")
        if (unsupported(url.host)) throw InvalidMediaResponse("This media site is not supported.")
        val trace = TransferTrace(control.record.id, "WebView")
        val session = withContext(Dispatchers.Main.immediate) {
            bridges.mapNotNull { bridge -> bridge.match(spec)?.let { (frame, rank) -> Triple(bridge, frame, rank) } }.maxByOrNull { it.third }
                ?.let { (bridge, frame, _) -> bridge.start(frame, spec) }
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
                throw HttpTransferFailure(status, "${TransferResponse.reason(status)} (WebView)".trim())
            }
            if (final == null || unsupported(final.host)) throw InvalidMediaResponse("WebView media URL unavailable or unsupported.")
            val mime = first.optString("mime").take(150)
            if (media && TransferResponse.html(mime)) throw InvalidMediaResponse("WebView returned HTML instead of media.")
            val length = first.optLong("total", -1).takeIf { it >= 0 } ?: -1
            if (status == 206 && (length <= 0 || first.optString("range") != "bytes 0-${length - 1}/$length"))
                throw InvalidMediaResponse("WebView returned an incomplete HTTP 206 response.")
            control.detectedMime = mime
            control.preflight(directory, length.takeIf { it >= 0 } ?: resource.size, 1)
            control.initial(0, length)
            var offset = 0L
            output.outputStream().use { stream ->
                while (true) {
                    val message = receive(session, control)
                    when (message.optString("type")) {
                        "chunk" -> {
                            val bytes = Base64.decode(message.optString("data"), Base64.DEFAULT)
                            if (bytes.isEmpty() || bytes.size > 32768 || message.optLong("offset", -1) != offset)
                                throw InvalidMediaResponse("Invalid WebView download chunk.")
                            if (length >= 0 && bytes.size > length - offset) throw InvalidMediaResponse("WebView response exceeded its length.")
                            stream.write(bytes); control.count(bytes.size)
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
            }
            if (media) {
                val prefix = output.inputStream().use { input -> ByteArray(2048).let { bytes -> bytes.copyOf(input.read(bytes).coerceAtLeast(0)) } }
                if (TransferResponse.htmlPrefix(prefix)) throw InvalidMediaResponse("WebView returned HTML instead of media.")
            }
            control.finish()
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
