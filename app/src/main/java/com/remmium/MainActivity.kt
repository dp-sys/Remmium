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

open class MainActivity : Activity() {
    open val privateWindow = false
    lateinit var binding: ActivityMainBinding
    lateinit var store: BrowserStore
    val tabs = mutableListOf<BrowserTab>()
    lateinit var current: BrowserTab
    private var fullView: View? = null
    private var fullCallback: WebChromeClient.CustomViewCallback? = null
    private var fullDownload: View? = null
    var refreshDownload: Long? = null
    internal var pendingDownload: (() -> Unit)? = null
    lateinit var elementPicker: ElementPicker
    lateinit var privacy: PrivateSession
    lateinit var sitePermissions: SitePermissions
    lateinit var library: LibraryDb
    lateinit var libraryUi: LibraryUi
    lateinit var backup: BackupUi
    var darkTheme = false
        private set
    val dp get() = resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        store = BrowserStore(this)
        BrowserContent.configureLocale(store.flag("english", true))
        Downloads.init(this, !privateWindow)
        AdBlocker.init(this, !privateWindow)
        val dark = when (store.text("theme", "system")) {
            "dark" -> true
            "light" -> false
            else -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        }
        setTheme(if (dark) R.style.AppThemeDark else R.style.AppTheme)
        darkTheme = dark
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        elementPicker = ElementPicker(this)
        privacy = PrivateSession(this)
        sitePermissions = SitePermissions(this)
        library = LibraryDb(this)
        libraryUi = LibraryUi(this)
        backup = BackupUi(this)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE) && WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_SHOULD_INTERCEPT_REQUEST)) {
            ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(object : ServiceWorkerClientCompat() {
                override fun shouldInterceptRequest(request: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse? {
                    val tab = if (::current.isInitialized && !isDestroyed) current else null
                    val referer = request.requestHeaders.entries.firstOrNull { it.key.equals("referer", true) }?.value.orEmpty()
                    val related = tab != null && AdBlocker.host(referer) == AdBlocker.host(tab.url)
                    if (AdBlocker.blocked(request, if (related) tab!!.url else "")) { if (related) tab!!.recordBlocked(); return AdBlocker.empty() }
                    if (related) tab!!.media.sniff(request)
                    return null
                }
            })
        }
        binding.root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val safe = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout() or android.view.WindowInsets.Type.ime())
                v.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            } else v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            insets
        }
        window.decorView.systemUiVisibility = if (dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        binding.address.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_GO) { navigate(binding.address.text.toString()); true } else false
        }
        binding.address.setOnItemClickListener { _, _, _, _ -> navigate(binding.address.text.toString()) }
        binding.startSearch.setOnEditorActionListener { _, _, _ -> navigate(binding.startSearch.text.toString()); true }
        binding.reload.setOnClickListener { if (current.progress < 100) current.web.stopLoading() else current.web.reload() }
        binding.back.setOnClickListener { backPage() }
        binding.forward.setOnClickListener { if (current.web.canGoForward()) current.web.goForward() }
        binding.home.setOnClickListener { current.go("about:blank") }
        binding.tabs.setOnClickListener { showTabs() }
        binding.menu.setOnClickListener { menu() }
        binding.security.setOnClickListener { notice(if (current.secure) "Verified HTTPS connection" else "Connection is not verified as secure") }
        binding.blocked.setOnClickListener { FilterUi(this).show() }
        val saved = if (privateWindow) emptyList() else store.restore()
        val selected = store.selected
        if (saved.isEmpty()) newTab() else {
            saved.forEach { newTab(it) }
            select(tabs[selected.coerceIn(tabs.indices)])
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

    fun newTab(url: String = "about:blank", privateTab: Boolean = false, load: Boolean = true): BrowserTab {
        val tab = BrowserTab(this, privateTab || privateWindow)
        tabs.add(tab)
        select(tab)
        if (load) tab.go(url)
        return tab
    }

    fun select(tab: BrowserTab) {
        elementPicker.close()
        if (::current.isInitialized) current.web.onPause()
        binding.webContainer.removeAllViews()
        if (!tab.privateTab && privacy.restrictedMode) {
            val old = tabs.filter { it.privateTab }
            tabs.removeAll(old.toSet()); old.forEach { it.destroy() }
            privacy.clearIfEnded()
        }
        current = tab
        privacy.selected(tab)
        binding.webContainer.addView(tab.web)
        tab.web.onResume()
        binding.address.clearFocus()
        updateSuggestions()
        libraryUi.renderShortcuts()
        refresh(tab)
    }

    fun close(tab: BrowserTab) {
        val index = tabs.indexOf(tab)
        tabs.remove(tab)
        binding.webContainer.removeView(tab.web)
        elementPicker.close()
        tab.destroy()
        privacy.clearIfEnded()
        if (tabs.none { it.privateTab }) sitePermissions.clearPrivate()
        if (tabs.isEmpty()) { if (privateWindow) { finish(); return } else newTab() }
        else if (current === tab) { current = tabs[index.coerceAtMost(tabs.lastIndex)]; select(current) }
        refresh(current)
        persist()
    }

    fun persist() {
        if (!::current.isInitialized || privateWindow) return
        val normal = tabs.filterNot { it.privateTab }
        store.save(normal.map { it.url }, normal.indexOf(current).coerceAtLeast(0))
    }

    override fun onPause() { persist(); super.onPause() }
    override fun onResume() { super.onResume(); if (::store.isInitialized && !privateWindow) Downloads.schedule() }
    override fun onDestroy() {
        elementPicker.close()
        binding.webContainer.removeAllViews()
        tabs.forEach { it.destroy() }; tabs.clear()
        privacy.clearIfEnded()
        backup.close()
        if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE) && WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_SHOULD_INTERCEPT_REQUEST))
            ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(null)
        library.close()
        super.onDestroy()
    }

    fun updateSuggestions() {
        val privateTab = current.privateTab
        binding.address.dismissDropDown()
        binding.address.setAdapter(if (privateTab) null else ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, library.suggestions()))
        binding.address.imeOptions = EditorInfo.IME_ACTION_GO or if (privateTab) EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING else 0
        binding.startSearch.imeOptions = EditorInfo.IME_ACTION_SEARCH or if (privateTab) EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING else 0
        binding.address.importantForAutofill = if (privateTab) View.IMPORTANT_FOR_AUTOFILL_NO else View.IMPORTANT_FOR_AUTOFILL_AUTO
        binding.startSearch.importantForAutofill = binding.address.importantForAutofill
    }

    fun refresh(tab: BrowserTab) {
        if (!::current.isInitialized || current !== tab) return
        if (!binding.address.hasFocus()) binding.address.setText(if (tab.url == "about:blank") "" else tab.url)
        binding.startPage.visibility = if (tab.url == "about:blank") View.VISIBLE else View.GONE
        binding.progress.progress = tab.progress
        binding.progress.alpha = if (tab.progress == 100) 0f else 1f
        binding.reload.text = if (tab.progress == 100) "↻" else "×"
        binding.security.text = if (tab.privateTab) "◈" else if (tab.secure) "▣" else "ⓘ"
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
            intent.flags = 0
            intent.clipData = null
            intent.action = Intent.ACTION_VIEW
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
        binding.progress.visibility = View.GONE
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
        if (Build.VERSION.SDK_INT >= 30) window.insetsController?.apply {
            systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(android.view.WindowInsets.Type.systemBars())
        } else window.decorView.systemUiVisibility = 5894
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
        binding.progress.visibility = View.VISIBLE
        binding.bottomBar.visibility = View.VISIBLE
        if (Build.VERSION.SDK_INT >= 30) window.insetsController?.show(android.view.WindowInsets.Type.systemBars())
        window.decorView.systemUiVisibility = if (darkTheme) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    }

    private fun showTabs() {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val dialog = AlertDialog.Builder(this).setTitle("Tabs").setView(ScrollView(this).apply { addView(panel) })
            .setPositiveButton("New tab") { _, _ -> newTab() }.setNeutralButton("Private tab") { _, _ -> privacy.open() }.create()
        tabs.toList().forEach { tab ->
            val row = LinearLayout(this)
            row.addView(Button(this).apply { text = (if (tab.privateTab) "◈ " else "") + tab.title; setOnClickListener { select(tab); dialog.dismiss() } }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(Button(this).apply { text = "×"; setOnClickListener { close(tab); dialog.dismiss(); showTabs() } })
            panel.addView(row)
        }
        dialog.show()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        sitePermissions.permissionResult(requestCode, grantResults)
        if (requestCode == 920) {
            if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) pendingDownload?.invoke()
            else notice("Storage permission is required")
            pendingDownload = null
        }
    }
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        sitePermissions.activityResult(requestCode, resultCode, data)
        backup.result(requestCode, resultCode, data)
        if (requestCode == 940 && resultCode == RESULT_OK) data?.getStringExtra("qr")?.let { navigate(it) }
    }

}
