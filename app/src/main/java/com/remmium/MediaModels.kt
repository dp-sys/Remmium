package com.remmium

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

enum class MediaKind { HLS, DASH, FILE, BLOB }

data class MediaResource(val url: String, val kind: MediaKind, val headers: Map<String, String> = emptyMap(), val size: Long = -1, val mime: String = "")

data class MediaTrack(val label: String, val id: String, val url: String = "", val codec: String = "", val group: String = "")

data class MediaQuality(val label: String, val resource: MediaResource, val codec: String = "", val bitrate: Long = 0,
    val size: Long = -1, val representation: String = "", val audioGroup: String = "", val subtitleGroup: String = "")

data class MediaCatalog(val qualities: List<MediaQuality>, val audio: List<MediaTrack> = emptyList(), val subtitles: List<MediaTrack> = emptyList(),
    val live: Boolean = false, val unsupported: String? = null)

data class PlayingMedia(val frame: String, val player: Int, val page: String, val src: String, val poster: String,
    val title: String, val duration: Double, val width: Int, val height: Int, val drm: Boolean, val blob: Boolean, val mse: Boolean)

data class MediaSelection(val name: String, val quality: MediaQuality, val audio: MediaTrack?, val subtitle: MediaTrack?, val live: Boolean, val player: PlayingMedia)

object MediaHttp {
    val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    fun request(url: String, headers: Map<String, String>): Request.Builder {
        val builder = Request.Builder().url(url)
        headers.forEach { (key, value) ->
            if (key.lowercase() !in setOf("host", "content-length", "connection", "range", "accept-encoding")) runCatching { builder.header(key, value) }
        }
        return builder
    }
    fun classify(url: String, mime: String = ""): MediaKind? {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        val type = mime.lowercase()
        return when {
            path.endsWith(".m3u8") || "mpegurl" in type -> MediaKind.HLS
            path.endsWith(".mpd") || "dash+xml" in type -> MediaKind.DASH
            listOf(".ts", ".m4s", ".cmfv", ".cmfa").any { path.endsWith(it) } -> null
            listOf(".mp4", ".webm", ".m4a", ".mp3", ".aac", ".ogg", ".mov", ".flac").any { path.endsWith(it) } ||
                type.startsWith("video/") || type.startsWith("audio/") -> MediaKind.FILE
            else -> null
        }
    }
    fun text(resource: MediaResource): String {
        client.newCall(request(resource.url, resource.headers).build()).execute().use { response ->
            check(response.isSuccessful) { "HTTP ${response.code}" }
            val body = response.body ?: error("Empty response")
            val source = body.source()
            check(!source.request(8_388_609)) { "Manifest is too large" }
            return source.readUtf8()
        }
    }
}
