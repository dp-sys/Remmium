package com.remmium

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File

object DownloadStorage {
    fun safeName(name: String): String = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trim('.').take(150).ifBlank { "Download" }
    fun name(spec: TransferSpec, extension: String): String {
        val safe = safeName(spec.name)
        return if (safe.endsWith(".$extension", true)) safe else "$safe.$extension"
    }
    fun extension(resource: MediaResource): String = Uri.parse(resource.url).lastPathSegment?.substringAfterLast('.', "")
        ?.takeIf { it.matches(Regex("[a-zA-Z0-9]{1,8}")) } ?: MimeTypeMap.getSingleton().getExtensionFromMimeType(resource.mime.substringBefore(';')) ?: "bin"

    fun folder(context: Context, id: Long) = File(ProfileStorage.directory(context, context.filesDir), "transfers/$id").apply { mkdirs() }
    fun publish(context: Context, file: File, name: String, destination: Uri? = null, checkState: () -> Unit = {}): String {
        val display = safeName(name)
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(display.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
        fun copy(output: java.io.OutputStream) {
            file.inputStream().use { input ->
                val buffer = ByteArray(65536)
                while (true) {
                    checkState()
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                }
            }
            checkState()
        }
        if (destination != null) {
            val resolver = context.contentResolver
            val uri = DocumentsContract.createDocument(resolver, DownloadFolder.document(destination), mime, display) ?: error("Cannot create download file in selected folder")
            try {
                resolver.openOutputStream(uri, "w")?.use { copy(it) } ?: error("Cannot write download")
                return uri.toString()
            } catch (e: Exception) { runCatching { DocumentsContract.deleteDocument(resolver, uri) }; throw e }
        }
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, display)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }) ?: error("Cannot create download file")
            try {
                resolver.openOutputStream(uri)?.use { copy(it) } ?: error("Cannot write download")
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                return uri.toString()
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
        }
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }
        var target = File(dir, display)
        var index = 1
        while (target.exists()) target = File(dir, "${display.substringBeforeLast('.')} (${index++}).${display.substringAfterLast('.', "bin")}")
        val partial = File(dir, target.name + ".partial")
        try {
            partial.outputStream().use { copy(it) }
            check(partial.renameTo(target)) { "Cannot finalize file" }
        } catch (e: Exception) { partial.delete(); throw e }
        return target.toURI().toString()
    }
    fun shareUri(context: Context, value: String): Uri = if (value.startsWith("file:")) FileProvider.getUriForFile(context, "${context.packageName}.files", File(java.net.URI(value))) else Uri.parse(value)
    fun delete(context: Context, value: String) {
        val uri = Uri.parse(value)
        if (value.startsWith("file:")) File(java.net.URI(value)).delete()
        else if (DocumentsContract.isDocumentUri(context, uri)) DocumentsContract.deleteDocument(context.contentResolver, uri)
        else context.contentResolver.delete(uri, null, null)
    }
    fun rename(context: Context, value: String, name: String): String {
        val safe = safeName(name)
        if (value.startsWith("file:")) {
            val file = File(java.net.URI(value)); val target = File(file.parentFile, safe)
            check(!target.exists() && file.renameTo(target)) { "Cannot rename file" }
            return target.toURI().toString()
        }
        val uri = Uri.parse(value)
        if (DocumentsContract.isDocumentUri(context, uri)) return DocumentsContract.renameDocument(context.contentResolver, uri, safe)?.toString() ?: error("Cannot rename document")
        check(context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, safe) }, null, null) > 0)
        return value
    }
}
