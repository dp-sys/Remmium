package com.remmium

import android.app.AlertDialog
import android.os.Build
import android.widget.EditText

fun MainActivity.downloadMedia(detector: MediaDetector, selection: MediaSelection) {
    val tab = current
    val session = if (tab.privateTab) privacy.downloadSession else ""
    withDownloadPermission {
        if (tab.privateTab && session != privacy.downloadSession) return@withDownloadPermission
        val refresh = refreshDownload?.takeIf { id -> Downloads.db.get(id)?.let { it.spec.resource.kind == selection.quality.resource.kind && AdBlocker.host(it.spec.page) == AdBlocker.host(selection.sourcePage) } == true }
        refreshDownload = null
        if (selection.quality.resource.kind == MediaKind.BLOB) Downloads.blob(detector, selection, refresh, tab.privateTab, session)
        else Downloads.enqueue(TransferSpec.from(selection, tab.privateTab).copy(topPage = if (tab.privateTab) "" else tab.url, privateSession = session), refresh)
        notice("Download queued")
    }
}
fun MainActivity.downloadFile(tab: BrowserTab, url: String, agent: String, disposition: String, mime: String, size: Long) {
    if (!url.startsWith("https://") && !url.startsWith("http://")) { notice("This download URL is unavailable"); return }
    val guessed = android.webkit.URLUtil.guessFileName(url, disposition, mime)
    val source = tab.origins.source(url, tab.origins.page)
    val session = if (tab.privateTab) privacy.downloadSession else ""
    val field = Ui.field(this).apply { setText(guessed) }
    BrowserAlert(this).setTitle("Download file").setView(Ui.fieldPanel(this, field)).setNegativeButton("Cancel", null).setPositiveButton("Download") { _, _ ->
        withDownloadPermission {
            if (tab.privateTab && session != privacy.downloadSession) return@withDownloadPermission
            val headers = tab.originalDownloadHeaders(source, agent = agent)
            val refresh = refreshDownload?.takeIf { id -> Downloads.db.get(id)?.let { it.spec.resource.kind == MediaKind.FILE && AdBlocker.host(it.spec.page) == AdBlocker.host(source.page) } == true }
            Downloads.enqueue(TransferSpec(field.text.toString(), MediaResource(url, MediaKind.FILE, headers, size, mime, originalUrl = source.url), page = if (tab.privateTab) "" else source.page, privateDownload = tab.privateTab, topPage = if (tab.privateTab) "" else tab.url, privateSession = session), refresh)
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
        requestDownloadNotifications()
    }
}

internal fun MainActivity.requestDownloadNotifications() {
    if (PermissionUi.notificationsEnabled(this)) return
    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
        requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 921)
    else PermissionUi.notificationsDenied(this)
}

fun MainActivity.saveInlineImage(value: String) {
    val privateTab = current.privateTab
    val session = if (privateTab) privacy.downloadSession else ""
    val header = value.substringBefore(',')
    val mime = header.substringAfter("data:").substringBefore(';')
    if (!mime.startsWith("image/") || ";base64" !in header || value.length > 160_000) { notice("Inline image format is unavailable"); return }
    val bytes = runCatching { android.util.Base64.decode(value.substringAfter(','), android.util.Base64.DEFAULT) }.getOrNull() ?: return notice("Invalid inline image")
    val extension = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "img"
    val field = Ui.field(this).apply { setText("Image.$extension") }
    BrowserAlert(this).setTitle("Save image").setView(Ui.fieldPanel(this, field)).setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
        withDownloadPermission {
            if (privateTab && session != privacy.downloadSession) return@withDownloadPermission
            Downloads.inlineImage(field.text.toString(), bytes, mime, privateTab, session); notice("Download queued")
        }
    }.show()
}
