package com.remmium

import com.remmium.ManifestReader.attr
import com.remmium.ManifestReader.children
import org.w3c.dom.Element
import java.time.Duration
import java.time.Instant
import kotlin.math.ceil

object DashSegments {
    private fun base(parent: String, node: Element) = node.children("BaseURL").firstOrNull()?.textContent?.trim()?.let { ManifestReader.resolve(parent, it) } ?: parent
    private fun seconds(value: String): Double = runCatching { Duration.parse(value).toMillis() / 1000.0 }.getOrDefault(0.0)
    private fun range(value: String): ByteRange? {
        if (value.isBlank()) return null
        val start = value.substringBefore('-').toLong()
        val end = value.substringAfter('-').toLong()
        require(start >= 0 && end >= start)
        return ByteRange(start, end)
    }
    private fun substitute(template: String, rep: Element, number: Long, time: Long): String {
        val escaped = template.replace("$$", "\u0001")
        return Regex("\\$(RepresentationID|Bandwidth|Number|Time)(%0(\\d+)d)?\\$").replace(escaped) {
            val value = when (it.groupValues[1]) {
                "RepresentationID" -> rep.attr("id")
                "Bandwidth" -> rep.attr("bandwidth")
                "Number" -> number.toString()
                else -> time.toString()
            }
            value.padStart(it.groupValues[3].toIntOrNull()?.coerceIn(0, 20) ?: 0, '0')
        }.replace("\u0001", "$")
    }

