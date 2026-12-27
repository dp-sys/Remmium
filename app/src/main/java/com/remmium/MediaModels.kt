package com.remmium

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.concurrent.TimeUnit

enum class MediaKind { HLS, DASH, FILE, BLOB }

data class MediaResource(val url: String, val kind: MediaKind, val headers: Map<String, String> = emptyMap(), val size: Long = -1, val mime: String = "", val label: String = "", val originalUrl: String = url) {
    fun forUrl(target: String): MediaResource {
        val from = java.net.URI(originalUrl)
        val to = java.net.URI(target)
        require(to.scheme in listOf("http", "https") && to.host != null && to.userInfo == null)
        val same = FrameSource.origin(from.toString()) != null && FrameSource.origin(from.toString()) == FrameSource.origin(to.toString())
        return copy(url = target, originalUrl = target, headers = if (same) headers else headers.filterKeys { it.lowercase() in setOf("referer", "origin", "user-agent", "accept", "accept-language") })
    }
}

data class MediaTrack(val label: String, val id: String, val url: String = "", val codec: String = "", val group: String = "", val headers: Map<String, String> = emptyMap())

data class MediaQuality(val label: String, val resource: MediaResource, val codec: String = "", val bitrate: Long = 0,
    val size: Long = -1, val representation: String = "", val audioGroup: String = "", val subtitleGroup: String = "")

data class MediaCatalog(val qualities: List<MediaQuality>, val audio: List<MediaTrack> = emptyList(), val subtitles: List<MediaTrack> = emptyList(),
    val live: Boolean = false, val unsupported: String? = null)

data class PlayingMedia(val frame: String, val player: Int, val page: String, val src: String, val poster: String,
    val title: String, val duration: Double, val width: Int, val height: Int, val drm: Boolean, val blob: Boolean, val mse: Boolean,
    val blobSize: Long = -1, val blobMime: String = "")

data class MediaSelection(val name: String, val quality: MediaQuality, val audio: MediaTrack?, val subtitle: MediaTrack?, val live: Boolean, val player: PlayingMedia, val sourcePage: String = player.page)

object MediaHttp {
    private data class RequestOrigin(val host: String, val port: Int, val scheme: String)
    val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).addNetworkInterceptor { chain ->
        val request = chain.request()
        val origin = request.tag(RequestOrigin::class.java)
        val safe = request.newBuilder()
        if (origin != null && (origin.host != request.url.host || origin.scheme != request.url.scheme || origin.port != request.url.port)) {
            request.headers.names().filterNot { it.lowercase() in setOf("referer", "origin", "user-agent", "accept", "accept-language", "range", "if-range", "accept-encoding", "host", "connection") }.forEach { safe.removeHeader(it) }
            if (origin.scheme == "https" && !request.url.isHttps) safe.removeHeader("Referer")
        }
        request.tag(DownloadCookies::class.java)?.let { jar ->
            // Strip the inherited raw Cookie header, then send only cookies scoped to this URL.
            safe.removeHeader("Cookie")
            val cookie = jar.loadForRequest(request.url).joinToString("; ") { "${it.name}=${it.value}" }
            if (cookie.isNotBlank()) safe.header("Cookie", cookie)
        }
        chain.proceed(safe.build()).also { response ->
            request.tag(TransferTrace::class.java)?.response(response.code, request.url, response.header("Location"))
        }
    }.build()
    val transferClient = client.newBuilder().retryOnConnectionFailure(false).build()
    fun request(url: String, headers: Map<String, String>): Request.Builder {
        val builder = Request.Builder().url(url)
        val parsed = builder.build().url
        builder.tag(RequestOrigin::class.java, RequestOrigin(parsed.host, parsed.port, parsed.scheme))
        headers.forEach { (key, value) ->
            if (key.lowercase() !in setOf("host", "content-length", "connection", "range", "if-range", "if-match", "if-none-match", "if-modified-since", "if-unmodified-since", "accept-encoding")) runCatching { builder.header(key, value) }
        }
        return builder
    }
    fun classify(url: String, mime: String = ""): MediaKind? {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        val type = mime.lowercase()
        return when {
            path.endsWith(".m3u8") || "mpegurl" in type -> MediaKind.HLS
            path.endsWith(".mpd") || "dash+xml" in type -> MediaKind.DASH
            listOf(".ts", ".m4s", ".cmfv", ".cmfa", ".m4vseg").any { path.endsWith(it) } -> null
            listOf(".mp4", ".webm", ".m4a", ".mp3", ".aac", ".ogg", ".mov", ".flac").any { path.endsWith(it) } ||
                type.startsWith("video/") || type.startsWith("audio/") -> MediaKind.FILE
            else -> null
        }
    }
    fun manifest(resource: MediaResource): ManifestDocument {
        val original = resource.originalUrl.toHttpUrlOrNull() ?: throw InvalidMediaResponse("Invalid manifest URL.")
        val jar = DownloadCookies(original, resource.headers.entries.firstOrNull { it.key.equals("cookie", true) }?.value.orEmpty())
        val request = request(original.toString(), resource.headers).tag(DownloadCookies::class.java, jar).build()
        client.newBuilder().cookieJar(jar).build().newCall(request).execute().use { response ->
            TransferResponse.verify(response)
            TransferResponse.validateMedia(response, true)
            val body = response.body ?: error("Empty response")
            val source = body.source()
            check(!source.request(8_388_609)) { "Manifest is too large" }
            return ManifestDocument(resource.copy(url = response.request.url.toString()), source.readUtf8())
        }
    }
}
