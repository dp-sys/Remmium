package com.remmium

import android.net.Uri
import android.os.SystemClock
import android.webkit.WebResourceRequest
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.*
import org.json.JSONObject

class MediaDetector(private val tab: BrowserTab) {
    private val activity = tab.activity
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private data class Seen(val resource: MediaResource, val referer: String, val frame: String, val player: Int, val time: Long, val explicit: Boolean)
    private val seen = LinkedHashMap<String, Seen>()
    private val probes = mutableSetOf<String>()
    private var latest: PlayingMedia? = null
    private var lastAlive = 0L
    private var fullscreen = false
    var overlayPosition = 1f
        private set
    private val replies = mutableMapOf<String, JavaScriptReplyProxy>()
    private val script = activity.assets.open("media.js").bufferedReader().use { it.readText() }
    private var fallback = false
    private var sheetOpen = false
    @Volatile private var generation = 0
    private data class BlobTransfer(val frame: String, val receive: (JSONObject) -> Unit, val abort: () -> Unit)
    private val blobTransfers = mutableMapOf<String, BlobTransfer>()
    val enabled get() = activity.store.flag("media", true)
    val hasPlayedVideo get() = latest != null && (fullscreen || SystemClock.elapsedRealtime() - lastAlive < 8000)

    init { scope.launch { while (isActive) { delay(1500); if (latest != null) activity.refreshMediaOverlay(tab) } } }

