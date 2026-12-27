package com.remmium

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.ByteArrayOutputStream

data class ManifestDocument(val resource: MediaResource, val text: String)

/** Use the confirmed transfer's source frame and scoped headers for each stream resource. */
class StreamRequests(private val control: TransferControl) {
    private val browserSlot = Mutex()
    private val cookies by lazy {
        val resource = control.record.spec.resource
        DownloadCookies(resource.originalUrl.toHttpUrl(), "")
    }
    suspend fun manifest(resource: MediaResource): ManifestDocument {
        val (bytes, reply) = bytes(resource, null, 8_388_608, "manifest")
        return ManifestDocument(resource.copy(url = reply.url), bytes.toString(Charsets.UTF_8))
    }

    suspend fun bytes(resource: MediaResource, range: ByteRange?, limit: Long, phase: String): Pair<ByteArray, WebViewTransfers.Reply> {
        val output = ByteArrayOutputStream()
        val reply = copy(resource, range, limit, phase) { bytes, size -> output.write(bytes, 0, size) }
        return output.toByteArray() to reply
    }

    suspend fun copy(resource: MediaResource, range: ByteRange?, limit: Long = Long.MAX_VALUE, phase: String = "segment",
        write: (ByteArray, Int) -> Unit): WebViewTransfers.Reply {
        control.check()
        DownloadNetwork.requireConnection(control.context)
        val captured = WebViewTransfers.contextResource(control.record.spec, resource)
        val session = FileTransferSession(control.record.spec.copy(resource = captured), control.record.id, cookies)
        try {
            val request = session.request(phase)
            range?.let { request.header("Range", "bytes=${it.start}-${it.end}").header("Accept-Encoding", "identity") }
            session.client.newCall(request.build()).execute().use { response ->
                TransferResponse.verify(response)
                TransferResponse.validateMedia(response, range == null || range.start == 0L)
                if (range != null && (response.code != 206 || !response.header("Content-Range").orEmpty().startsWith("bytes ${range.start}-${range.end}/")))
                    throw InvalidMediaResponse("Server did not return the requested $phase byte range.")
                val body = response.body ?: throw InvalidMediaResponse("Empty $phase response.")
                val length = if (range != null) range.end - range.start + 1 else body.contentLength()
                if (length > limit) throw InvalidMediaResponse("$phase response is too large.")
                val buffer = ByteArray(32768)
                var offset = 0L
                val input = body.byteStream()
                while (true) {
                    control.check()
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (count > limit - offset || length >= 0 && count > length - offset) throw InvalidMediaResponse("$phase response exceeded its length.")
                    write(buffer, count)
                    offset += count
                }
                if (offset == 0L || length >= 0 && offset != length) throw InvalidMediaResponse("Incomplete $phase response.")
                return WebViewTransfers.Reply(response.request.url.toString(), response.header("Content-Type").orEmpty(), length)
            }
        } catch (failure: HttpTransferFailure) {
            if (failure.code != 403 || failure is RegionRestricted || failure is ExpiredLink) throw failure
            if (DownloadNetwork.disconnected(control.context, failure)) throw OfflineTransfer()
            control.check()
            try {
                return browserSlot.withLock {
                    control.check()
                    val fresh = WebViewTransfers.contextResource(control.record.spec, resource)
                    WebViewTransfers.fetch(control, fresh, range, limit) { bytes -> write(bytes, bytes.size) }
                }
            } catch (fallback: Exception) {
                if (fallback is CancellationException || fallback is HttpTransferFailure || DownloadFolder.storageFull(fallback)) throw fallback
                if (DownloadNetwork.disconnected(control.context, fallback)) throw OfflineTransfer()
                throw InvalidMediaResponse("${failure.message} ($phase). ${if (fallback is InvalidMediaResponse) fallback.message else "WebView transfer failed"}")
            }
        }
    }
}
