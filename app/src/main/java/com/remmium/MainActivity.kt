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
    private var lastNormal: BrowserTab? = null
    private var lastIncognito: BrowserTab? = null
    var otherModeCount = 0
        private set
    private data class RetainedIncognito(val urls: List<String>, val selected: Int, val active: Boolean, val session: PrivateSession.State?, val otherCount: Int)
    private var retainingIncognito = false
    private var fullView: View? = null
    private var fullCallback: WebChromeClient.CustomViewCallback? = null
    private var fullDownload: View? = null
    var refreshDownload: Long? = null
    internal var pendingFileRefresh: Pair<Long, BrowserTab>? = null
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

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        val night = when (BrowserStore(newBase).text("theme", "system")) {
            "dark" -> Configuration.UI_MODE_NIGHT_YES
            "light" -> Configuration.UI_MODE_NIGHT_NO
            else -> return
        }
        applyOverrideConfiguration(Configuration().apply { uiMode = night })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val retained = lastNonConfigurationInstance as? RetainedIncognito
        otherModeCount = retained?.otherCount ?: 0
        store = BrowserStore(this)
        // The previous off-by-default switch prevented dark content from following the theme.
        if (!store.flag("darkThemeMigrated")) {
            store.prefs.edit().putBoolean("darkContent", true).putBoolean("darkThemeMigrated", true).apply()
        }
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
        privacy = PrivateSession(this, retained?.session)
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
                    if (AdBlocker.blocked(request, if (related) tab!!.url else "") { site -> if (related) tab!!.siteFlag(site, "adOff") else store.flag("site:$site:adOff") }) { if (related) tab!!.recordBlocked(); return AdBlocker.empty() }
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
        binding.startQr.setOnClickListener { startActivityForResult(Intent(this, QrActivity::class.java), 940) }
        binding.security.setOnClickListener { notice((if (current.privateTab) "Incognito · " else "") + if (current.secure) "Verified HTTPS connection" else "Connection is not verified as secure") }
        binding.blocked.setOnClickListener { FilterUi(this).show() }
        val saved = if (privateWindow) emptyList() else store.restore()
        val selected = store.selected
        if (privateWindow && !retained?.urls.isNullOrEmpty()) {
            retained!!.urls.forEach { newTab(it, privateTab = true) }
            select(tabs[retained.selected.coerceIn(tabs.indices)])
        } else if (saved.isEmpty()) newTab(privateTab = privateWindow) else {
            saved.forEach { newTab(it, privateTab = false) }
            select(tabs[selected.coerceIn(tabs.indices)])
        }
        if (!privateWindow && retained != null && retained.urls.isNotEmpty()) {
            val restored = retained.urls.map { newTab(it, privateTab = true, background = true) }
            lastIncognito = restored[retained.selected.coerceIn(restored.indices)]
            if (retained.active) select(lastIncognito!!)
        }
        if (retained == null) handleIntent(intent, true)
        if (Build.VERSION.SDK_INT >= 33) onBackInvokedDispatcher.registerOnBackInvokedCallback(0) { backPage() }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handleIntent(intent) }
    private fun handleIntent(intent: Intent, initial: Boolean = false) {
        if (intent.hasExtra("otherModeCount")) otherModeCount = intent.getIntExtra("otherModeCount", 0)
        if (privateWindow && intent.getBooleanExtra("newIncognito", false)) {
            val url = intent.getStringExtra("incognitoUrl") ?: "about:blank"
            if (initial) current.go(url) else newTab(url, privateTab = true)
        }
        if (privateWindow && intent.getBooleanExtra("closeIncognito", false)) { closeAllIncognito(); return }
        if (intent.getBooleanExtra("showTabSets", false)) showTabs()
        if (intent.getBooleanExtra("downloads", false)) DownloadsUi(this).show()
        val target = intent.dataString ?: intent.getStringExtra(android.app.SearchManager.QUERY)
        if (!target.isNullOrBlank()) navigate(target)
    }

    fun newTab(url: String = "about:blank", privateTab: Boolean = currentPrivateMode(), load: Boolean = true, background: Boolean = false, sourcePage: String = ""): BrowserTab {
        val tab = BrowserTab(this, privateTab || privateWindow)
        tabs.add(tab)
        if (!background || !::current.isInitialized) select(tab)
        if (load) tab.go(url, sourcePage = sourcePage)
        if (background) { tab.web.onPause(); refresh(current) }
        persist()
        return tab
    }

    private fun currentPrivateMode() = privateWindow || (::current.isInitialized && current.privateTab)
    fun modeCount(privateMode: Boolean) = if (privacy.separateWindow && privateMode || privateWindow && !privateMode) otherModeCount else tabs.count { it.privateTab == privateMode }
    fun lastTab(privateMode: Boolean) = (if (privateMode) lastIncognito else lastNormal)?.takeIf { it in tabs } ?: tabs.lastOrNull { it.privateTab == privateMode }

    fun select(tab: BrowserTab) {
        elementPicker.close()
        if (::current.isInitialized && current in tabs) {
            if (fullView != null) exitFullscreen()
            if (current !== tab && privacy.restrictedMode && current.privateTab) current.web.stopLoading()
            current.web.onPause()
        }
        binding.webContainer.removeAllViews()
        current = tab
        if (tab.privateTab) lastIncognito = tab else lastNormal = tab
        privacy.selected(tab)
        binding.webContainer.addView(tab.web)
        tab.web.onResume()
        binding.address.clearFocus()
        updateSuggestions()
        libraryUi.renderShortcuts()
        refresh(tab)
    }

    fun close(tab: BrowserTab) {
        if (tab !in tabs) return
        val wasCurrent = current === tab
        if (wasCurrent && fullView != null) exitFullscreen()
        tabs.remove(tab)
        binding.webContainer.removeView(tab.web)
        elementPicker.close()
        if (privateWindow && tabs.isEmpty()) tab.web.clearCache(true)
        tab.destroy()
        if (lastNormal === tab) lastNormal = null
        if (lastIncognito === tab) lastIncognito = null
        privacy.clearIfEnded()
        if (tabs.none { it.privateTab }) sitePermissions.clearPrivate()
        if (wasCurrent) {
            val next = lastTab(tab.privateTab) ?: if (tab.privateTab) lastTab(false) else null
            if (next != null) { current = next; select(next) }
            else if (privateWindow) { privacy.returnNormal(true); return }
            else newTab(privateTab = false)
        }
        refresh(current)
        persist()
    }

    fun closeAllIncognito() {
        val privateTabs = tabs.filter { it.privateTab }
        if (privateTabs.isEmpty()) return
        if (current.privateTab && fullView != null) exitFullscreen()
        if (privateWindow) privateTabs.first().web.clearCache(true)
        val previous = current
        privateTabs.forEach { binding.webContainer.removeView(it.web); it.destroy(); tabs.remove(it) }
        lastIncognito = null
        privacy.clearIfEnded(); sitePermissions.clearPrivate()
        if (privateWindow) { privacy.returnNormal(true); return }
        if (previous.privateTab) {
            val next = lastTab(false)
            if (next != null) { current = next; select(next) } else newTab(privateTab = false)
        }
        refresh(current); persist()
    }

    fun persist() {
        if (!::current.isInitialized || privateWindow) return
        val normal = tabs.filterNot { it.privateTab }
        store.save(normal.map { it.url }, normal.indexOf(lastNormal ?: current).coerceAtLeast(0))
    }

    override fun onPause() { persist(); super.onPause() }
    override fun onResume() { super.onResume(); if (::store.isInitialized && !privateWindow) Downloads.schedule() }
    override fun onRetainNonConfigurationInstance(): Any {
        val privateTabs = if (privacy.restrictedMode) emptyList() else tabs.filter { it.privateTab }
        retainingIncognito = privateTabs.isNotEmpty()
        return RetainedIncognito(privateTabs.map { it.url }, privateTabs.indexOf(lastIncognito).coerceAtLeast(0), current.privateTab, privacy.retainedState().takeIf { retainingIncognito }, otherModeCount)
    }
    override fun onDestroy() {
        elementPicker.close()
        binding.webContainer.removeAllViews()
        tabs.forEach { it.destroy() }; tabs.clear()
        if (!retainingIncognito) privacy.clearIfEnded()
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
        binding.reload.setImageResource(if (tab.progress == 100) R.drawable.ic_reload else R.drawable.ic_close)
        binding.security.setImageResource(if (tab.privateTab) R.drawable.ic_incognito else if (tab.secure) R.drawable.ic_lock else if (tab.url == "about:blank") R.drawable.ic_search else R.drawable.ic_info)
        binding.security.setColorFilter(uiColor(if (tab.privateTab) R.attr.uiIncognito else R.attr.uiText))
        binding.security.contentDescription = if (tab.privateTab) "Incognito connection security" else "Connection security"
        binding.tabCount.text = modeCount(tab.privateTab).toString()
        val tabColor = uiColor(if (tab.privateTab) R.attr.uiIncognito else R.attr.uiText)
        binding.tabCount.setTextColor(tabColor)
        binding.tabCount.background = Ui.rounded(this, android.graphics.Color.TRANSPARENT, 6, tabColor)
        binding.tabs.contentDescription = "${if (tab.privateTab) "Incognito" else "Normal"} tabs (${modeCount(tab.privateTab)})"
        binding.startQr.visibility = if (tab.url == "about:blank") View.VISIBLE else View.GONE
        binding.address.hint = if (tab.privateTab) "Incognito · Search or enter URL" else "Search or enter URL"
        binding.blocked.text = tab.blocked.get().toString()
        binding.blocked.visibility = if (tab.blocked.get() > 0) View.VISIBLE else View.GONE
        binding.back.alpha = if (tab.web.canGoBack()) 1f else .4f
        binding.forward.alpha = if (tab.web.canGoForward()) 1f else .4f
    }

    private fun backPage() {
        when { fullView != null -> exitFullscreen(); current.web.canGoBack() -> current.web.goBack()
            current.url != "about:blank" -> current.go("about:blank"); tabs.size > 1 || current.privateTab -> close(current)
            else -> finish() }
    }
    @Deprecated("Use OnBackInvokedDispatcher on newer Android")
    override fun onBackPressed() = backPage()

    fun fullscreen(view: View, callback: WebChromeClient.CustomViewCallback) {
        fullView?.let { exitFullscreen() }
        fullView = view
        fullCallback = callback
        current.media.fullscreen(true)
        binding.addressRow.visibility = View.GONE
        binding.progress.visibility = View.GONE
        binding.bottomBar.visibility = View.GONE
        binding.content.addView(view, FrameLayout.LayoutParams(-1, -1))
        if (current.media.enabled) {
            fullDownload = Ui.iconButton(this, R.drawable.ic_download, "Download video", android.graphics.Color.WHITE) { current.media.selectLast() }.apply {
                background = Ui.rounded(this@MainActivity, 0xcc202632.toInt(), 8)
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
        if (::current.isInitialized && current === tab) fullDownload?.visibility = if (tab.media.hasPlayedVideo) View.VISIBLE else View.GONE
    }
    fun exitFullscreen() {
        if (::current.isInitialized) current.media.fullscreen(false)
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

    fun showTabs() = TabSets(this).show()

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
        DownloadFolder.result(this, requestCode, resultCode, data)
        if (requestCode == 940 && resultCode == RESULT_OK) data?.getStringExtra("qr")?.let { navigate(it) }
    }

}
