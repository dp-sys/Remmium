package com.remmium

import android.app.AlertDialog
import android.graphics.BitmapFactory
import android.util.Base64
import android.view.View
import android.widget.*
import kotlinx.coroutines.*

class MediaSheet(private val activity: MainActivity, private val detector: MediaDetector, private val player: PlayingMedia, private val sources: List<MediaResource>,
    private val onDismiss: () -> Unit) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private fun size(bytes: Long) = if (bytes < 0) "unknown" else android.text.format.Formatter.formatFileSize(activity, bytes)

    fun show(download: (MediaSelection) -> Unit) {
        val panel = Ui.column(activity, 16)
        val thumbnail = ImageView(activity).apply { adjustViewBounds = true; maxHeight = activity.dips(140); scaleType = ImageView.ScaleType.FIT_CENTER; background = Ui.rounded(activity, activity.uiColor(R.attr.uiMuted)); clipToOutline = true }
        panel.addView(thumbnail, LinearLayout.LayoutParams(-1, -2))
        val name = Ui.field(activity, "File name").apply { setSingleLine(); setText(player.title.ifBlank { "Video" }) }
        panel.addView(name)
        val status = Ui.text(activity, "Looking for available media…", 14f, activity.uiColor(R.attr.uiSecondary))
        panel.addView(status)
        val qualities = Spinner(activity)
        val audio = Spinner(activity)
        val subtitles = Spinner(activity)
        panel.addView(Ui.section(activity, "Resolution · codec · size")); panel.addView(qualities)
        panel.addView(Ui.section(activity, "Audio track")); panel.addView(audio)
        panel.addView(Ui.section(activity, "Subtitles")); panel.addView(subtitles)
        listOf(qualities, audio, subtitles).forEach { it.minimumHeight = activity.dips(48) }
        val dialog = AlertDialog.Builder(activity).setTitle("Download media")
            .setView(ScrollView(activity).apply { addView(panel) }).setNegativeButton("Cancel", null)
            .setPositiveButton("Download", null).create()
        dialog.setOnDismissListener { scope.cancel(); onDismiss() }
        Ui.showBottom(dialog)
        val action = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        action.isEnabled = false
        scope.launch {
            val catalog = withContext(Dispatchers.IO) {
                val parsed = sources.map { resource -> async {
                    runCatching {
                        val resolved = if (resource.kind == MediaKind.FILE && resource.size <= 0 && resource.originalUrl == resource.url) {
                            runCatching {
                                MediaHttp.client.newCall(MediaHttp.request(resource.url, resource.headers).head().build()).execute().use {
                                    val mime = it.header("Content-Type").orEmpty()
                                    if (it.isSuccessful && !TransferResponse.html(mime)) resource.copy(kind = MediaHttp.classify(resource.url, mime) ?: resource.kind, size = it.header("Content-Length")?.toLongOrNull() ?: -1, mime = mime)
                                    else resource
                                }
                            }.getOrDefault(resource)
                        } else resource
                        ManifestReader.catalog(resolved, player.duration)
                    }.getOrNull()
                } }.awaitAll().filterNotNull()
                val variants = parsed.flatMap { it.qualities }.sortedByDescending { it.bitrate }.distinctBy { it.resource.url to it.representation }
                MediaCatalog(variants, parsed.flatMap { it.audio }.distinct(), parsed.flatMap { it.subtitles }.distinct(),
                    parsed.any { it.live }, parsed.firstNotNullOfOrNull { it.unsupported })
            }
            if (catalog.unsupported != null && catalog.qualities.isEmpty()) {
                status.text = catalog.unsupported
                return@launch
            }
            if (catalog.qualities.isEmpty()) {
                status.text = "No downloadable variants could be read."
                return@launch
            }
            status.text = if (catalog.live) "Live stream · record until stopped" else "${catalog.qualities.size} available option(s)"
            action.text = if (catalog.live) "Record" else "Download"
            val qualityList = catalog.qualities
            qualities.adapter = adapter(qualityList.map {
                val label = if (it.label == "Original" && player.height > 0 && it.resource.url == player.src) "${player.height}p" else it.label
                val estimate = if (it.bitrate > 0 && it.size > 0) "≈ " else ""
                "$label · ${it.codec.ifBlank { "codec unknown" }} · $estimate${size(it.size)}"
            })
            var audioOptions = emptyList<MediaTrack>()
            var subtitleOptions = emptyList<MediaTrack>()
            qualities.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: AdapterView<*>?) {}
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    val selected = qualityList[position]
                    audioOptions = catalog.audio.filter { selected.audioGroup.isBlank() || it.group == selected.audioGroup }
                    subtitleOptions = catalog.subtitles.filter { selected.subtitleGroup.isBlank() || it.group == selected.subtitleGroup }
                    audio.adapter = adapter(listOf("Default") + audioOptions.map { it.label })
                    subtitles.adapter = adapter(listOf("None") + subtitleOptions.map { it.label })
                }
            }
            action.isEnabled = true
            action.setOnClickListener {
                val quality = qualityList.getOrNull(qualities.selectedItemPosition) ?: return@setOnClickListener
                val prepared = if (quality.resource.kind == MediaKind.BLOB) quality else quality.copy(resource = quality.resource.copy(headers = detector.headers(quality.resource, player)))
                fun prepare(track: MediaTrack?) = track?.let { if (it.url.isBlank()) it else it.copy(headers = detector.headers(quality.resource.forUrl(it.url), player)) }
                val selection = MediaSelection(name.text.toString().ifBlank { "Video" }, prepared,
                    prepare(audioOptions.getOrNull(audio.selectedItemPosition - 1) ?: audioOptions.firstOrNull()), prepare(subtitleOptions.getOrNull(subtitles.selectedItemPosition - 1)), catalog.live, player, detector.sourcePage(prepared.resource, player))
                dialog.dismiss()
                download(selection)
            }
        }
        scope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                runCatching {
                    if (player.poster.startsWith("data:image/jpeg;base64,")) {
                        val bytes = Base64.decode(player.poster.substringAfter(','), Base64.DEFAULT)
                        preview(bytes)
                    } else if (player.poster.startsWith("https://") || player.poster.startsWith("http://")) {
                        val resource = sources.firstOrNull()?.takeUnless { it.kind == MediaKind.BLOB }?.forUrl(player.poster) ?: MediaResource(player.poster, MediaKind.FILE)
                        val headers = withContext(Dispatchers.Main) { detector.headers(resource, player) }
                        MediaHttp.client.newCall(MediaHttp.request(player.poster, headers).build()).execute().use { response ->
                            val source = response.body?.source() ?: return@use null
                            if (source.request(2_000_001)) null else {
                                val bytes = source.readByteArray()
                                preview(bytes)
                            }
                        }
                    } else null
                }.getOrNull()
            }
            if (bitmap != null) thumbnail.setImageBitmap(bitmap)
        }
    }
    private fun preview(bytes: ByteArray): android.graphics.Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null
        var scale = 1
        while (maxOf(options.outWidth, options.outHeight) / scale > 512) scale *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = scale })
    }
    private fun adapter(items: List<String>) = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, items)
}
