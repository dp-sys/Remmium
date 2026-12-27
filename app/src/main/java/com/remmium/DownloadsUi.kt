package com.remmium

import android.app.AlertDialog
import android.app.Dialog
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.widget.*

class DownloadsUi(private val activity: MainActivity) {
    fun show() {
        val page = UiPage(activity, "Downloads")
        val panel = page.body
        val dialog = page.dialog
        val privateMode = activity.current.privateTab
        val session = activity.privacy.downloadSession
        fun visible() = Downloads.db.all().filter {
            if (privateMode) it.spec.privateDownload && session.isNotBlank() && it.spec.privateSession == session && it.state != "completed"
            else !it.spec.privateDownload
        }
        val pauseAll = Ui.iconButton(activity, R.drawable.ic_pause, "Pause all downloads") { visible().filter { canPause(it) }.forEach { Downloads.pause(it.id) } }
        val resumeAll = Ui.iconButton(activity, R.drawable.ic_play, "Resume all downloads") {
            var skipped = false
            visible().filter { canResume(it) }.forEach { if (!resume(it, dialog, false)) skipped = true }
            Downloads.schedule()
            if (skipped) activity.notice("Some downloads need their source page")
        }
        page.header.addView(pauseAll)
        page.header.addView(resumeAll)
        page.action("Close") { dialog.dismiss() }
        val handler = Handler(Looper.getMainLooper())
        val rows = linkedMapOf<Long, DownloadRow>()
        val samples = mutableMapOf<Long, Pair<Long, Long>>()
        var lastIds = emptyList<Long>()
        val refresh = object : Runnable {
            override fun run() {
                val records = visible()
                val ids = records.map { it.id }
                val now = SystemClock.elapsedRealtime()
                if (lastIds != ids || panel.childCount == 0) {
                    lastIds = ids
                    panel.removeAllViews()
                    rows.keys.retainAll(ids.toSet()); samples.keys.retainAll(ids.toSet())
                    if (records.isEmpty()) panel.addView(Ui.empty(activity, "No downloads", R.drawable.ic_download))
                    records.forEach { record -> panel.addView(rows.getOrPut(record.id) { DownloadRow(dialog, record) }.view) }
                }
                records.forEach { record ->
                    val previous = samples.put(record.id, record.done to now)
                    val speed = if (previous != null && now > previous.second && record.state in listOf("running", "receiving", "stopping")) ((record.done - previous.first).coerceAtLeast(0) * 1000.0 / (now - previous.second)).toLong() else 0L
                    rows[record.id]?.bind(record, speed)
                }
                pauseAll.isEnabled = records.any(::canPause); pauseAll.alpha = if (pauseAll.isEnabled) 1f else .3f
                resumeAll.isEnabled = records.any(::canResume); resumeAll.alpha = if (resumeAll.isEnabled) 1f else .3f
                if (dialog.isShowing) handler.postDelayed(this, 1000)
            }
        }
        dialog.setOnDismissListener { handler.removeCallbacks(refresh) }
        page.show()
        refresh.run()
    }

    private fun canPause(record: DownloadRecord) = record.state in listOf("running", "receiving", "stopping", "queued")
    private fun canResume(record: DownloadRecord) = record.state in listOf("paused", "failed", "expired", "canceled")

    private fun resume(record: DownloadRecord, parent: Dialog, allowRefresh: Boolean = true): Boolean {
        val completeBlob = java.io.File(DownloadStorage.folder(activity, record.id), "blob").let { it.isFile && record.total > 0 && it.length() == record.total }
        if (record.spec.resource.kind == MediaKind.BLOB && !completeBlob) {
            if (allowRefresh) refresh(record, parent)
            return false
        }
        if (record.spec.resource.kind == MediaKind.FILE && record.state != "paused") activity.retryOriginalFile(record)
        else Downloads.resume(record.id)
        return true
    }

