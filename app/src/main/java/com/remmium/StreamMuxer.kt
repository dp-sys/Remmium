package com.remmium

import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaCodec
import java.io.File
import java.nio.ByteBuffer

object StreamMuxer {
    data class Result(val files: List<File>, val reason: String = "")

    fun mux(video: File, audio: File?, directory: File): Result {
        val inputs = listOfNotNull(video, audio)
        val extractors = mutableListOf<MediaExtractor>()
        var muxer: MediaMuxer? = null
        var output: File? = null
        try {
            inputs.forEach { file -> extractors += MediaExtractor().apply { setDataSource(file.absolutePath) } }
            val tracks = extractors.flatMapIndexed { input, ex ->
                (0 until ex.trackCount).mapNotNull { index ->
                    val format = ex.getTrackFormat(index)
                    val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("video/") && input == 0 || mime.startsWith("audio/") && (audio == null || input == 1))
                        Triple(ex, index, format) else null
                }
            }
            check(tracks.isNotEmpty()) { "No compatible audio or video tracks found" }
            val webm = tracks.any { (_, _, f) -> f.getString(MediaFormat.KEY_MIME) in listOf("video/x-vnd.on2.vp8", "video/x-vnd.on2.vp9", "audio/vorbis", "audio/opus") }
            output = File(directory, if (webm) "merged.webm" else "merged.mp4")
            muxer = MediaMuxer(output.absolutePath, if (webm) MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM else MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val mapped = tracks.map { (ex, index, format) -> Triple(ex, index, muxer.addTrack(format)) }
            muxer.start()
            val max = tracks.maxOf { (_, _, format) -> if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 2_097_152 }.coerceIn(2_097_152, 32_000_000)
            val buffer = ByteBuffer.allocateDirect(max)
            val info = MediaCodec.BufferInfo()
            for ((extractor, index, target) in mapped) {
                extractor.selectTrack(index)
                extractor.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                var last = -1L
                var offset = 0L
                var previousRaw = -1L
                while (true) {
                    buffer.clear()
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) break
                    val raw = extractor.sampleTime.coerceAtLeast(0)
                    if (previousRaw >= 0 && raw + 500_000 < previousRaw) offset = (last + 1 - raw).coerceAtLeast(offset)
                    val time = (raw + offset).coerceAtLeast(last + 1)
                    info.set(0, size, time, extractor.sampleFlags and MediaCodec.BUFFER_FLAG_KEY_FRAME)
                    muxer.writeSampleData(target, buffer, info)
                    last = time; previousRaw = raw
                    extractor.advance()
                }
                extractor.unselectTrack(index)
            }
            muxer.stop()
            return Result(listOf(output))
        } catch (e: Exception) {
            output?.delete()
            return Result(inputs, "Merge failed (${e.javaClass.simpleName}); source files saved")
        } finally {
            runCatching { muxer?.release() }
            extractors.forEach { runCatching { it.release() } }
        }
    }
}
