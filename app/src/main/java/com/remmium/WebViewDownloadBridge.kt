package com.remmium

import android.net.Uri
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.channels.Channel
import org.json.JSONObject
import java.util.UUID

/** A frame can stream a confirmed download using its own WebView network context. */
class WebViewDownloadBridge(private val tab: BrowserTab) {
    data class Frame(val id: String, val page: String, val origin: String, val reply: JavaScriptReplyProxy)
    class Session(val id: String, val frame: Frame, val messages: Channel<JSONObject>, private val bridge: WebViewDownloadBridge) {
        fun acknowledge(offset: Long) = bridge.post(frame, JSONObject().put("type", "ack").put("id", id).put("offset", offset))
        fun close() = bridge.close(id)
    }
    private val frames = linkedMapOf<String, Frame>()
    private val sessions = mutableMapOf<String, Session>()
    private var fallback = false
    private val script by lazy { tab.activity.assets.open("download.js").bufferedReader().use { it.readText() } }

    fun install() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
        WebViewTransfers.register(this)
        WebViewCompat.addWebMessageListener(tab.web, "RemmiumDownload", setOf("*")) { _, message, origin, _, reply ->
            val raw = runCatching { message.data }.getOrNull() ?: return@addWebMessageListener
            if (raw.length > 100_000) return@addWebMessageListener
            val data = runCatching { JSONObject(raw) }.getOrNull() ?: return@addWebMessageListener
            val id = data.optString("frame").takeIf { it.matches(Regex("[a-z0-9]{1,30}")) } ?: return@addWebMessageListener
            val page = FrameSource.page(data.optString("page"), origin) ?: return@addWebMessageListener
            val actual = FrameSource.origin(page) ?: return@addWebMessageListener
            when (data.optString("type")) {
                "ready" -> {
                    frames[id] = Frame(id, page, actual, reply)
                    if (frames.size > 120) forget(frames.keys.first())
                }
                "link" -> {
                    val link = data.optString("url")
                    if (FrameSource.origin(link) != null && android.os.SystemClock.elapsedRealtime() - tab.web.lastTouch in 0..2500)
                        tab.origins.hint(link, page)
                }
                "gone" -> forget(id)
                "start", "chunk", "complete", "error" -> {
                    val session = sessions[data.optString("id")] ?: return@addWebMessageListener
                    if (session.frame.id != id || session.frame.origin != actual) return@addWebMessageListener
                    if (!session.messages.trySend(data).isSuccess) {
                        session.messages.close(InvalidMediaResponse("WebView sent unexpected download data."))
                        close(session.id)
                    }
                }
            }
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) WebViewCompat.addDocumentStartJavaScript(tab.web, script, setOf("*"))
        else fallback = true
    }

    fun pageStarted() { frames.keys.toList().forEach { forget(it) } }
    fun pageFinished() {
        if (fallback) tab.web.evaluateJavascript(script, null)
        else tab.web.evaluateJavascript("if(window.__remmiumDownloadReady)window.__remmiumDownloadReady();", null)
    }
    fun destroy() { pageStarted(); WebViewTransfers.unregister(this) }

    fun match(spec: TransferSpec): Pair<Frame, Int>? {
        if (tab.privateTab != spec.privateDownload || tab.activity.isDestroyed || tab.activity.privacy.restrictedMode && tab.privateTab) return null
        val referrer = spec.resource.headers.entries.firstOrNull { it.key.equals("referer", true) }?.value.orEmpty()
        val page = spec.framePage.ifBlank { spec.page.ifBlank { referrer } }
        val source = FrameSource.origin(page)
        val frameOrigin = FrameSource.origin(spec.framePage)
        val original = FrameSource.origin(spec.resource.originalUrl)
        return frames.values.mapNotNull { frame ->
            val rank = when {
                spec.frameId.isNotBlank() && frame.id == spec.frameId && (frameOrigin == null || frame.origin == frameOrigin) -> 100
                page.isNotBlank() && frame.page.substringBefore('#') == page.substringBefore('#') -> 50
                referrer.isNotBlank() && frame.page.substringBefore('#') == referrer.substringBefore('#') -> 40
                source != null && frame.origin == source -> 20
                FrameSource.origin(referrer) == frame.origin -> 15
                original != null && (source == null || source == original) && frame.origin == original -> 10
                else -> return@mapNotNull null
            }
            frame to (rank + (if (spec.topPage.isNotBlank() && tab.url == spec.topPage) 3 else 0) + if (tab.activity.current === tab) 1 else 0)
        }.maxByOrNull { it.second }
    }

    fun requestContext(frame: Frame, resource: MediaResource): MediaResource {
        val target = resource.originalUrl
        return resource.copy(headers = tab.originalDownloadHeaders(DownloadOrigin(target, frame.page), resource.headers, tab.web.settings.userAgentString))
    }

    fun start(frame: Frame, spec: TransferSpec, range: ByteRange? = null): Session {
        val id = UUID.randomUUID().toString()
        val session = Session(id, frame, Channel(2), this)
        sessions[id] = session
        val headers = spec.resource.headers
        val referrer = headers.entries.firstOrNull { it.key.equals("referer", true) }?.value.orEmpty().ifBlank { frame.page }
        val allowed = headers.filterKeys { it.lowercase() in setOf("accept", "accept-language", "authorization") }
        val command = JSONObject().put("type", "start").put("id", id).put("url", spec.resource.originalUrl).put("referrer", referrer).put("headers", JSONObject(allowed))
        range?.let { command.put("range", "bytes=${it.start}-${it.end}") }
        try { post(frame, command) }
        catch (e: Exception) { close(id); throw e }
        return session
    }

    private fun post(frame: Frame, value: JSONObject) { frame.reply.postMessage(value.toString()) }
    private fun close(id: String) {
        val session = sessions.remove(id) ?: return
        runCatching { post(session.frame, JSONObject().put("type", "cancel").put("id", id)) }
        session.messages.close()
    }
    private fun forget(id: String) {
        frames.remove(id)
        sessions.values.filter { it.frame.id == id }.toList().forEach { session ->
            session.messages.close(InvalidMediaResponse("WebView source page closed. Refresh link from page."))
            close(session.id)
        }
    }
}
