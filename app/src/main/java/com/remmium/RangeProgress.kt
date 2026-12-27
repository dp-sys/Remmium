package com.remmium

import android.util.AtomicFile
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile

internal class RangeProgress(private val directory: File, val size: Long, val ranges: List<Range>) {
    data class Range(val start: Long, val end: Long, var done: Long = 0) {
        val length get() = end - start + 1
        val legacyName get() = "part-$start-$end"
    }

    private val state = AtomicFile(File(directory, NAME))
    val output = File(directory, "output")
    val received get() = ranges.sumOf { it.done }

    @Synchronized fun checkpoint(range: Range, file: RandomAccessFile, done: Long) {
        if (done == range.done) return
        require(done in range.done..range.length)
        file.fd.sync()
        val previous = range.done
        range.done = done
        try { persist() } catch (error: Exception) { range.done = previous; throw error }
    }

    private fun persist() {
        val stream = state.startWrite()
        try {
            val data = DataOutputStream(stream)
            data.writeInt(1)
            data.writeLong(size)
            data.writeInt(ranges.size)
            ranges.forEach { range -> data.writeLong(range.start); data.writeLong(range.end); data.writeLong(range.done) }
            data.flush()
            state.finishWrite(stream)
        } catch (error: Exception) {
            state.failWrite(stream)
            throw error
        }
    }

    /** Keep old parts until their bytes and checkpoint have been safely written. */
    fun migrateLegacy(control: TransferControl) {
        val legacy = directory.listFiles().orEmpty().filter { it.name.startsWith("part-") }
        if (legacy.isEmpty()) return
        for (part in legacy) {
            val range = ranges.firstOrNull { it.legacyName == part.name }
            if (range != null && part.length() in (range.done + 1)..range.length) {
                RandomAccessFile(part, "r").use { source ->
                    RandomAccessFile(output, "rw").use { target ->
                        var done = range.done
                        source.seek(done)
                        target.seek(range.start + done)
                        val buffer = ByteArray(65536)
                        while (done < source.length()) {
                            control.check()
                            val n = source.read(buffer)
                            if (n < 0) break
                            target.write(buffer, 0, n)
                            done += n
                        }
                        check(done == source.length()) { "Incomplete legacy range migration" }
                        checkpoint(range, target, done)
                    }
                }
            }
            check(part.delete() || !part.exists()) { "Cannot remove old download part" }
        }
    }

    companion object {
        private const val NAME = "range-progress"
        fun delete(directory: File) = AtomicFile(File(directory, NAME)).delete()

        private fun layout(size: Long, count: Int): List<Range> {
            val partSize = (size - 1) / count + 1
            return (0 until count).mapNotNull { index ->
                val start = index * partSize
                if (start >= size) null else Range(start, start + minOf(partSize, size - start) - 1)
            }
        }

        fun open(directory: File, size: Long, threads: Int): RangeProgress {
            val checkpoint = AtomicFile(File(directory, NAME))
            val output = File(directory, "output")
            val saved = runCatching {
                DataInputStream(checkpoint.openRead()).use { data ->
                    require(data.readInt() == 1 && data.readLong() == size)
                    val ranges = List(data.readInt().also { require(it in 1..16) }) { Range(data.readLong(), data.readLong(), data.readLong()) }
                    require(output.isFile && output.length() <= size)
                    var start = 0L
                    ranges.forEach { range ->
                        require(range.start == start && range.end in start until size && range.done in 0..range.length)
                        require(range.done == 0L || range.start + range.done <= output.length())
                        start = range.end + 1
                    }
                    require(start == size)
                    ranges
                }
            }.getOrNull()
            if (saved != null) return RangeProgress(directory, size, saved)
            checkpoint.delete()
            check(output.delete() || !output.exists()) { "Cannot reset download output" }
            val maxParts = minOf(16L, (size - 1) / 262144 + 1).toInt()
            val legacy = directory.listFiles().orEmpty().filter { it.name.startsWith("part-") }.associateBy { it.name }
            val preferred = layout(size, minOf(threads, maxParts))
            fun reusable(layout: List<Range>) = layout.sumOf { range -> legacy[range.legacyName]?.length()?.takeIf { it <= range.length } ?: 0 }
            val ranges = (listOf(preferred) + (1..maxParts).map { layout(size, it) }).maxBy { reusable(it) }
            check(output.createNewFile())
            return RangeProgress(directory, size, ranges).also { it.persist() }
        }
    }
}
