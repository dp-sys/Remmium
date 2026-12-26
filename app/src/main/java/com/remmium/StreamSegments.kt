package com.remmium

import java.io.File
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withPermit
import java.io.FileOutputStream
import java.security.MessageDigest

data class ByteRange(val start: Long, val end: Long)
data class SegmentKey(val resource: MediaResource, val iv: ByteArray)
data class Segment(val id: String, val resource: MediaResource, val range: ByteRange? = null, val key: SegmentKey? = null, val group: String = "0")
data class SegmentPlan(val segments: List<Segment>, val live: Boolean, val extension: String, val interval: Long = 3000)

object StreamSegments {
    fun hash(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).take(12).joinToString("") { "%02x".format(it.toInt() and 255) }

    suspend fun collect(plan: () -> SegmentPlan, directory: File, control: TransferControl, name: String): List<File> {
        val parts = File(directory, name).apply { mkdirs() }
        val order = File(parts, "order")
        val seen = linkedMapOf<String, String>()
        if (order.exists()) order.readLines().forEach { line ->
            val id = line.substringBefore('\t')
            if (File(parts, id).exists()) seen[id] = line.substringAfter('\t', "0")
        }
        var extension = "mp4"
        while (true) {
            control.check()
            val current = plan()
            extension = current.extension
            if (!current.live) {
                val fingerprint = hash(current.segments.joinToString("|") { it.id })
                val validation = File(parts, "manifest")
                if (validation.exists() && validation.readText() != fingerprint) {
                    parts.listFiles()?.forEach { it.delete() }
                    seen.clear()
                }
                validation.writeText(fingerprint)
            }
            val pending = current.segments.map { segment -> hash(segment.id) to segment }.filter { it.first !in seen }
            for (batch in pending.chunked(control.threads)) {
                control.check()
                coroutineScope {
                    batch.map { (id, segment) ->
                        async(Dispatchers.IO) { control.segmentSlots.withPermit { download(segment, File(parts, id), control) } }
                    }.awaitAll()
                }
                for ((id, segment) in batch) if (id !in seen) {
                    seen[id] = segment.group
                    order.appendText("$id\t${segment.group}\n")
                }
                if (current.live && control.stopped()) break
            }
            if (!current.live || control.stopped()) break
            delay(current.interval.coerceIn(1000L, 15000L))
        }
        check(seen.isNotEmpty()) { "No media segments" }
        return seen.entries.groupBy { it.value }.values.mapIndexed { index, group ->
            val output = File(directory, "$name-$index.$extension")
            output.outputStream().use { out -> group.forEach { (id, _) ->
                control.check()
                if (extension == "vtt") {
                    val text = File(parts, id).readText()
                    val contents = if (output.length() > 0) text.substringAfter("\n\n", text) else text
                    out.write((contents.trimEnd() + "\n\n").toByteArray())
                } else File(parts, id).inputStream().use { it.copyTo(out) }
            } }
            output
        }
    }

    private fun download(segment: Segment, file: File, control: TransferControl) {
        if (file.exists()) return
        val temp = File(file.parentFile, file.name + ".tmp")
        val builder = MediaHttp.request(segment.resource.url, segment.resource.headers)
        segment.range?.let { builder.header("Range", "bytes=${it.start}-${it.end}").header("Accept-Encoding", "identity") }
        MediaHttp.client.newCall(builder.build()).execute().use { response ->
            if (response.code in listOf(401, 403, 410)) throw ExpiredLink()
            check(response.isSuccessful) { "Segment HTTP ${response.code}" }
            val range = segment.range
            if (range != null) check(response.code == 206 && response.header("Content-Range").orEmpty().startsWith("bytes ${range.start}-${range.end}/")) { "Server ignored segment byte range" }
            val body = response.body ?: error("Empty segment")
            temp.outputStream().use { output ->
                val key = segment.key
                if (key != null) {
                    val secret = control.key(key.resource)
                    val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(secret, "AES"), IvParameterSpec(key.iv))
                    val buffer = ByteArray(32768)
                    val input = body.byteStream()
                    while (true) {
                        control.check()
                        val read = input.read(buffer)
                        if (read < 0) break
                        cipher.update(buffer, 0, read)?.let { output.write(it) }
                        control.count(read)
                    }
                    output.write(cipher.doFinal())
                } else control.copy(body.byteStream(), output)
            }
        }
        check(temp.length() > 0 && temp.renameTo(file)) { "Cannot save segment" }
    }
}
