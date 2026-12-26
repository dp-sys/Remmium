package com.remmium

import java.net.URI
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import java.io.ByteArrayInputStream

object ManifestReader {
    fun resolve(base: String, relative: String) = URI(base).resolve(relative).toString()

    fun attributes(line: String): Map<String, String> =
        Regex("([A-Z0-9-]+)=(\"[^\"]*\"|[^,]*)").findAll(line.substringAfter(':')).associate {
            it.groupValues[1] to it.groupValues[2].trim('"')
        }

    fun catalog(resource: MediaResource, duration: Double): MediaCatalog = when (resource.kind) {
        MediaKind.HLS -> hls(resource, MediaHttp.text(resource), duration)
        MediaKind.DASH -> dash(resource, MediaHttp.text(resource), duration)
        MediaKind.FILE, MediaKind.BLOB -> MediaCatalog(listOf(MediaQuality("Original", resource, resource.mime, size = resource.size)))
    }

    fun hls(resource: MediaResource, text: String, duration: Double): MediaCatalog {
        require(text.trimStart().startsWith("#EXTM3U")) { "Invalid HLS playlist" }
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.any { it.startsWith("#EXT-X-KEY:") && unsupportedKey(attributes(it)) ||
                    it.startsWith("#EXT-X-SESSION-KEY:") && unsupportedKey(attributes(it)) })
            return MediaCatalog(emptyList(), unsupported = "DRM or SAMPLE-AES is not supported")
        val audio = mutableListOf<MediaTrack>()
        val subs = mutableListOf<MediaTrack>()
        val qualities = mutableListOf<MediaQuality>()
        lines.forEachIndexed { index, line ->
            if (line.startsWith("#EXT-X-MEDIA:")) {
                val a = attributes(line)
                val track = MediaTrack(a["NAME"] ?: a["LANGUAGE"] ?: "Track", a["NAME"] ?: index.toString(),
                    a["URI"]?.let { resolve(resource.url, it) }.orEmpty(), group = a["GROUP-ID"].orEmpty())
                if (a["TYPE"] == "AUDIO") { if (a["DEFAULT"] == "YES") audio.add(0, track) else audio += track }
                if (a["TYPE"] == "SUBTITLES") subs += track
            }
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                val a = attributes(line)
                val url = lines.drop(index + 1).firstOrNull { !it.startsWith('#') } ?: return@forEachIndexed
                val bitrate = a["AVERAGE-BANDWIDTH"]?.toLongOrNull() ?: a["BANDWIDTH"]?.toLongOrNull() ?: 0
                val label = a["RESOLUTION"]?.substringAfter('x')?.plus("p") ?: if (bitrate > 0) "${bitrate / 1000} kbps" else "Variant ${qualities.size + 1}"
                qualities += MediaQuality(label, resource.forUrl(resolve(resource.url, url)), a["CODECS"].orEmpty(), bitrate,
                    estimated(bitrate, duration), audioGroup = a["AUDIO"].orEmpty(), subtitleGroup = a["SUBTITLES"].orEmpty())
            }
        }
        if (qualities.isEmpty()) {
            val live = lines.none { it == "#EXT-X-ENDLIST" }
            val size = lines.filter { it.startsWith("#EXT-X-BYTERANGE:") }.sumOf { it.substringAfter(':').substringBefore('@').toLongOrNull() ?: 0 }
            return MediaCatalog(listOf(MediaQuality("Original", resource, size = size.takeIf { it > 0 } ?: -1)), audio, subs, live)
        }
        val live = duration < 0
        return MediaCatalog(qualities, audio, subs, live)
    }

    fun unsupportedKey(a: Map<String, String>) = a["METHOD"] !in listOf("NONE", "AES-128") ||
        a["KEYFORMAT"]?.let { it != "identity" } == true

    fun document(text: String): Element {
        val factory = DocumentBuilderFactory.newInstance()
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false)
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        factory.isExpandEntityReferences = false
        return factory.newDocumentBuilder().parse(ByteArrayInputStream(text.toByteArray())).documentElement
    }

    fun Element.children(tag: String): List<Element> = (0 until childNodes.length).mapNotNull {
        (childNodes.item(it) as? Element)?.takeIf { node -> node.tagName.substringAfter(':') == tag }
    }
    fun Element.attr(name: String): String = getAttribute(name)

    fun dash(resource: MediaResource, text: String, duration: Double): MediaCatalog {
        val root = document(text)
        require(root.tagName.substringAfter(':') == "MPD") { "Invalid DASH manifest" }
        if (root.getElementsByTagName("ContentProtection").length > 0) return MediaCatalog(emptyList(), unsupported = "DRM-protected DASH is not supported")
        val video = mutableListOf<MediaQuality>()
        val audio = mutableListOf<MediaTrack>()
        val subs = mutableListOf<MediaTrack>()
        root.children("Period").forEach { period ->
            period.children("AdaptationSet").forEach { set ->
                set.children("Representation").forEach { rep ->
                    val id = rep.attr("id")
                    val mime = rep.attr("mimeType").ifBlank { set.attr("mimeType") }
                    val kind = set.attr("contentType").ifBlank { mime.substringBefore('/') }
                    val codec = rep.attr("codecs").ifBlank { set.attr("codecs") }
                    val rate = rep.attr("bandwidth").toLongOrNull() ?: 0
                    val lang = set.attr("lang").ifBlank { id }
                    if (kind == "audio") audio += MediaTrack("$lang · ${rate / 1000} kbps", id, codec = codec)
                    else if (kind in listOf("text", "subtitle", "application")) subs += MediaTrack(lang, id, codec = codec)
                    else {
                        val label = rep.attr("height").takeIf { it.isNotBlank() }?.plus("p") ?: "${rate / 1000} kbps"
                        video += MediaQuality(label, resource, codec, rate, estimated(rate, duration), id)
                    }
                }
            }
        }
        if (video.isEmpty() && audio.isNotEmpty()) audio.forEach { video += MediaQuality(it.label, resource, it.codec, representation = it.id) }
        return MediaCatalog(video.distinctBy { it.representation }, audio.distinctBy { it.id }, subs.distinctBy { it.id }, root.attr("type") == "dynamic")
    }

    private fun estimated(bitrate: Long, duration: Double) = if (bitrate > 0 && duration > 0) (bitrate * duration / 8).toLong() else -1
}
