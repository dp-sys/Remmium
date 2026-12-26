package com.remmium

import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaCodec
import java.io.File
import java.nio.ByteBuffer
import kotlinx.coroutines.CancellationException

object StreamMuxer {
    data class Result(val files: List<File>, val reason: String = "")
    private data class Track(val file: File, val index: Int, val format: MediaFormat, val first: Long)

    private fun tracks(files: List<File>, kind: String): List<Track> = files.mapNotNull { file ->
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            val index = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("$kind/")
            } ?: return@mapNotNull null
            val format = extractor.getTrackFormat(index)
            extractor.selectTrack(index)
            Track(file, index, format, extractor.sampleTime.coerceAtLeast(0))
        } finally { extractor.release() }
    }

    private fun compatible(first: MediaFormat, other: MediaFormat): Boolean {
        if (first.getString(MediaFormat.KEY_MIME) != other.getString(MediaFormat.KEY_MIME)) return false
        val keys = listOf(MediaFormat.KEY_WIDTH, MediaFormat.KEY_HEIGHT, MediaFormat.KEY_SAMPLE_RATE, MediaFormat.KEY_CHANNEL_COUNT)
        if (keys.any { key -> first.containsKey(key) != other.containsKey(key) || first.containsKey(key) && first.getInteger(key) != other.getInteger(key) }) return false
        return (0..2).all { index ->
            val key = "csd-$index"
            first.getByteBuffer(key)?.duplicate() == other.getByteBuffer(key)?.duplicate()
        }
    }

    fun mux(video: List<File>, audio: List<File>, directory: File, control: TransferControl): Result {
        val inputs = video + audio
        var muxer: MediaMuxer? = null
        var output: File? = null
        try {
            val videoTracks = tracks(video, "video")
            val audioTracks = tracks(audio.ifEmpty { video }, "audio")
            val groups = listOf(videoTracks, audioTracks).filter { it.isNotEmpty() }
            check(groups.isNotEmpty()) { "No compatible media tracks" }
            groups.forEach { group -> check(group.all { compatible(group.first().format, it.format) }) { "Track format changes across discontinuities" } }
            val formats = groups.map { it.first().format }
            val webm = formats.any { it.getString(MediaFormat.KEY_MIME) in listOf("video/x-vnd.on2.vp8", "video/x-vnd.on2.vp9", "audio/vorbis", "audio/opus") }
            output = File(directory, if (webm) "merged.webm" else "merged.mp4")
            muxer = MediaMuxer(output.absolutePath, if (webm) MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM else MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val mapped = groups.map { group -> group to muxer.addTrack(group.first().format) }
            muxer.start()
            val max = groups.flatten().maxOf { track ->
                if (track.format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) track.format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 2_097_152
            }.coerceIn(2_097_152, 32_000_000)
            val buffer = ByteBuffer.allocateDirect(max)
            val info = MediaCodec.BufferInfo()
            val firstByFile = groups.flatten().groupBy { it.file }.mapValues { (_, tracks) -> tracks.minOf { it.first } }
            for ((group, target) in mapped) {
                var nextBase = 0L
                var last = -1L
                for (track in group) {
                    control.check()
                    val extractor = MediaExtractor()
                    try {
                        extractor.setDataSource(track.file.absolutePath)
                        extractor.selectTrack(track.index)
                        var correction = 0L
                        var previousRaw = -1L
                        var delta = if (track.format.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) 20_000L else 33_333L
                        var count = 0
                        while (true) {
                            if (count++ % 100 == 0) control.check()
                            buffer.clear()
                            val size = extractor.readSampleData(buffer, 0)
                            if (size < 0) break
                            check(extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED == 0) { "DRM is not supported" }
                            val raw = (extractor.sampleTime - firstByFile.getValue(track.file)).coerceAtLeast(0)
                            if (previousRaw >= 0 && raw + 500_000 < previousRaw) correction = (last + delta - nextBase - raw).coerceAtLeast(correction)
                            if (previousRaw >= 0 && raw > previousRaw && raw - previousRaw < 500_000) delta = raw - previousRaw
                            val time = (nextBase + raw + correction).coerceAtLeast(last + 1)
                            info.set(0, size, time, extractor.sampleFlags and MediaCodec.BUFFER_FLAG_KEY_FRAME)
                            muxer.writeSampleData(target, buffer, info)
                            last = time
                            previousRaw = raw
                            extractor.advance()
                        }
                        nextBase = (last + delta).coerceAtLeast(nextBase)
                    } finally { extractor.release() }
                }
            }
            muxer.stop()
            return Result(listOf(output))
        } catch (error: CancellationException) {
            output?.delete()
            throw error
        } catch (error: Exception) {
            output?.delete()
            if (DownloadFolder.storageFull(error)) throw error
            if (error.message == "DRM is not supported") throw error
            val reason = if (error.message == "Track format changes across discontinuities") "Track format changes across discontinuities" else "Merge failed (${error.javaClass.simpleName})"
            return Result(inputs, "$reason; source files saved")
        } finally { runCatching { muxer?.release() } }
    }
}
