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

    suspend fun collect(plan: suspend () -> SegmentPlan, directory: File, control: TransferControl, name: String): List<File> {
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

    private suspend fun download(segment: Segment, file: File, control: TransferControl) {
        if (file.exists()) return
        val temp = File(file.parentFile, file.name + ".tmp")
        val cipher = segment.key?.let { key ->
            Cipher.getInstance("AES/CBC/PKCS5Padding").apply {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(control.key(key.resource), "AES"), IvParameterSpec(key.iv))
            }
        }
        temp.outputStream().use { output ->
            control.streamRequests.copy(segment.resource, segment.range) { bytes, count ->
                if (cipher == null) output.write(bytes, 0, count)
                else cipher.update(bytes, 0, count)?.let { output.write(it) }
                control.count(count)
            }
            if (cipher != null) output.write(cipher.doFinal())
        }
        check(temp.length() > 0 && temp.renameTo(file)) { "Cannot save segment" }
    }
}
