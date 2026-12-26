package com.remmium

import android.app.AlertDialog
import android.graphics.BitmapFactory
import android.util.Base64
import android.view.View
import android.widget.*
import kotlinx.coroutines.*

class MediaSheet(private val activity: MainActivity, private val player: PlayingMedia, private val sources: List<MediaResource>,
    private val onDismiss: () -> Unit) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private fun size(bytes: Long) = if (bytes < 0) "unknown" else android.text.format.Formatter.formatFileSize(activity, bytes)

    fun show(download: (MediaSelection) -> Unit) {
        val panel = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(20, 12, 20, 12) }
        val thumbnail = ImageView(activity).apply { adjustViewBounds = true; maxHeight = (120 * activity.dp).toInt(); scaleType = ImageView.ScaleType.FIT_CENTER }
        panel.addView(thumbnail, LinearLayout.LayoutParams(-1, -2))
        val name = EditText(activity).apply { setSingleLine(); setText(player.title.ifBlank { "Video" }); hint = "File name" }
        panel.addView(name)
        val status = TextView(activity).apply { text = "Looking for available media…" }
        panel.addView(status)
        val qualities = Spinner(activity)
        val audio = Spinner(activity)
        val subtitles = Spinner(activity)
        panel.addView(TextView(activity).apply { text = "Resolution · codec · size" }); panel.addView(qualities)
        panel.addView(TextView(activity).apply { text = "Audio track" }); panel.addView(audio)
        panel.addView(TextView(activity).apply { text = "Subtitles" }); panel.addView(subtitles)
        val dialog = AlertDialog.Builder(activity).setTitle("Download media")
            .setView(ScrollView(activity).apply { addView(panel) }).setNegativeButton("Cancel", null)
            .setPositiveButton("Download", null).create()
        dialog.setOnDismissListener { scope.cancel(); onDismiss() }
        dialog.show()
        dialog.window?.setGravity(android.view.Gravity.BOTTOM)
        dialog.window?.setLayout(-1, -2)
        val action = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        action.isEnabled = false
        scope.launch {
            val catalog = withContext(Dispatchers.IO) {
                val parsed = sources.mapNotNull { resource ->
                    runCatching {
                        val resolved = if (resource.kind == MediaKind.FILE && resource.size <= 0) {
                            MediaHttp.client.newCall(MediaHttp.request(resource.url, resource.headers).head().build()).execute().use {
                                val mime = it.header("Content-Type").orEmpty()
                                resource.copy(kind = MediaHttp.classify(resource.url, mime) ?: resource.kind, size = it.header("Content-Length")?.toLongOrNull() ?: -1, mime = mime)
                            }
                        } else resource
                        ManifestReader.catalog(resolved, player.duration)
                    }.getOrNull()
                }
                val variants = parsed.flatMap { it.qualities }.distinctBy { it.resource.url to it.representation }
                MediaCatalog(variants, parsed.flatMap { it.audio }.distinct(), parsed.flatMap { it.subtitles }.distinct(),
                    parsed.any { it.live }, parsed.firstNotNullOfOrNull { it.unsupported })
            }
            if (catalog.unsupported != null) {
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
                val label = if (it.label == "Original" && player.height > 0) "${player.height}p" else it.label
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
                val selection = MediaSelection(name.text.toString().ifBlank { "Video" }, quality,
                    audioOptions.getOrNull(audio.selectedItemPosition - 1) ?: audioOptions.firstOrNull(), subtitleOptions.getOrNull(subtitles.selectedItemPosition - 1), catalog.live, player)
                dialog.dismiss()
                download(selection)
            }
        }
        scope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                runCatching {
                    if (player.poster.startsWith("data:image/jpeg;base64,")) {
                        val bytes = Base64.decode(player.poster.substringAfter(','), Base64.DEFAULT)
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    } else if (player.poster.startsWith("https://") || player.poster.startsWith("http://")) {
                        MediaHttp.client.newCall(MediaHttp.request(player.poster, emptyMap()).build()).execute().use { response ->
                            val source = response.body?.source() ?: return@use null
                            if (source.request(2_000_001)) null else {
                                val bytes = source.readByteArray()
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            }
                        }
                    } else null
                }.getOrNull()
            }
            if (bitmap != null) thumbnail.setImageBitmap(bitmap)
        }
    }
    private fun adapter(items: List<String>) = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, items)
}
