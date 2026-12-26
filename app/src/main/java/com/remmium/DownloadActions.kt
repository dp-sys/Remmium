package com.remmium

import android.app.AlertDialog
import android.os.Build
import android.widget.EditText

fun MainActivity.downloadMedia(detector: MediaDetector, selection: MediaSelection) {
    withDownloadPermission {
        val refresh = refreshDownload
        refreshDownload = null
        if (selection.quality.resource.kind == MediaKind.BLOB) Downloads.blob(detector, selection, refresh)
        else Downloads.enqueue(TransferSpec.from(selection), refresh)
        notice("Download queued")
    }
}
fun MainActivity.downloadFile(tab: BrowserTab, url: String, agent: String, disposition: String, mime: String, size: Long) {
    if (!url.startsWith("https://") && !url.startsWith("http://")) { notice("This download URL is unavailable"); return }
    val guessed = android.webkit.URLUtil.guessFileName(url, disposition, mime)
    val field = EditText(this).apply { setText(guessed) }
    AlertDialog.Builder(this).setTitle("Download file").setView(field).setNegativeButton("Cancel", null).setPositiveButton("Download") { _, _ ->
        withDownloadPermission {
            val headers = mapOf("User-Agent" to agent, "Referer" to tab.url, "Cookie" to tab.cookies(url))
            Downloads.enqueue(TransferSpec(field.text.toString(), MediaResource(url, MediaKind.FILE, headers, size, mime), page = tab.url), refreshDownload)
            refreshDownload = null; notice("Download queued")
        }
    }.show()
}
private fun MainActivity.withDownloadPermission(action: () -> Unit) {
    if (Build.VERSION.SDK_INT <= 28 && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
        pendingDownload = action
        requestPermissions(arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE), 920)
    } else {
        action()
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 921)
    }
}
