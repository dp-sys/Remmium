package com.remmium

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.webkit.WebView
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import kotlinx.coroutines.*
import java.io.File
import java.util.UUID

class PageContextMenu(private val tab: BrowserTab) {
    private val activity = tab.activity
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val privateShares = mutableListOf<File>()
    private var lastShown = -10000L
    private var fallback = false
    private val script by lazy { activity.assets.open("context-menu.js").bufferedReader().use { it.readText() } }

    fun install() {
        tab.web.setOnLongClickListener { nativeHit() }
        tab.web.setOnContextClickListener { nativeHit() }
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
        WebViewCompat.addWebMessageListener(tab.web, "RemmiumContext", setOf("*")) { _, message, origin, _, _ ->
            val raw = runCatching { message.data }.getOrNull() ?: return@addWebMessageListener
            if (raw.length > 160_000 || SystemClock.elapsedRealtime() - tab.web.lastTouch !in 0..2500) return@addWebMessageListener
            val data = runCatching { JSONObject(raw) }.getOrNull() ?: return@addWebMessageListener
            val page = Uri.parse(data.optString("page"))
            if (page.scheme != origin.scheme || page.host != origin.host || page.port != origin.port) return@addWebMessageListener
            show(data.optString("link"), data.optString("text"), data.optString("image"))
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) WebViewCompat.addDocumentStartJavaScript(tab.web, script, setOf("*"))
        else fallback = true
    }

    fun pageFinished() { if (fallback) tab.web.evaluateJavascript(script, null) }

    private fun nativeHit(): Boolean {
        val hit = tab.web.hitTestResult ?: return false
        val anchor = hit.type in listOf(WebView.HitTestResult.ANCHOR_TYPE, WebView.HitTestResult.SRC_ANCHOR_TYPE, WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE)
        val image = hit.type in listOf(WebView.HitTestResult.IMAGE_TYPE, WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE)
        if (!anchor && !image) return false
        val extra = hit.extra.orEmpty()
        if (anchor) {
            val handler = Handler(Looper.getMainLooper()) { message ->
                val link = message.data.getString("url").orEmpty().ifBlank { if (!image) extra else "" }
                val title = message.data.getString("title").orEmpty()
                val source = message.data.getString("src").orEmpty().ifBlank { if (image) extra else "" }
                val width = tab.web.width.coerceAtLeast(1)
                val quoted = JSONObject.quote(link)
                tab.web.evaluateJavascript("(function(){var s=(window.visualViewport?.width||innerWidth)/$width;var a=document.elementFromPoint(${tab.web.touchX}*s,${tab.web.touchY}*s)?.closest('a[href]');return a&&a.href===$quoted?(a.innerText||a.textContent||'').trim():''})()") { result ->
                    val actual = runCatching { org.json.JSONTokener(result).nextValue() as String }.getOrDefault("")
                    show(link, actual.ifBlank { title }, source)
                }
                true
            }
            tab.web.requestFocusNodeHref(handler.obtainMessage())
        } else show("", "", extra)
        return true
    }

    private fun usable(value: String) = value.length in 1..8192 && Uri.parse(value).scheme?.lowercase() !in listOf(null, "javascript", "file", "content", "data", "blob")
    private fun imageUsable(value: String) = usable(value) || value.startsWith("data:image/") && value.length <= 160_000 || value.startsWith("blob:") && value.length <= 8192

    private fun show(link: String, text: String, image: String) {
        if (activity.current !== tab || activity.isFinishing || SystemClock.elapsedRealtime() - lastShown < 650) return
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        if (usable(link)) {
            actions += "Open in new tab" to { activity.newTab(link, tab.privateTab, sourcePage = tab.url) }
            actions += "Open in background tab" to { activity.newTab(link, tab.privateTab, background = true, sourcePage = tab.url); activity.notice("Opened in background tab") }
            actions += "Open in incognito tab" to { activity.privacy.open(link) }
            actions += "Copy link" to { copy(link) }
            actions += "Copy link text" to { if (text.isNotBlank()) copy(text.take(5000)) else activity.notice("No link text") }
            actions += "Share" to { share(link) }
            actions += "Download link" to { download(link) }
        }
        if (imageUsable(image)) {
            actions += (if (actions.isEmpty()) "Open in new tab" else "Open image in new tab") to { if (image.startsWith("blob:")) activity.notice("This image belongs to its source page") else activity.newTab(image, tab.privateTab) }
            actions += "Save image" to { if (image.startsWith("data:image/")) activity.saveInlineImage(image) else download(image) }
            actions += "Copy image address" to { copy(image) }
            actions += (if (usable(link)) "Share image" else "Share") to { shareImage(image) }
        }
        if (actions.isEmpty()) return
        lastShown = SystemClock.elapsedRealtime()
        AlertDialog.Builder(activity).setTitle((if (usable(link)) link else image).take(240))
            .setItems(actions.map { it.first }.toTypedArray()) { _, index -> actions[index].second() }.setNegativeButton("Cancel", null).show()
    }
    private fun copy(value: String) {
        (activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Web content", value))
        activity.notice("Copied")
    }
    private fun share(value: String) = activity.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, value), "Share"))
    private fun download(value: String) = activity.downloadFile(tab, value, tab.web.settings.userAgentString, "", "", -1)

    private fun shareImage(value: String) {
        if (!value.startsWith("http") && !value.startsWith("data:image/")) { share(value); return }
        val headers = tab.requestHeaders(value).toMutableMap().apply {
            if (value.startsWith("http") && keys.none { it.equals("Cookie", true) }) put("Cookie", tab.cookies(value))
            if (keys.none { it.equals("Referer", true) }) put("Referer", tab.url)
            if (keys.none { it.equals("User-Agent", true) }) put("User-Agent", tab.web.settings.userAgentString)
        }
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching {
                val folder = File(activity.cacheDir, "shared_images").apply { mkdirs() }
                folder.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 3_600_000 }?.forEach { it.delete() }
                fun file(mime: String) = File(folder, UUID.randomUUID().toString() + "." + (MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "img"))
                if (value.startsWith("data:image/")) {
                    val mime = value.substringAfter("data:").substringBefore(';')
                    require(";base64," in value)
                    file(mime).also { it.writeBytes(android.util.Base64.decode(value.substringAfter(','), android.util.Base64.DEFAULT)) } to mime
                } else MediaHttp.client.newCall(MediaHttp.request(value, headers).build()).execute().use { response ->
                    check(response.isSuccessful)
                    val mime = response.header("Content-Type").orEmpty().substringBefore(';').takeIf { it.startsWith("image/") } ?: "image/*"
                    val target = file(mime)
                    try { target.outputStream().use { out -> response.body!!.byteStream().use { it.copyTo(out) } }; target to mime }
                    catch (e: Exception) { target.delete(); throw e }
                }
            } }.getOrNull()
            if (result == null) { activity.notice("Image unavailable"); return@launch }
            val (file, mime) = result
            if (tab.privateTab) privateShares += file
            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.files", file)
            activity.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share image"))
            Handler(Looper.getMainLooper()).postDelayed({ file.delete() }, 3_600_000)
        }
    }
    fun destroy() { scope.cancel(); privateShares.forEach { it.delete() }; privateShares.clear() }
}