    suspend fun plan(input: MediaResource, representation: String, type: String, requests: StreamRequests): SegmentPlan {
        val manifest = requests.manifest(input)
        val resource = manifest.resource
        val root = ManifestReader.document(manifest.text)
        check(!ManifestReader.protectedDash(root)) { "DRM-protected DASH is not supported" }
        val live = root.attr("type") == "dynamic"
        val rootBase = base(resource.url, root)
        val output = mutableListOf<Segment>()
        var extension = "mp4"
        for ((periodIndex, period) in root.children("Period").withIndex()) {
            val periodBase = base(rootBase, period)
            val duration = seconds(period.attr("duration")).takeIf { it > 0 } ?: seconds(root.attr("mediaPresentationDuration"))
            val start = seconds(period.attr("start"))
            val sets = period.children("AdaptationSet")
            val candidates = sets.flatMap { set -> set.children("Representation").map { set to it } }.filter { (set, rep) ->
                val mime = rep.attr("mimeType").ifBlank { set.attr("mimeType") }
                val kind = set.attr("contentType").ifBlank { mime.substringBefore('/') }
                representation.isNotBlank() && rep.attr("id") == representation || representation.isBlank() && kind == type
            }
            val (set, rep) = candidates.firstOrNull() ?: continue
            val repBase = base(base(periodBase, set), rep)
            val mime = rep.attr("mimeType").ifBlank { set.attr("mimeType") }
            if ("webm" in mime) extension = "webm"
            if ("vtt" in mime) extension = "vtt"
            val group = period.attr("id").ifBlank { period.attr("start").ifBlank { periodIndex.toString() } }.let { StreamSegments.hash(it) }
            val prefix = "$group:${rep.attr("id")}"
            fun add(id: String, path: String, byteRange: ByteRange? = null) {
                output += Segment("$prefix:$id", resource.forUrl(ManifestReader.resolve(repBase, path)), byteRange, group = group)
            }
            val levels = listOf(rep, set, period)
            val list = levels.firstNotNullOfOrNull { it.children("SegmentList").firstOrNull() }
            val templates = levels.mapNotNull { it.children("SegmentTemplate").firstOrNull() }
            if (list != null) {
                list.children("Initialization").firstOrNull()?.let { add("init", it.attr("sourceURL"), range(it.attr("range"))) }
                list.children("SegmentURL").forEachIndexed { index, segment -> add("list:$index:${segment.attr("media")}", segment.attr("media"), range(segment.attr("mediaRange"))) }
            } else if (templates.isNotEmpty()) {
                fun attr(name: String) = templates.firstNotNullOfOrNull { it.attr(name).takeIf { s -> s.isNotBlank() } }.orEmpty()
                val timescale = attr("timescale").toLongOrNull() ?: 1L
                require(timescale > 0)
                val first = attr("startNumber").toLongOrNull() ?: 1L
                val offset = attr("presentationTimeOffset").toLongOrNull() ?: 0L
                val media = attr("media")
                require(media.isNotBlank())
                val init = attr("initialization")
                if (init.isNotBlank()) add("init", substitute(init, rep, first, 0))
                val timeline = templates.firstNotNullOfOrNull { it.children("SegmentTimeline").firstOrNull() }
                val liveEnd = if (live) runCatching { Duration.between(Instant.parse(root.attr("availabilityStartTime")), Instant.now()).toMillis() / 1000.0 - start }.getOrDefault(duration) else duration
                if (timeline != null) {
                    var number = first
                    var time = 0L
                    val entries = timeline.children("S")
                    for ((index, s) in entries.withIndex()) {
                        time = s.attr("t").toLongOrNull() ?: time
                        val step = s.attr("d").toLong()
                        require(step > 0)
                        val repeat = s.attr("r").toLongOrNull() ?: 0L
                        val bound = entries.getOrNull(index + 1)?.attr("t")?.toLongOrNull() ?: (liveEnd * timescale).toLong() + offset
                        val count = if (repeat < 0) (if (live) kotlin.math.floor((bound - time).toDouble() / step) else ceil((bound - time).toDouble() / step)).toLong().coerceAtLeast(0) else repeat + 1
                        require(count <= 100_000) { "DASH timeline too large" }
                        repeat(count.toInt()) {
                            add("time:$time", substitute(media, rep, number, time))
                            number++; time += step
                        }
                    }
                } else {
                    val step = attr("duration").toLongOrNull() ?: error("DASH segment duration missing")
                    require(step > 0)
                    val count = (if (live) kotlin.math.floor(liveEnd * timescale / step) else ceil(liveEnd * timescale / step)).toLong().coerceAtLeast(0)
                    val window = seconds(root.attr("timeShiftBufferDepth"))
                    val begin = if (live && window > 0) (count - ceil(window * timescale / step).toLong()).coerceAtLeast(0) else 0L
                    require(count - begin <= 100_000) { "DASH segment count too large" }
                    for (index in begin until count) add("number:${first + index}", substitute(media, rep, first + index, index * step + offset))
                }
            } else {
                val segmentBase = levels.firstNotNullOfOrNull { it.children("SegmentBase").firstOrNull() }
                val initialization = segmentBase?.children("Initialization")?.firstOrNull()
                val initRange = initialization?.attr("range")?.let { range(it) }
                val indexRange = segmentBase?.attr("indexRange")?.let { range(it) }
                val indexed = if (initRange != null && indexRange != null) try {
                    DashIndex.segments(resource.forUrl(repBase), indexRange, requests)
                } catch (e: HttpTransferFailure) { throw e }
                catch (e: InvalidMediaResponse) { if (e.message.orEmpty().startsWith("HTTP ")) throw e else emptyList() }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: OfflineTransfer) { throw e }
                catch (_: Exception) { emptyList() } else emptyList()
                if (indexed.isNotEmpty()) {
                    add("init", initialization?.attr("sourceURL").orEmpty(), initRange)
                    indexed.forEachIndexed { i, bytes -> add("sidx:$i:${bytes.start}", "", bytes) }
                } else {
                    if (initialization != null && initialization.attr("sourceURL").isNotBlank()) add("init", initialization.attr("sourceURL"), initRange)
                    add("base", "")
                }
            }
        }
        return SegmentPlan(output, live, extension, (seconds(root.attr("minimumUpdatePeriod")) * 1000).toLong().takeIf { it > 0 } ?: 3000)
    }
}
