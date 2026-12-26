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
    private data class Seen(val resource: MediaResource, val referer: String, val frame: String, val player: Int, val time: Long)
    private val seen = LinkedHashMap<String, Seen>()
    private val probes = mutableSetOf<String>()
    private val players = mutableMapOf<String, PlayingMedia>()
    private val replies = mutableMapOf<String, JavaScriptReplyProxy>()
    private val script = activity.assets.open("media.js").bufferedReader().use { it.readText() }
    private var fallback = false
    private var sheetOpen = false
    private var generation = 0
    var blobReceiver: ((String, JSONObject) -> Unit)? = null
    val enabled get() = activity.store.flag("media", true)
    val isPlaying get() = players.isNotEmpty()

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
        players.clear()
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
        val page = data.optString("page")
        if (!validHttp(page) || origin(page) != origin(sourceOrigin.toString())) return
        replies[frame] = reply
        when (data.optString("type")) {
            "resource" -> {
                val url = data.optString("url")
                val mime = data.optString("mime").take(150)
                val kind = MediaHttp.classify(url, mime) ?: return
                if (!validHttp(url) || ad(url) || youtube(url)) return
                val size = data.optLong("size", -1)
                if (kind == MediaKind.FILE && size in 1..262144) return
                remember(MediaResource(url, kind, size = size, mime = mime), page, frame, data.optInt("player"))
            }
            "playing", "select" -> {
                val src = data.optString("src")
                if (!validHttp(src) && !src.startsWith("blob:")) return
                val player = data.optInt("player")
                if (player <= 0 || src.length > 8192) return
                val media = PlayingMedia(frame, player, page, src, data.optString("poster").take(110_000),
                    data.optString("title").take(200), data.optDouble("duration", -1.0),
                    data.optInt("width"), data.optInt("height"), data.optBoolean("drm"), data.optBoolean("blob"), data.optBoolean("mse"))
                players[frame] = media
                activity.refreshMediaOverlay(tab)
                if (data.optString("type") == "select" && activity.current === tab) select(media)
            }
            "stopped" -> if (players[frame]?.player == data.optInt("player")) {
                players.remove(frame)
                activity.refreshMediaOverlay(tab)
            }
            "chunk", "complete", "blobError" -> blobReceiver?.invoke(frame, data)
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
        val range = headers.keys.any { it.equals("range", true) }
        if (!range && !accept.contains("video") && !accept.contains("audio") && !accept.contains("mpegurl")) return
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

    private fun remember(resource: MediaResource, referer: String, frame: String, player: Int) = synchronized(seen) {
        val previous = seen[resource.url]
        val combined = resource.copy(headers = previous?.resource?.headers.orEmpty() + resource.headers,
            size = resource.size.takeIf { it > 0 } ?: previous?.resource?.size ?: -1,
            mime = resource.mime.ifBlank { previous?.resource?.mime.orEmpty() })
        seen[resource.url] = Seen(combined, referer.ifBlank { previous?.referer.orEmpty() },
            frame.ifBlank { previous?.frame.orEmpty() }, player.takeIf { it > 0 } ?: previous?.player ?: 0, SystemClock.elapsedRealtime())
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
        val candidates = if (player.blob) listOf(MediaResource(player.src, MediaKind.BLOB))
        else if (direct != null) listOf(direct) + scoped.filter { it.kind != MediaKind.FILE || it.url == player.src }
        else scoped.filter { it.kind != MediaKind.FILE || it.size > 262144 || !it.url.contains(Regex("segment|chunk|frag", RegexOption.IGNORE_CASE)) }
        return candidates.distinctBy { it.url }.take(20).map { resource ->
            if (resource.kind == MediaKind.BLOB) resource else resource.copy(headers = headers(resource, player))
        }
    }

    private fun headers(resource: MediaResource, player: PlayingMedia): Map<String, String> {
        val headers = resource.headers.toMutableMap()
        fun add(name: String, value: String) {
            if (value.isNotBlank() && headers.keys.none { it.equals(name, true) }) headers[name] = value
        }
        add("Referer", player.page)
        add("Origin", Uri.parse(player.page).let { "${it.scheme}://${it.encodedAuthority}" })
        add("User-Agent", tab.web.settings.userAgentString)
        add("Cookie", tab.cookies(resource.url))
        return headers
    }

    fun selectLast() {
        players.values.lastOrNull()?.let { select(it) } ?: activity.notice("Play a video first")
    }

    fun select(player: PlayingMedia) {
        if (sheetOpen || !enabled) return
        if (player.drm || youtube(player.page) || youtube(player.src)) {
            activity.notice("DRM and YouTube downloading are not supported")
            return
        }
        val sources = candidates(player)
        if (sources.isEmpty()) {
            activity.notice(if (player.src.startsWith("blob:")) "MediaSource URL could not be mapped to downloadable media" else "No downloadable media detected")
            return
        }
        sheetOpen = true
        MediaSheet(activity, player, sources) { sheetOpen = false }.show { selection ->
            activity.downloadMedia(this, selection)
        }
    }

    fun requestBlob(player: PlayingMedia, id: String): Boolean {
        val reply = replies[player.frame] ?: return false
        reply.postMessage(JSONObject().put("type", "blob").put("url", player.src).put("id", id).toString())
        return true
    }
    fun destroy() { scope.cancel() }
}