    private inner class DownloadRow(private val parent: Dialog, initial: DownloadRecord) {
        private var record = initial
        val view = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(activity.dips(10), activity.dips(8), activity.dips(8), activity.dips(8)); background = Ui.ripple(activity) }
        private val title = Ui.text(activity, "", 15f).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
        private val speed = Ui.text(activity, "", 10f, activity.uiColor(R.attr.uiSecondary))
        private val size = Ui.text(activity, "", 10f, activity.uiColor(R.attr.uiSecondary))
        private val status = Ui.text(activity, "", 10f, activity.uiColor(R.attr.uiSecondary))
        private val progress = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000 }
        private val toggle = Ui.iconButton(activity, R.drawable.ic_pause, "Pause") {
            val current = Downloads.db.get(record.id) ?: return@iconButton
            when {
                current.spec.live && current.state == "running" -> Downloads.stop(current.id)
                canPause(current) -> Downloads.pause(current.id)
                canResume(current) -> resume(current, parent)
                else -> actions(current, parent)
            }
        }

        init {
            view.addView(Ui.icon(activity, R.drawable.ic_download), LinearLayout.LayoutParams(activity.dips(20), activity.dips(20)))
            val body = Ui.column(activity).apply { setPadding(activity.dips(10), 0, activity.dips(6), 0) }
            body.addView(title)
            val metrics = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, activity.dips(4), 0, 0) }
            fun metric(icon: Int, text: TextView, weight: Float) {
                metrics.addView(Ui.icon(activity, icon, activity.uiColor(R.attr.uiSecondary)), LinearLayout.LayoutParams(activity.dips(12), activity.dips(12)))
                text.setPadding(activity.dips(3), 0, activity.dips(5), 0)
                metrics.addView(text, LinearLayout.LayoutParams(0, -2, weight))
            }
            metric(R.drawable.ic_speed, speed, 1f)
            metric(R.drawable.ic_download, size, 1.45f)
            body.addView(metrics)
            body.addView(progress, LinearLayout.LayoutParams(-1, activity.dips(4)).apply { topMargin = activity.dips(5) })
            body.addView(status)
            view.addView(body, LinearLayout.LayoutParams(0, -2, 1f))
            view.addView(toggle)
            view.setOnClickListener { Downloads.db.get(record.id)?.let { actions(it, parent) } }
        }

        fun bind(value: DownloadRecord, bytesPerSecond: Long) {
            record = value
            title.text = value.spec.name
            speed.text = "${Formatter.formatFileSize(activity, bytesPerSecond)}/s"
            val completed = value.state == "completed"
            val actualTotal = if (completed) value.total.takeIf { it >= 0 } ?: value.done else value.total.takeUnless { value.spec.stream } ?: -1
            val totalLabel = when {
                actualTotal >= 0 -> Formatter.formatFileSize(activity, actualTotal)
                value.spec.resource.size > 0 && !value.spec.live -> "≈${Formatter.formatFileSize(activity, value.spec.resource.size)}"
                else -> "unknown"
            }
            size.text = "${Formatter.formatFileSize(activity, value.done)}/$totalLabel"
            status.text = value.state + if (value.reason.isNotBlank()) " · ${value.reason}" else ""
            progress.isIndeterminate = actualTotal <= 0 && value.state in listOf("running", "receiving", "stopping")
            progress.progress = if (completed) 1000 else if (actualTotal > 0) (1000.0 * value.done / actualTotal).toInt().coerceIn(0, 1000) else 0
            val (icon, description) = when {
                value.spec.live && value.state == "running" -> R.drawable.ic_close to "Stop recording"
                canPause(value) -> R.drawable.ic_pause to "Pause"
                canResume(value) -> R.drawable.ic_play to if (value.state == "paused") "Resume" else "Retry"
                else -> R.drawable.ic_more to "Download actions"
            }
            toggle.setImageResource(icon); toggle.contentDescription = description
        }
    }

    private fun actions(record: DownloadRecord, parent: Dialog) {
        val items = mutableListOf<Pair<String, () -> Unit>>()
        when (record.state) {
            "running", "receiving", "stopping" -> {
                if (record.spec.live && record.state == "running") items += "Stop recording" to { Downloads.stop(record.id) }
                else items += "Pause" to { Downloads.pause(record.id) }
                items += "Cancel" to { Downloads.cancel(record.id) }
            }
            "queued" -> items += "Cancel" to { Downloads.cancel(record.id) }
            "paused", "failed", "canceled", "expired" -> {
                items += (if (record.state == "paused") "Resume" else "Retry") to { resume(record, parent); Unit }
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
        Ui.actionDialog(activity, if (record.reason.isBlank()) record.spec.name else "${record.spec.name}\n${record.reason}", items.map { (label, action) ->
            label to { runCatching { action() }.onFailure { activity.notice("Download action failed") }; Unit }
        })
    }

    private fun refresh(record: DownloadRecord, parent: Dialog) {
        if (record.spec.resource.kind == MediaKind.FILE) {
            parent.dismiss()
            activity.refreshOriginalFile(record)
        } else if (record.spec.topPage.ifBlank { record.spec.page }.startsWith("http")) {
            parent.dismiss()
            activity.refreshDownload = record.id
            activity.navigate(record.spec.topPage.ifBlank { record.spec.page })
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
        val input = Ui.field(activity).apply { setText(record.spec.name) }
        BrowserAlert(activity).setTitle("Rename").setView(Ui.fieldPanel(activity, input)).setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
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
        BrowserAlert(activity).setTitle("Delete download?").setNegativeButton("Cancel", null).setPositiveButton("Delete") { _, _ ->
            runCatching { Downloads.remove(record) }.onFailure { activity.notice("Could not delete download") }
        }.show().getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(activity.uiColor(R.attr.uiDelete))
    }
}
