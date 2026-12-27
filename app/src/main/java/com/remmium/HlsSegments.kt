package com.remmium

import java.nio.ByteBuffer

object HlsSegments {
    suspend fun plan(input: MediaResource, requests: StreamRequests): SegmentPlan {
        val manifest = requests.manifest(input)
        val resource = manifest.resource
        val text = manifest.text
        require(text.trimStart().startsWith("#EXTM3U"))
        val segments = mutableListOf<Segment>()
        var sequence = 0L
        var discontinuity = 0
        var range: ByteRange? = null
        var previousEnd = 0L
        var key: MediaResource? = null
        var keyIv: ByteArray? = null
        var mapResource: MediaResource? = null
        var mapRange: ByteRange? = null
        var mapKey: SegmentKey? = null
        var lastMap = ""
        var interval = 3000L
        var extension = "ts"
        val live = !text.contains("#EXT-X-ENDLIST")
        for (line in text.lines().map { it.trim() }.filter { it.isNotBlank() }) {
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> sequence = line.substringAfter(':').toLong()
                line.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE:") -> discontinuity = line.substringAfter(':').toInt()
                line == "#EXT-X-DISCONTINUITY" -> discontinuity++
                line.startsWith("#EXT-X-TARGETDURATION:") -> interval = (line.substringAfter(':').toDoubleOrNull()?.times(500)?.toLong() ?: 3000)
                line.startsWith("#EXT-X-KEY:") -> {
                    val a = ManifestReader.attributes(line)
                    check(!ManifestReader.unsupportedKey(a)) { "DRM or SAMPLE-AES is not supported" }
                    key = if (a["METHOD"] == "AES-128") resource.forUrl(ManifestReader.resolve(resource.url, a.getValue("URI"))) else null
                    keyIv = a["IV"]?.removePrefix("0x")?.removePrefix("0X")?.padStart(32, '0')?.let { hex ->
                        require(hex.length == 32); ByteArray(16) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
                    }
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    val a = ManifestReader.attributes(line)
                    mapResource = resource.forUrl(ManifestReader.resolve(resource.url, a.getValue("URI")))
                    mapRange = a["BYTERANGE"]?.let { byteRange(it, 0) }
                    mapKey = key?.let { SegmentKey(it, keyIv ?: error("Encrypted initialization requires an explicit IV")) }
                    extension = "mp4"
                }
                line.startsWith("#EXT-X-BYTERANGE:") -> range = byteRange(line.substringAfter(':'), previousEnd)
                line.startsWith("#EXT-X-STREAM-INF:") -> error("Select a specific HLS variant")
                !line.startsWith('#') -> {
                    val media = resource.forUrl(ManifestReader.resolve(resource.url, line))
                    val init = mapResource
                    val mapId = "${init?.url}:${mapRange?.start}:${mapRange?.end}:$discontinuity"
                    if (init != null && lastMap != mapId) {
                        segments += Segment("init:$mapId", init, mapRange, mapKey, discontinuity.toString())
                        lastMap = mapId
                    }
                    val iv = keyIv ?: ByteBuffer.allocate(16).putLong(0).putLong(sequence).array()
                    val encryption = key?.let { SegmentKey(it, iv) }
                    segments += Segment("$discontinuity:$sequence:${media.url.substringBefore('?')}:${range?.start}", media, range, encryption, discontinuity.toString())
                    previousEnd = range?.end?.plus(1) ?: 0
                    range = null
                    if (extension == "ts") {
                        val path = media.url.substringBefore('?').lowercase()
                        if (path.endsWith(".aac")) extension = "aac"
                        else if (path.endsWith(".mp3")) extension = "mp3"
                        else if (path.endsWith(".vtt")) extension = "vtt"
                        else if (path.endsWith(".m4s") || path.endsWith(".mp4")) extension = "mp4"
                    }
                    sequence++
                }
            }
        }
        return SegmentPlan(segments, live, extension, interval)
    }
    private fun byteRange(value: String, defaultStart: Long): ByteRange {
        val size = value.substringBefore('@').toLong()
        val start = value.substringAfter('@', "").toLongOrNull() ?: defaultStart
        require(size > 0 && start >= 0 && start <= Long.MAX_VALUE - size)
        return ByteRange(start, start + size - 1)
    }
}
