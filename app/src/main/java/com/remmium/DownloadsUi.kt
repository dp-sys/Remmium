package com.remmium

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.format.Formatter
import android.widget.*

class DownloadsUi(private val activity: MainActivity) {
    fun show() {
        val panel = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(12, 12, 12, 12) }
        val dialog = AlertDialog.Builder(activity).setTitle("Downloads").setView(ScrollView(activity).apply { addView(panel) }).setPositiveButton("Close", null).create()
        val handler = Handler(Looper.getMainLooper())
        var last = emptyList<DownloadRecord>()
        val refresh = object : Runnable {
            override fun run() {
                val records = Downloads.db.all()
                if (last != records || panel.childCount == 0) {
                    last = records
                    panel.removeAllViews()
                    if (records.isEmpty()) panel.addView(TextView(activity).apply { text = "No downloads" })
                    records.forEach { record ->
                        val title = record.spec.name
                        val value = "${Formatter.formatFileSize(activity, record.done)} / ${if (record.total > 0) Formatter.formatFileSize(activity, record.total) else "unknown"}"
                        panel.addView(Button(activity).apply {
                            isAllCaps = false
                            text = "$title\n${record.state} · $value${if (record.reason.isBlank()) "" else "\n${record.reason}"}"
                            setOnClickListener { actions(record, dialog) }
                        })
                    }
                }
                if (dialog.isShowing) handler.postDelayed(this, 1000)
            }
        }
        dialog.setOnDismissListener { handler.removeCallbacks(refresh) }
        dialog.show()
        refresh.run()
    }

    private fun actions(record: DownloadRecord, parent: AlertDialog) {
        val items = mutableListOf<Pair<String, () -> Unit>>()
        when (record.state) {
            "running", "receiving", "stopping" -> {
                if (record.spec.live && record.state == "running") items += "Stop recording" to { Downloads.stop(record.id) }
                else items += "Pause" to { Downloads.pause(record.id) }
                items += "Cancel" to { Downloads.cancel(record.id) }
            }
            "queued" -> items += "Cancel" to { Downloads.cancel(record.id) }
            "paused", "failed", "canceled", "expired" -> {
                items += (if (record.state == "paused") "Resume" else "Retry") to {
                    val completeBlob = java.io.File(DownloadStorage.folder(activity, record.id), "blob").let { it.isFile && record.total > 0 && it.length() == record.total }
                    if (record.spec.resource.kind == MediaKind.BLOB && !completeBlob) refresh(record, parent)
                    else if (record.spec.resource.kind == MediaKind.FILE && record.state != "paused") activity.retryOriginalFile(record)
                    else Downloads.resume(record.id)
                }
                if (record.state in listOf("failed", "expired")) items += "Refresh link from page" to { refresh(record, parent) }
                items += "Delete" to { confirmDelete(record) }
            }
            "completed" -> {
                record.result.forEachIndexed { index, uri -> items += "Open${if (record.result.size > 1) " file ${index + 1}" else ""}" to { open(uri) } }
                items += "Share" to { share(record) }
                items += "Rename" to { rename(record) }
                items += "Delete" to { confirmDelete(record) }
            }
        }
        AlertDialog.Builder(activity).setTitle(if (record.reason.isBlank()) record.spec.name else "${record.spec.name}\n${record.reason}").setItems(items.map { it.first }.toTypedArray()) { _, i ->
            runCatching { items[i].second() }.onFailure { activity.notice("Download action failed") }
        }.show()
    }

    private fun refresh(record: DownloadRecord, parent: AlertDialog) {
        if (record.spec.resource.kind == MediaKind.FILE) {
            parent.dismiss()
            activity.refreshOriginalFile(record)
        } else if (record.spec.page.startsWith("http")) {
            parent.dismiss()
            activity.refreshDownload = record.id
            activity.navigate(record.spec.page)
            activity.notice("Play the media and select its refreshed download")
        } else activity.notice("No source page available")
    }

    private fun open(value: String) {
        val uri = DownloadStorage.shareUri(activity, value)
        val mime = activity.contentResolver.getType(uri) ?: "*/*"
        activity.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
    private fun share(record: DownloadRecord) {
        val uris = ArrayList(record.result.map { DownloadStorage.shareUri(activity, it) })
        val intent = Intent(if (uris.size > 1) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND).setType("*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (uris.size > 1) intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris) else intent.putExtra(Intent.EXTRA_STREAM, uris.first())
        activity.startActivity(Intent.createChooser(intent, "Share download"))
    }
    private fun rename(record: DownloadRecord) {
        val input = EditText(activity).apply { setText(record.spec.name) }
        AlertDialog.Builder(activity).setTitle("Rename").setView(input).setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
            runCatching {
                val name = DownloadStorage.safeName(input.text.toString())
                val uris = record.result.mapIndexed { index, value ->
                    val uri = Uri.parse(value)
                    val display = if (value.startsWith("file:")) java.io.File(java.net.URI(value)).name else activity.contentResolver.query(uri, arrayOf(android.provider.MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else "" }.orEmpty()
                    val ext = display.substringAfterLast('.', "bin")
                    DownloadStorage.rename(activity, value, DownloadStorage.name(record.spec.copy(name = name + if (index > 0) "-$index" else ""), ext))
                }
                Downloads.db.rename(record.id, record.spec.copy(name = name))
                Downloads.db.complete(record.id, uris, record.reason)
            }.onFailure { activity.notice("Rename failed") }
        }.show()
    }
    private fun confirmDelete(record: DownloadRecord) {
        AlertDialog.Builder(activity).setTitle("Delete download?").setNegativeButton("Cancel", null).setPositiveButton("Delete") { _, _ ->
            runCatching { Downloads.remove(record) }.onFailure { activity.notice("Could not delete download") }
        }.show()
    }
}