    fun install() {
        if (!enabled || !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
        WebViewCompat.addWebMessageListener(tab.web, "RemmiumMedia", setOf("*")) { _, message, origin, _, reply ->
            val raw = runCatching { message.data }.getOrNull() ?: return@addWebMessageListener
            if (raw.length > 160_000) return@addWebMessageListener
            val value = runCatching { JSONObject(raw) }.getOrNull() ?: return@addWebMessageListener
            receive(value, origin, reply)
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(tab.web, script, setOf("*"))
        } else fallback = true
    }

    fun pageStarted() {
        generation++
        abortBlobs()
        latest = null
        activity.refreshMediaOverlay(tab)
        replies.clear()
        synchronized(seen) { seen.clear(); probes.clear() }
    }

    fun pageFinished() {
        if (fallback && enabled) tab.web.evaluateJavascript(script, null)
    }

    private fun validHttp(url: String): Boolean = url.length <= 8192 && Uri.parse(url).let {
        it.scheme in listOf("http", "https") && !it.host.isNullOrBlank() && it.userInfo == null
    }
    private fun origin(url: String) = Uri.parse(url).let { "${it.scheme}://${it.host}:${if (it.port == -1) if (it.scheme == "https") 443 else 80 else it.port}" }
    private fun ad(url: String): Boolean {
        val host = Uri.parse(url).host.orEmpty().lowercase()
        return listOf("doubleclick.net", "googlesyndication.com", "googleadservices.com", "adnxs.com").any { host == it || host.endsWith(".$it") }
    }
    private fun youtube(url: String): Boolean {
        val host = Uri.parse(url).host.orEmpty().lowercase()
        return listOf("youtube.com", "youtu.be", "youtube-nocookie.com", "googlevideo.com").any { host == it || host.endsWith(".$it") }
    }

    private fun receive(data: JSONObject, sourceOrigin: Uri, reply: JavaScriptReplyProxy) {
        if (!enabled) return
        val frame = data.optString("frame").takeIf { it.matches(Regex("[a-z0-9]{1,30}")) } ?: return
        val page = FrameSource.page(data.optString("page"), sourceOrigin) ?: return
        replies[frame] = reply
        when (data.optString("type")) {
            "resource" -> {
                val url = data.optString("url")
                val mime = data.optString("mime").take(150)
                val kind = MediaHttp.classify(url, mime) ?: MediaKind.FILE.takeIf { data.optBoolean("explicit") } ?: return
                if (!validHttp(url) || ad(url) || youtube(url)) return
                val original = data.optString("original").takeIf { validHttp(it) && !youtube(it) && (sameSite(AdBlocker.host(it), AdBlocker.host(url)) || tab.requestHeaders(it).isNotEmpty()) } ?: url
                if (original != url) tab.origins.resource(url, original, page)
                val size = data.optLong("size", -1)
                if (kind == MediaKind.FILE && size in 1..262144) return
                remember(MediaResource(url, kind, size = size, mime = mime, label = data.optString("label").take(50)), page, frame, data.optInt("player"), data.optBoolean("explicit"))
            }
            "played", "updated", "select" -> {
                val src = data.optString("src")
                if (src.isNotEmpty() && !validHttp(src) && !src.startsWith("blob:")) return
                val player = data.optInt("player")
                if (player <= 0 || src.length > 8192) return
                val media = PlayingMedia(frame, player, page, src, data.optString("poster").take(110_000),
                    data.optString("title").take(200), data.optDouble("duration", -1.0).takeIf { it.isFinite() && it in -1.0..31_536_000.0 } ?: -1.0,
                    data.optInt("width").coerceIn(0, 16384), data.optInt("height").coerceIn(0, 16384), data.optBoolean("drm"), data.optBoolean("blob"), data.optBoolean("mse"),
                    data.optLong("blobSize", -1).coerceAtLeast(-1), data.optString("blobMime").take(150))
                if (data.optString("type") == "select") {
                    val known = latest
                    if (known?.frame == frame && known.player == player && known.src == src && activity.current === tab && SystemClock.elapsedRealtime() - tab.web.lastTouch in 0..1500)
                        select(media.copy(drm = media.drm || known.drm))
                } else if (data.optString("type") == "played") {
                    latest?.let { overlay(it, false) }
                    latest = media; lastAlive = SystemClock.elapsedRealtime()
                    overlay(media, !fullscreen)
                    activity.refreshMediaOverlay(tab)
                } else if (latest?.frame == frame && latest?.player == player) {
                    latest = media.copy(drm = media.drm || latest?.drm == true)
                    lastAlive = SystemClock.elapsedRealtime()
                    activity.refreshMediaOverlay(tab)
                }
            }
            "alive" -> if (latest?.frame == frame && latest?.player == data.optInt("player")) {
                lastAlive = SystemClock.elapsedRealtime()
                activity.refreshMediaOverlay(tab)
            }
            "position" -> if (!fullscreen && latest?.frame == frame && latest?.player == data.optInt("player") && activity.current === tab && SystemClock.elapsedRealtime() - tab.web.lastTouch in 0..1500) {
                val position = data.optDouble("position", -1.0)
                if (position.isFinite() && position in 0.0..1.0) moveOverlay(position.toFloat())
            }
            "stopped" -> if (latest?.frame == frame && latest?.player == data.optInt("player")) {
                latest = null
                activity.refreshMediaOverlay(tab)
            }
            "chunk", "complete", "blobError" -> blobTransfers[data.optString("id")]?.takeIf { it.frame == frame }?.receive?.invoke(data)
        }
    }

    fun sniff(request: WebResourceRequest) {
        if (!enabled) return
        val url = request.url.toString()
        if (!validHttp(url) || ad(url) || youtube(url) || request.method != "GET") return
        val headers = request.requestHeaders.filter { (key, value) -> key.length <= 100 && value.length <= 8192 }
        val referer = headers.entries.firstOrNull { it.key.equals("referer", true) }?.value.orEmpty()
        val kind = MediaHttp.classify(url)
        if (kind != null) {
            remember(MediaResource(url, kind, headers), referer, "", 0)
            return
        }
        val accept = headers.entries.firstOrNull { it.key.equals("accept", true) }?.value.orEmpty()
        val destination = headers.entries.firstOrNull { it.key.equals("sec-fetch-dest", true) }?.value.orEmpty()
        val range = headers.keys.any { it.equals("range", true) }
        if (!range && destination !in listOf("video", "audio") && !accept.contains("video") && !accept.contains("audio") && !accept.contains("mpegurl")) return
        val shouldProbe = synchronized(seen) { probes.size < 80 && probes.add(url) }
        if (!shouldProbe) return
        val epoch = generation
        scope.launch(Dispatchers.IO) {
            runCatching {
                MediaHttp.client.newCall(MediaHttp.request(url, headers).head().build()).execute().use { response ->
                    val mime = response.header("Content-Type").orEmpty()
                    val format = MediaHttp.classify(url, mime) ?: return@use
                    val size = response.header("Content-Length")?.toLongOrNull() ?: -1
                    if (response.isSuccessful && epoch == generation && (format != MediaKind.FILE || size !in 1..262144))
                        remember(MediaResource(url, format, headers, size, mime), referer, "", 0)
                }
            }
        }
    }

    private fun remember(resource: MediaResource, referer: String, frame: String, player: Int, explicit: Boolean = false) = synchronized(seen) {
        val previous = seen[resource.url]
        val combined = resource.copy(headers = if (resource.headers.isEmpty()) previous?.resource?.headers.orEmpty() else resource.headers,
            size = resource.size.takeIf { it > 0 } ?: previous?.resource?.size ?: -1,
            mime = resource.mime.ifBlank { previous?.resource?.mime.orEmpty() }, label = resource.label.ifBlank { previous?.resource?.label.orEmpty() })
        seen[resource.url] = Seen(combined, referer.ifBlank { previous?.referer.orEmpty() },
            frame.ifBlank { previous?.frame.orEmpty() }, player.takeIf { it > 0 } ?: previous?.player ?: 0, SystemClock.elapsedRealtime(), explicit || previous?.explicit == true)
        if (seen.size > 240) seen.remove(seen.keys.first())
    }

    private fun candidates(player: PlayingMedia): List<MediaResource> {
        val known = synchronized(seen) { seen.values.toList() }
        val direct = (MediaHttp.classify(player.src) ?: MediaKind.FILE.takeIf { validHttp(player.src) })?.let { type ->
            known.firstOrNull { it.resource.url == player.src }?.resource ?: MediaResource(player.src, type)
        }
        val scoped = known.filter { item ->
            item.resource.url == player.src || item.frame == player.frame && (item.player == player.player || item.player == 0) ||
                item.frame.isEmpty() && item.referer.isNotEmpty() && origin(item.referer) == origin(player.page)
        }.sortedByDescending { it.time }.map { it.resource }
        val candidates = if (player.blob) listOf(MediaResource(player.src, MediaKind.BLOB, size = player.blobSize, mime = player.blobMime))
        else if (direct != null) listOf(direct) + scoped.filter { it.kind != MediaKind.FILE || it.url == player.src } + known.filter { it.explicit && it.frame == player.frame && it.player == player.player }.map { it.resource }
        else scoped.filter { it.kind != MediaKind.FILE || it.size > 524288 && !it.url.contains(Regex("segment|chunk|frag|init[._/-]|[?&](?:range|part)=", RegexOption.IGNORE_CASE)) }
        return candidates.distinctBy { it.url }.take(20).map { prepare(it, player) }
    }

    fun prepare(candidate: MediaResource, player: PlayingMedia): MediaResource {
        if (candidate.kind == MediaKind.BLOB) return candidate
        val original = candidate.originalUrl.takeUnless { it == candidate.url } ?: tab.origins.source(candidate.url, player.page).url
        val scoped = if (original != candidate.originalUrl) candidate.forUrl(original).headers else candidate.headers
        val resource = candidate.copy(originalUrl = original, headers = scoped)
        return resource.copy(headers = headers(resource, player))
    }

    fun headers(resource: MediaResource, player: PlayingMedia): Map<String, String> {
        val known = tab.origins.source(resource.url, player.page)
        val original = resource.originalUrl
        val page = player.page.takeIf { validHttp(it) && it != resource.url && it != original } ?: known.page
        val source = DownloadOrigin(original, page)
        val captured = synchronized(seen) { seen[source.url]?.resource?.headers.orEmpty() }
        val headers = LinkedHashMap<String, String>()
        val scoped = if (resource.url != source.url) resource.forUrl(source.url).headers else resource.headers
        (scoped.entries + captured.entries).forEach { (name, value) -> headers[name.lowercase(java.util.Locale.ROOT)] = value }
        return tab.originalDownloadHeaders(source, headers, tab.web.settings.userAgentString)
    }
    fun sourcePage(resource: MediaResource, player: PlayingMedia) = if (resource.kind == MediaKind.FILE) tab.origins.source(resource.url, player.page).page else player.page

    fun selectLast() {
        if (!enabled) return
        val player = latest?.takeIf { hasPlayedVideo }
        if (player != null) { select(player, fallbackWhenEmpty = true); return }
        detectedMedia()
    }

    private fun detectedMedia() {
        // Manual Media action can recover network media even when an embedded frame cannot
        // send playback events. It never creates an automatic playback overlay.
        if (youtube(tab.url) || latest?.drm == true) { activity.notice("DRM and YouTube downloading are not supported"); return }
        val segment = Regex("segment|chunk|frag|init[._/-]|[?&](?:range|part)=", RegexOption.IGNORE_CASE)
        val detected = synchronized(seen) { seen.values.toList() }.filter {
            !youtube(it.referer) && !youtube(it.resource.url) && (it.resource.kind != MediaKind.FILE ||
                it.resource.size !in 1..262144 && !segment.containsMatchIn(it.resource.url) && MediaHttp.classify(it.resource.url, it.resource.mime) == MediaKind.FILE)
        }.sortedByDescending { it.time }.take(20)
        if (detected.isEmpty()) { activity.notice("Play a video first"); return }
        Ui.actionDialog(activity, "Detected media", detected.map { item ->
            val uri = Uri.parse(item.resource.url)
            val label = "${uri.lastPathSegment.orEmpty().ifBlank { item.resource.kind.name }.take(80)} · ${uri.host.orEmpty()}"
            label to {
                val page = item.referer.takeIf(::validHttp) ?: tab.url
                val fallback = PlayingMedia(item.frame, item.player, page, item.resource.url, "", tab.title, -1.0, 0, 0, false, false, false)
                select(fallback, item.resource)
            }
        }, "Cancel")
    }

    private fun overlay(player: PlayingMedia, show: Boolean) {
        runCatching { replies[player.frame]?.postMessage(JSONObject().put("type", "overlay").put("player", player.player).put("show", show).put("position", overlayPosition).toString()) }
    }
    fun moveOverlay(position: Float) { overlayPosition = position.coerceIn(0f, 1f) }
    fun fullscreen(value: Boolean) { fullscreen = value; latest?.let { overlay(it, !value) } }

    fun select(player: PlayingMedia, detected: MediaResource? = null, fallbackWhenEmpty: Boolean = false) {
        if (sheetOpen || !enabled) return
        if (player.drm || youtube(player.page) || youtube(player.src)) {
            activity.notice("DRM and YouTube downloading are not supported")
            return
        }
        val sources = if (detected == null) candidates(player) else listOf(prepare(detected, player))
        if (sources.isEmpty()) {
            if (fallbackWhenEmpty) { detectedMedia(); return }
            activity.notice(if (player.src.startsWith("blob:")) "MediaSource URL could not be mapped to downloadable media" else "No downloadable media detected")
            return
        }
        sheetOpen = true
        MediaSheet(activity, this, player, sources) { sheetOpen = false }.show { selection ->
            activity.downloadMedia(this, selection)
        }
    }

    fun requestBlob(player: PlayingMedia, id: String): Boolean {
        val reply = replies[player.frame] ?: return false
        reply.postMessage(JSONObject().put("type", "blob").put("url", player.src).put("id", id).toString())
        return true
    }
    fun registerBlob(frame: String, id: String, receive: (JSONObject) -> Unit, abort: () -> Unit) { blobTransfers[id] = BlobTransfer(frame, receive, abort) }
    fun endBlob(id: String) { blobTransfers.remove(id) }
    fun acknowledge(frame: String, id: String, offset: Long) {
        replies[frame]?.postMessage(JSONObject().put("type", "ack").put("id", id).put("offset", offset).toString())
    }
    private fun abortBlobs() { val values = blobTransfers.values.toList(); blobTransfers.clear(); values.forEach { it.abort() } }
    fun destroy() { abortBlobs(); scope.cancel() }
}
