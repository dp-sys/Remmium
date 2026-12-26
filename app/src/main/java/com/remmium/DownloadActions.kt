package com.remmium

import android.app.AlertDialog
import android.os.Build
import android.widget.EditText

fun MainActivity.downloadMedia(detector: MediaDetector, selection: MediaSelection) {
    withDownloadPermission {
        val refresh = refreshDownload?.takeIf { id -> Downloads.db.get(id)?.let { it.spec.resource.kind == selection.quality.resource.kind && AdBlocker.host(it.spec.page) == AdBlocker.host(selection.player.page) } == true }
        refreshDownload = null
        if (selection.quality.resource.kind == MediaKind.BLOB) Downloads.blob(detector, selection, refresh, current.privateTab)
        else Downloads.enqueue(TransferSpec.from(selection, current.privateTab), refresh)
        notice("Download queued")
    }
}
fun MainActivity.downloadFile(tab: BrowserTab, url: String, agent: String, disposition: String, mime: String, size: Long) {
    if (!url.startsWith("https://") && !url.startsWith("http://")) { notice("This download URL is unavailable"); return }
    val guessed = android.webkit.URLUtil.guessFileName(url, disposition, mime)
    val field = EditText(this).apply { setText(guessed) }
    AlertDialog.Builder(this).setTitle("Download file").setView(field).setNegativeButton("Cancel", null).setPositiveButton("Download") { _, _ ->
        withDownloadPermission {
            val headers = tab.requestHeaders(url).toMutableMap().apply {
                if (keys.none { it.equals("User-Agent", true) }) put("User-Agent", agent)
                if (keys.none { it.equals("Referer", true) }) put("Referer", tab.url)
                if (keys.none { it.equals("Cookie", true) }) put("Cookie", tab.cookies(url))
            }
            val refresh = refreshDownload?.takeIf { id -> Downloads.db.get(id)?.let { it.spec.resource.kind == MediaKind.FILE && AdBlocker.host(it.spec.page) == AdBlocker.host(tab.url) } == true }
            Downloads.enqueue(TransferSpec(field.text.toString(), MediaResource(url, MediaKind.FILE, headers, size, mime), page = if (tab.privateTab) "" else tab.url), refresh)
            refreshDownload = null; notice("Download queued")
        }
    }.show()
}
private fun MainActivity.withDownloadPermission(action: () -> Unit) {
    if (Build.VERSION.SDK_INT <= 28 && DownloadFolder.tree(this) == null && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
        pendingDownload = action
        requestPermissions(arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE), 920)
    } else {
        action()
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 921)
    }
}

fun MainActivity.saveInlineImage(value: String) {
    val header = value.substringBefore(',')
    val mime = header.substringAfter("data:").substringBefore(';')
    if (!mime.startsWith("image/") || ";base64" !in header || value.length > 160_000) { notice("Inline image format is unavailable"); return }
    val bytes = runCatching { android.util.Base64.decode(value.substringAfter(','), android.util.Base64.DEFAULT) }.getOrNull() ?: return notice("Invalid inline image")
    val extension = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "img"
    val field = EditText(this).apply { setText("Image.$extension") }
    AlertDialog.Builder(this).setTitle("Save image").setView(field).setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
        withDownloadPermission { Downloads.inlineImage(field.text.toString(), bytes, mime); notice("Download queued") }
    }.show()
}
