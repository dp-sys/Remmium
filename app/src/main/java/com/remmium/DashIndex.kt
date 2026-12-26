package com.remmium

import java.nio.ByteBuffer
import java.nio.ByteOrder

object DashIndex {
    // ISO BMFF sidx stores referenced subsegments relative to the end of the box.
    fun segments(resource: MediaResource, index: ByteRange, depth: Int = 0): List<ByteRange> {
        require(depth < 4 && index.end - index.start < 4_194_304)
        val bytes = MediaHttp.client.newCall(MediaHttp.request(resource.url, resource.headers)
            .header("Range", "bytes=${index.start}-${index.end}").header("Accept-Encoding", "identity").build()).execute().use { response ->
            if (response.code in listOf(401, 403, 410)) throw ExpiredLink()
            check(response.code == 206 && response.header("Content-Range").orEmpty().startsWith("bytes ${index.start}-${index.end}/"))
            val source = response.body!!.source()
            check(!source.request(4_194_305))
            source.readByteArray()
        }
        val data = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        while (data.remaining() >= 8) {
            val start = data.position()
            var size = data.int.toLong() and 0xffffffffL
            val type = data.int
            if (size == 1L) size = data.long
            if (size == 0L) size = bytes.size.toLong() - start
            require(size >= data.position() - start && size <= bytes.size - start)
            val end = start + size.toInt()
            if (type != 0x73696478) { data.position(end); continue }
            val version = data.int ushr 24
            data.int // reference_ID
            data.int // timescale
            val offset = when (version) {
                0 -> { data.int; data.int.toLong() and 0xffffffffL }
                1 -> { data.long; data.long }
                else -> error("Unsupported sidx version")
            }
            require(offset >= 0)
            data.short
            val count = data.short.toInt() and 0xffff
            require(data.position() + count.toLong() * 12 <= end)
            var position = Math.addExact(index.start + end, offset)
            val result = mutableListOf<ByteRange>()
            repeat(count) {
                val ref = data.int
                val length = ref.toLong() and 0x7fffffffL
                require(length > 0)
                val last = Math.addExact(position, length - 1)
                val range = ByteRange(position, last)
                data.int; data.int
                if (ref ushr 31 == 1) result.addAll(segments(resource, range, depth + 1)) else result.add(range)
                position = Math.addExact(last, 1)
            }
            return result
        }
        error("No sidx box")
    }
}
