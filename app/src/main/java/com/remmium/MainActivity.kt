package com.remmium

import android.app.Activity
import android.app.AlertDialog
import android.content.*
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.WebChromeClient
import android.widget.*
import com.remmium.databinding.ActivityMainBinding
import androidx.webkit.ServiceWorkerClientCompat
import androidx.webkit.ServiceWorkerControllerCompat
import androidx.webkit.WebViewFeature

class MainActivity : Activity() {
    lateinit var binding: ActivityMainBinding
    lateinit var store: BrowserStore
    val tabs = mutableListOf<BrowserTab>()
    lateinit var current: BrowserTab
    private var fullView: View? = null
    private var fullCallback: WebChromeClient.CustomViewCallback? = null
    private var fullDownload: View? = null
    var refreshDownload: Long? = null
    private var pendingDownload: (() -> Unit)? = null
    lateinit var elementPicker: ElementPicker
    val dp get() = resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        store = BrowserStore(this)
        Downloads.init(this)
        AdBlocker.init(this)
        val dark = when (store.text("theme", "system")) {
            "dark" -> true
            "light" -> false
            else -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        }
        setTheme(if (dark) R.style.AppThemeDark else R.style.AppTheme)
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        elementPicker = ElementPicker(this)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE) && WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_SHOULD_INTERCEPT_REQUEST)) {
            ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(object : ServiceWorkerClientCompat() {
                override fun shouldInterceptRequest(request: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse? {
                    if (!AdBlocker.blocked(request, "")) return null
                    if (::current.isInitialized) current.recordBlocked()
                    return AdBlocker.empty()
                }
            })
        }
        binding.root.setOnApplyWindowInsetsListener { v, insets ->
            v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            insets
        }
        window.decorView.systemUiVisibility = if (dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        binding.address.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_GO) { navigate(binding.address.text.toString()); true } else false
        }
        binding.startSearch.setOnEditorActionListener { _, _, _ -> navigate(binding.startSearch.text.toString()); true }
        binding.reload.setOnClickListener { if (current.progress < 100) current.web.stopLoading() else current.web.reload() }
        binding.back.setOnClickListener { backPage() }
        binding.forward.setOnClickListener { if (current.web.canGoForward()) current.web.goForward() }
        binding.home.setOnClickListener { current.go("about:blank") }
        binding.tabs.setOnClickListener { showTabs() }
        binding.menu.setOnClickListener { menu() }
        binding.security.setOnClickListener { notice(if (current.url.startsWith("https:")) "HTTPS connection" else "Connection is not encrypted") }
        binding.blocked.setOnClickListener { FilterUi(this).show() }
        val saved = store.restore()
        if (saved.isEmpty()) newTab() else {
            saved.forEach { newTab(it) }
            select(tabs[store.selected.coerceIn(tabs.indices)])
        }
        handleIntent(intent)
        if (Build.VERSION.SDK_INT >= 33) onBackInvokedDispatcher.registerOnBackInvokedCallback(0) { backPage() }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handleIntent(intent) }
    private fun handleIntent(intent: Intent) {
        if (intent.getBooleanExtra("downloads", false)) DownloadsUi(this).show()
        val target = intent.dataString ?: intent.getStringExtra(android.app.SearchManager.QUERY)
        if (!target.isNullOrBlank()) navigate(target)
    }

    fun newTab(url: String = "about:blank", privateTab: Boolean = false): BrowserTab {
        val tab = BrowserTab(this, privateTab)
        tabs.add(tab)
        select(tab)
        tab.go(url)
        return tab
    }

    fun select(tab: BrowserTab) {
        elementPicker.close()
        binding.webContainer.removeAllViews()
        current = tab
        binding.webContainer.addView(tab.web)
        binding.address.clearFocus()
        refresh(tab)
    }

    fun close(tab: BrowserTab) {
        val index = tabs.indexOf(tab)
        tabs.remove(tab)
        binding.webContainer.removeView(tab.web)
        elementPicker.close()
        tab.destroy()
        if (tabs.isEmpty()) newTab() else if (current === tab) select(tabs[index.coerceAtMost(tabs.lastIndex)])
        refresh(current)
        persist()
    }

    fun persist() {
        if (!::current.isInitialized) return
        val normal = tabs.filterNot { it.privateTab }
        store.save(normal.map { it.url }, normal.indexOf(current).coerceAtLeast(0))
    }

    override fun onPause() { persist(); super.onPause() }

    fun refresh(tab: BrowserTab) {
        if (!::current.isInitialized || current !== tab) return
        if (!binding.address.hasFocus()) binding.address.setText(if (tab.url == "about:blank") "" else tab.url)
        binding.startPage.visibility = if (tab.url == "about:blank") View.VISIBLE else View.GONE
        binding.progress.progress = tab.progress
        binding.progress.alpha = if (tab.progress == 100) 0f else 1f
        binding.reload.text = if (tab.progress == 100) "↻" else "×"
        binding.security.text = if (tab.url.startsWith("https:")) "▣" else "ⓘ"
        binding.tabs.text = tabs.size.toString()
        binding.blocked.text = tab.blocked.get().toString()
        binding.blocked.visibility = if (tab.blocked.get() > 0) View.VISIBLE else View.GONE
        binding.back.alpha = if (tab.web.canGoBack()) 1f else .4f
        binding.forward.alpha = if (tab.web.canGoForward()) 1f else .4f
    }

    fun navigate(value: String) {
        val input = value.trim()
        if (input.isEmpty()) return
        val target = when {
            Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(input) -> input
            !input.contains(' ') && (input.contains('.') || input.startsWith("localhost")) -> "http://$input"
            else -> store.text("search", "https://www.google.com/search?q=%s").replace("%s", Uri.encode(input))
        }
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(binding.address.windowToken, 0)
        binding.address.clearFocus()
        binding.startSearch.clearFocus()
        current.go(target)
    }

    fun notice(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    fun external(url: String) {
        if (!store.flag("external")) { notice("Opening other apps is disabled"); return }
        runCatching {
            val intent = if (url.startsWith("intent:")) Intent.parseUri(url, Intent.URI_INTENT_SCHEME) else Intent(Intent.ACTION_VIEW, Uri.parse(url))
            intent.component = null
            intent.selector = null
            intent.addCategory(Intent.CATEGORY_BROWSABLE)
            startActivity(intent)
        }.onFailure { notice("No app can open this link") }
    }

    fun offerHttp(tab: BrowserTab, url: String) {
        if (tab !== current) return
        AlertDialog.Builder(this).setTitle("HTTPS unavailable").setMessage("Open the unencrypted HTTP page?")
            .setNegativeButton("Cancel", null).setPositiveButton("Open HTTP") { _, _ -> tab.go(url, false) }.show()
    }
    private fun backPage() {
        when { fullView != null -> exitFullscreen(); current.web.canGoBack() -> current.web.goBack()
            current.url != "about:blank" -> current.go("about:blank"); tabs.size > 1 -> close(current)
            else -> finish() }
    }
    @Deprecated("Use OnBackInvokedDispatcher on newer Android")
    override fun onBackPressed() = backPage()

    fun fullscreen(view: View, callback: WebChromeClient.CustomViewCallback) {
        fullView?.let { exitFullscreen() }
        fullView = view
        fullCallback = callback
        binding.addressRow.visibility = View.GONE
        binding.bottomBar.visibility = View.GONE
        binding.content.addView(view, FrameLayout.LayoutParams(-1, -1))
        if (current.media.enabled) {
            fullDownload = TextView(this).apply {
                text = "↓"; textSize = 18f; gravity = android.view.Gravity.CENTER
                setBackgroundColor(0xff182c2d.toInt()); setTextColor(-1)
                setOnClickListener { current.media.selectLast() }
            }
            binding.content.addView(fullDownload, FrameLayout.LayoutParams((32 * dp).toInt(), (32 * dp).toInt(), android.view.Gravity.TOP or android.view.Gravity.END))
            refreshMediaOverlay(current)
        }
        window.decorView.systemUiVisibility = 5894
    }
    fun refreshMediaOverlay(tab: BrowserTab) {
        if (::current.isInitialized && current === tab) fullDownload?.visibility = if (tab.media.isPlaying) View.VISIBLE else View.GONE
    }
    fun exitFullscreen() {
        fullView?.let { binding.content.removeView(it) }
        fullDownload?.let { binding.content.removeView(it) }; fullDownload = null
        fullView = null
        fullCallback?.onCustomViewHidden()
        fullCallback = null
        binding.addressRow.visibility = View.VISIBLE
        binding.bottomBar.visibility = View.VISIBLE
        window.decorView.systemUiVisibility = 0
    }

    private fun showTabs() {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val dialog = AlertDialog.Builder(this).setTitle("Tabs").setView(ScrollView(this).apply { addView(panel) })
            .setPositiveButton("New tab") { _, _ -> newTab() }.create()
        tabs.toList().forEach { tab ->
            val row = LinearLayout(this)
            row.addView(Button(this).apply { text = tab.title; setOnClickListener { select(tab); dialog.dismiss() } }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(Button(this).apply { text = "×"; setOnClickListener { close(tab); dialog.dismiss(); showTabs() } })
            panel.addView(row)
        }
        dialog.show()
    }

    fun menu() {
        val actions = listOf<Pair<String, () -> Unit>>(
            "Block element" to { elementPicker.start() }, "Blocked elements" to { elementPicker.manage() },
            "Filters" to { FilterUi(this).show() }, "Site options" to { siteOptions() },
            "Downloads" to { DownloadsUi(this).show() },
            "Media" to { current.media.selectLast() },
            "New tab" to { newTab() }, "Find" to { findPage() }, "Desktop" to { current.toggleDesktop() },
            "Share" to { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, current.url), "Share link")) },
            "Copy link" to { (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Link", current.url)); notice("Copied") },
            "Theme" to { chooseTheme() }
        )
        grid("Menu", actions)
    }
    private fun siteOptions() {
        val host = AdBlocker.host(current.url)
        if (host.isBlank()) { notice("Open a web page first"); return }
        val keys = arrayOf("adOff", "darkOff", "desktop")
        val values = keys.map { store.flag("site:$host:$it") }.toBooleanArray()
        AlertDialog.Builder(this).setTitle(host).setMultiChoiceItems(arrayOf("Disable ad blocking", "Disable dark content", "Desktop mode"), values) { _, index, checked -> values[index] = checked }
            .setPositiveButton("Save") { _, _ ->
                keys.forEachIndexed { i, key -> store.put("site:$host:$key", values[i]) }
                if (current.desktop != values[2]) current.toggleDesktop() else current.web.reload()
            }.setNegativeButton("Cancel", null).show()
    }
    fun downloadMedia(detector: MediaDetector, selection: MediaSelection) {
        withDownloadPermission {
            val refresh = refreshDownload
            refreshDownload = null
            if (selection.quality.resource.kind == MediaKind.BLOB) Downloads.blob(detector, selection, refresh)
            else Downloads.enqueue(TransferSpec.from(selection), refresh)
            notice("Download queued")
        }
    }
    fun downloadFile(tab: BrowserTab, url: String, agent: String, disposition: String, mime: String, size: Long) {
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
    private fun withDownloadPermission(action: () -> Unit) {
        if (Build.VERSION.SDK_INT <= 28 && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            pendingDownload = action
            requestPermissions(arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE), 920)
        } else {
            action()
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 921)
        }
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 920) {
            if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) pendingDownload?.invoke()
            else notice("Storage permission is required")
            pendingDownload = null
        }
    }

    fun grid(title: String, actions: List<Pair<String, () -> Unit>>) {
        val sheet = GridLayout(this).apply { columnCount = 3; setPadding(8, 8, 8, 8) }
        val dialog = AlertDialog.Builder(this).setTitle(title).setView(sheet).create()
        actions.forEach { (label, action) ->
            sheet.addView(Button(this).apply { text = label; isAllCaps = false; setOnClickListener { dialog.dismiss(); action() } },
                GridLayout.LayoutParams().apply { width = 0; columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f) })
        }
        dialog.show()
    }

    private fun findPage() {
        val input = EditText(this).apply { hint = "Find in page" }
        val dialog = AlertDialog.Builder(this).setTitle("Find in page").setView(input)
            .setPositiveButton("Next", null).setNeutralButton("Previous", null)
            .setNegativeButton("Close") { _, _ -> current.web.clearMatches() }.create()
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { current.web.findAllAsync(s.toString()) }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        dialog.show()
        dialog.getButton(-1).setOnClickListener { current.web.findNext(true) }
        dialog.getButton(-3).setOnClickListener { current.web.findNext(false) }
    }
    private fun chooseTheme() {
        val themes = arrayOf("system", "light", "dark")
        AlertDialog.Builder(this).setTitle("Theme").setSingleChoiceItems(themes, themes.indexOf(store.text("theme", "system"))) { d, i ->
            store.put("theme", themes[i]); persist(); d.dismiss(); recreate()
        }.show()
    }
}
