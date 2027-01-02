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
    internal val tabStates by lazy { TabStateStore(this) }
    internal val historyRetention by lazy { HistoryRetentionControl(this) }
    val tabs = mutableListOf<BrowserTab>()
    private val closedTabs = mutableListOf<SavedTab>()
    lateinit var current: BrowserTab
    private var lastNormal: BrowserTab? = null
    private var lastIncognito: BrowserTab? = null
    var otherModeCount = 0
        private set
    private data class RetainedTask(val privateTabs: TaskTabs.PrivateTabs?, val otherCount: Int)
    private var retainingIncognito = false
    private var foreground = false
    private var updateAppOpened = true
    internal val isForeground get() = foreground
    internal val incognitoLock by lazy { IncognitoLock(this) }
    internal val updates by lazy { AppUpdater(this) }
    internal fun hasPrivateSelection() = ::current.isInitialized && current.privateTab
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
        LauncherIcons.captureLegacy(newBase)
        val night = when (BrowserStore(newBase).text("theme", "system")) {
            "dark" -> Configuration.UI_MODE_NIGHT_YES
            "light" -> Configuration.UI_MODE_NIGHT_NO
            else -> return
        }
        applyOverrideConfiguration(Configuration().apply { uiMode = night })
    }

    private var backgroundAt = 0L
    private var profileLocked = false
    private var profilePrompt = false
    internal var browserReady = false
        private set
    private var pendingProfileIntent: Intent? = null
    internal fun profileProtected() = Profiles(this).get(ProfileStorage.id(this)).protected
    internal fun profileNeedsUnlock() = profileLocked
    private fun chooserIntent(switching: Boolean, manage: Boolean = false) =
        Intent(this, ProfileActivity::class.java).putExtra("manage", manage).putExtra("switch", switching)
            .putExtra("sourcePid", android.os.Process.myPid())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)

    private fun reportProfileLaunch(request: Intent, success: Boolean, message: String = "", unsupported: Boolean = false) {
        val token = request.getStringExtra("profileLaunchToken") ?: return
        request.removeExtra("profileLaunchToken")
        sendBroadcast(Intent(PROFILE_OPEN_RESULT).setPackage(packageName).putExtra("token", token)
            .putExtra("success", success).putExtra("message", message).putExtra("unsupported", unsupported))
    }

    private fun profileStartupFailed(message: String, unsupported: Boolean = false) {
        browserReady = false
        if (intent.hasExtra("profileLaunchToken")) {
            reportProfileLaunch(intent, false, message, unsupported)
            finish()
        } else {
            if (unsupported) Profiles(this).markUnsupported()
            val alert = AlertDialog.Builder(this).setTitle("WebView unavailable").setMessage(message)
                .setPositiveButton("Close") { _, _ -> finish() }.setOnCancelListener { finish() }.create()
            alert.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            alert.show()
        }
    }

    internal fun switchProfiles(manage: Boolean = false) {
        if (::current.isInitialized) {
            tabStates.save(current); persist()
            library.ordered { }
            if (!privateWindow) android.webkit.CookieManager.getInstance().flush()
        }
        startActivity(chooserIntent(!manage, manage))
    }

    override fun onCreate(state: Bundle?) {
        val approved = intent.getBooleanExtra("profileApproved", false)
        val staleProcess = ProfileStorage.id(this) != Profiles(this).active
        val savedInstanceState = state?.takeIf { it.getString("profileId") == ProfileStorage.id(this) }
        if (approved && (staleProcess || intent.getStringExtra("profileId") != ProfileStorage.id(this))) {
            super.onCreate(null)
            profileStartupFailed("The browser process did not restart. Try switching again.")
            return
        }
        if (staleProcess && privateWindow) { super.onCreate(null); finish(); return }
        if (!privateWindow && (staleProcess || !approved && savedInstanceState == null && !intent.hasExtra("otherModeCount"))) {
            super.onCreate(null)
            startActivity(chooserIntent(staleProcess || intent.getBooleanExtra("profileSwitch", false)).setData(intent.data)
                .putExtra("originalAction", intent.action).putExtra(android.app.SearchManager.QUERY, intent.getStringExtra(android.app.SearchManager.QUERY))
                .putExtra("downloads", intent.getBooleanExtra("downloads", false)).putExtra("forceRestart", staleProcess))
            finish()
            return
        }
        intent.removeExtra("profileApproved")
        val isolation = runCatching { ProfileStorage.configure(this, privateWindow) }
        if (isolation.isFailure || intent.getBooleanExtra("privateStartupFailed", false)) {
            isolation.exceptionOrNull()?.let { android.util.Log.w("RemmiumProfiles", "WebView isolation setup failed", it) }
            super.onCreate(null)
            profileStartupFailed(if (ProfileStorage.id(this) == "main" && !privateWindow) "Android System WebView is unavailable. Update WebView and try again." else PROFILE_UNSUPPORTED,
                unsupported = ProfileStorage.id(this) != "main" && !privateWindow)
            return
        }
        profileLocked = profileProtected() && !approved
        if (profileProtected()) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!profileProtected())

        val retained = lastNonConfigurationInstance as? RetainedTask
        val privateTabs = retained?.privateTabs ?: TaskTabs.restore(this, savedInstanceState)
        if (privateTabs == null) TaskTabs.clear(this)
        otherModeCount = retained?.otherCount ?: savedInstanceState?.getInt("otherModeCount") ?: 0
        store = BrowserStore(this)
        if (!privateWindow) LauncherIcons.restore(this)
        if (!privateWindow && !store.prefs.contains(HistoryRetention.CONFIRMED) &&
            !getDatabasePath(ProfileStorage.name(this, "library.db")).exists() && !store.prefs.contains("tabs")) store.put(HistoryRetention.CONFIRMED, true)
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
        try {
            initializeBrowser(savedInstanceState, retained, privateTabs)
            browserReady = true
        } catch (error: RuntimeException) {
            if (!intent.hasExtra("profileLaunchToken") && !privateWindow && ProfileStorage.id(this) == "main") throw error
            android.util.Log.w("RemmiumProfiles", "Browser startup failed", error)
            profileStartupFailed(if (ProfileStorage.id(this) == "main" && !privateWindow) "Android System WebView could not start. Update WebView and try again." else PROFILE_UNSUPPORTED)
        } catch (error: LinkageError) {
            android.util.Log.w("RemmiumProfiles", "WebView provider startup failed", error)
            profileStartupFailed(PROFILE_UNSUPPORTED, unsupported = ProfileStorage.id(this) != "main" && !privateWindow)
        }
    }

    private fun initializeBrowser(savedInstanceState: Bundle?, retained: RetainedTask?, privateTabs: TaskTabs.PrivateTabs?) {
        val dark = darkTheme
        binding = ActivityMainBinding.inflate(layoutInflater)
        // The address and search boxes can contain private URLs or queries.
        binding.address.isSaveEnabled = false
        binding.startSearch.isSaveEnabled = false
        setContentView(binding.root)
        elementPicker = ElementPicker(this)
        privacy = PrivateSession(this, privateTabs?.session)
        if (!privateWindow && (!privacy.separateWindow || savedInstanceState == null && retained == null && !intent.hasExtra("otherModeCount")))
            Downloads.endAbandonedPrivateSessions(privateTabs?.session?.downloadSession)
        sitePermissions = SitePermissions(this)
        library = LibraryDb.get(this)
        libraryUi = LibraryUi(this)
        backup = BackupUi(this)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE) && WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_SHOULD_INTERCEPT_REQUEST)) {
            ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(object : ServiceWorkerClientCompat() {
                override fun shouldInterceptRequest(request: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse? {
                    val tab = if (::current.isInitialized && !isDestroyed) current else null
                    val referer = request.requestHeaders.entries.firstOrNull { it.key.equals("referer", true) }?.value.orEmpty()
                    val related = tab != null && AdBlocker.host(referer) == AdBlocker.host(tab.url)
                    if (AdBlocker.blocked(request, if (related) tab!!.url else "") { site -> if (related) tab!!.siteFlag(site, "adOff") else store.flag("site:$site:adOff") }) { if (related) tab!!.recordBlocked(); return AdBlocker.empty() }
                    if (related) tab!!.sniff(request)
                    return null
                }
            })
        }
        Ui.insets(binding.root)
        window.decorView.systemUiVisibility = if (dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        binding.address.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_GO) { navigate(binding.address.text.toString()); true } else false
        }
        binding.address.setOnItemClickListener { parent, _, position, _ -> navigateSuggestion(parent.getItemAtPosition(position) as LibraryEntry) }
        binding.address.setOnFocusChangeListener { _, focused ->
            if (::current.isInitialized) {
                if (focused) setSuggestions(binding.address) else cancelSuggestions(binding.address)
                renderAddress(focused)
            }
        }
        binding.startSearch.setOnEditorActionListener { _, _, _ -> navigate(binding.startSearch.text.toString()); true }
        binding.startSearch.setOnItemClickListener { parent, _, position, _ -> navigateSuggestion(parent.getItemAtPosition(position) as LibraryEntry) }
        binding.startSearch.setOnFocusChangeListener { _, focused ->
            if (focused) setSuggestions(binding.startSearch) else cancelSuggestions(binding.startSearch)
        }
        binding.reload.setOnClickListener { if (current.progress < 100) current.web.stopLoading() else if (!current.loadDeferred()) current.web.reload() }
        binding.back.setOnClickListener { backPage() }
        binding.forward.setOnClickListener { if (current.web.canGoForward()) current.web.goForward() }
        binding.home.setOnClickListener { current.go("about:blank") }
        binding.home.setOnLongClickListener {
            binding.address.requestFocus()
            binding.address.selectAll()
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(binding.address, InputMethodManager.SHOW_IMPLICIT)
            true
        }
        binding.tabs.setOnClickListener { showTabs() }
        binding.tabs.setOnLongClickListener { newTab(); animateTabContent(1); true }
        TabGestures.bind(binding.tabs) { direction -> switchAdjacentTab(direction) }
        binding.menu.setOnClickListener { menu() }
        binding.menu.setOnLongClickListener {
            if (current.url == "about:blank") libraryUi.renderShortcuts()
            else if (!current.loadDeferred()) current.web.reload()
            true
        }
        binding.startQr.setOnClickListener { startActivityForResult(Intent(this, QrActivity::class.java), 940) }
        binding.security.setOnClickListener { notice((if (current.privateTab) "Incognito · " else "") + if (current.secure) "Verified HTTPS connection" else "Connection is not verified as secure") }
        binding.blocked.setOnClickListener { FilterUi(this).show() }
        val saved = if (privateWindow) emptyList() else store.restore()
        if (!privateWindow) closedTabs.addAll(store.restoreClosed().filter { entry -> saved.none { it.id == entry.id } })
        val selected = store.selected
        val freshStart = !privateWindow && retained == null && savedInstanceState == null && !intent.hasExtra("otherModeCount") && !intent.getBooleanExtra("profileSwitch", false)
        fun restoreTabs(entries: List<SavedTab>, privateMode: Boolean, selectedIndex: Int): BrowserTab? {
            val restored = entries.map { entry -> BrowserTab(this, privateMode, entry.id).also { tabs.add(it); it.deferLoad(entry.url, entry.title); it.visitedPage = entry.visitedPage } }
            return restored.getOrNull(selectedIndex.coerceIn(0, (restored.size - 1).coerceAtLeast(0)))
        }
        if (!privateWindow) lastNormal = restoreTabs(saved, false, selected)
        if (privateTabs != null) lastIncognito = restoreTabs(privateTabs.urls.map { SavedTab(java.util.UUID.randomUUID().toString(), it, if (it == "about:blank") "New tab" else it) }, true, privateTabs.selected)
        val initial = if (privateWindow || privateTabs?.active == true) lastIncognito ?: lastNormal else lastNormal
        val firstTab = if (freshStart) tabs.lastOrNull { !it.privateTab && !it.visitedPage && it.url == "about:blank" } else initial
        if (firstTab == null) newTab(privateTab = privateWindow) else { select(firstTab); persist() }
        if (retained == null && savedInstanceState == null) handleIntent(intent, true)
        if (Build.VERSION.SDK_INT >= 33) onBackInvokedDispatcher.registerOnBackInvokedCallback(0) { if (!profileLocked) backPage(exitOnEmpty = true) else finish() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("profileApproved", false)) {
            if (ProfileStorage.id(this) != intent.getStringExtra("profileId") || ProfileStorage.id(this) != Profiles(this).active || !browserReady) {
                reportProfileLaunch(intent, false, "The browser process did not restart. Try switching again.")
                return
            }
            profileLocked = false; backgroundAt = 0
        }
        if (!browserReady) return
        if (!intent.getBooleanExtra("profileApproved", false) && (intent.data != null || intent.hasExtra(android.app.SearchManager.QUERY) && intent.getStringExtra(android.app.SearchManager.QUERY) != null)) {
            tabStates.save(current); persist(); library.ordered { }
            startActivity(chooserIntent(true).setData(intent.data)
                .putExtra("external", true).putExtra("originalAction", intent.action)
                .putExtra(android.app.SearchManager.QUERY, intent.getStringExtra(android.app.SearchManager.QUERY)))
            return
        }
        if (profileProtected() && (profileLocked || backgroundAt > 0 && android.os.SystemClock.elapsedRealtime() - backgroundAt >= 60_000)) {
            pendingProfileIntent = intent
        } else handleIntent(intent)
        reportProfileLaunch(intent, true)
    }
    private fun handleIntent(intent: Intent, initial: Boolean = false) {
        if (intent.action == AppUpdater.OPEN_UPDATE) {
            if (!privateWindow) updates.requestOpen()
            return
        }
        if (intent.hasExtra("otherModeCount")) otherModeCount = intent.getIntExtra("otherModeCount", 0)
        if (privateWindow && intent.getBooleanExtra("newIncognito", false)) {
            val url = intent.getStringExtra("incognitoUrl") ?: "about:blank"
            if (initial) current.go(url) else newTab(url, privateTab = true)
        }
        if (privateWindow && intent.getBooleanExtra("closeIncognito", false)) { closeAllIncognito(); return }
        if (intent.getBooleanExtra("showTabSets", false)) showTabs(!intent.getBooleanExtra("tabSheetNoAnimation", false))
        if (intent.getBooleanExtra("downloads", false) && !(hasPrivateSelection() && incognitoLock.locked)) DownloadsUi(this).show()
        val target = intent.dataString ?: intent.getStringExtra(android.app.SearchManager.QUERY)
        if (!target.isNullOrBlank()) navigate(target)
    }

    fun newTab(url: String = "about:blank", privateTab: Boolean = currentPrivateMode(), load: Boolean = true, background: Boolean = false, sourcePage: String = ""): BrowserTab {
        val tab = BrowserTab(this, privateTab || privateWindow)
        tabs.add(tab)
        if (load) tab.deferLoad(url, httpsFirst = true, sourcePage = sourcePage)
        if (!background || !::current.isInitialized) select(tab)
        if (background) refresh(current)
        persist()
        return tab
    }

    private fun currentPrivateMode() = privateWindow || (::current.isInitialized && current.privateTab)
    fun modeCount(privateMode: Boolean) = if (privacy.separateWindow && privateMode || privateWindow && !privateMode) otherModeCount else tabs.count { it.privateTab == privateMode }
    fun lastTab(privateMode: Boolean) = (if (privateMode) lastIncognito else lastNormal)?.takeIf { it in tabs } ?: tabs.lastOrNull { it.privateTab == privateMode }

    fun select(tab: BrowserTab, loadDeferred: Boolean = true) {
        if (tab !in tabs) return
        elementPicker.close()
        if (!::current.isInitialized || current !== tab) {
            binding.address.dismissDropDown()
            binding.address.setText("", false)
            binding.startSearch.dismissDropDown()
            binding.startSearch.clearFocus()
            binding.startSearch.setText("", false)
        }
        if (::current.isInitialized && current in tabs) {
            if (fullView != null) exitFullscreen()
            if (current !== tab) tabStates.save(current)
            if (current !== tab && privacy.restrictedMode && current.privateTab) current.liveWeb?.stopLoading()
            current.liveWeb?.onPause()
        }
        binding.webContainer.removeAllViews()
        current = tab
        if (tab.privateTab) lastIncognito = tab else lastNormal = tab
        incognitoLock.selected(tab.privateTab)
        privacy.selected(tab)
        binding.webContainer.addView(tab.openWeb())
        if (!profileLocked && (!tab.privateTab || !incognitoLock.locked)) {
            tab.web.onResume()
            if (foreground && loadDeferred) tab.loadDeferred()
        } else tab.web.onPause()
        binding.address.clearFocus()
        updateSuggestions()
        renderAddress(binding.address.hasFocus())
        libraryUi.renderShortcuts()
        refresh(tab)
        if (!privateWindow && foreground) {
            historyRetention.onForeground()
            updates.resume()
        }
    }

    fun recoverRenderer(tab: BrowserTab, crashed: Boolean) {
        val index = tabs.indexOf(tab)
        if (index < 0) return
        val wasCurrent = current === tab
        if (wasCurrent && fullView != null) exitFullscreen(rendererGone = true)
        elementPicker.close(tab)
        tab.liveWeb?.let { binding.webContainer.removeView(it) }
        tab.destroy()
        if (isFinishing || isDestroyed) { tabs.removeAt(index); return }
        val replacement = BrowserTab(this, tab.privateTab, tab.id)
        replacement.deferLoad(tab.url, tab.title)
        replacement.visitedPage = tab.visitedPage
        replacement.rendererRecoveries = tab.rendererRecoveries + if (crashed) 1 else 0
        tabs[index] = replacement
        if (lastNormal === tab) lastNormal = replacement
        if (lastIncognito === tab) lastIncognito = replacement
        if (wasCurrent) {
            current = replacement
            select(replacement, loadDeferred = false)
            if (foreground && replacement.rendererRecoveries <= 1) binding.root.post {
                if (foreground && !isDestroyed && current === replacement && (!replacement.privateTab || !incognitoLock.locked)) replacement.loadDeferred()
            } else if (foreground) notice("Page renderer stopped. Tap Reload to reopen the page.")
        } else {
            privacy.selected(current)
        }
        persist()
    }

    private fun switchAdjacentTab(direction: Int) {
        val modeTabs = tabs.filter { it.privateTab == current.privateTab }
        val next = modeTabs.getOrNull(modeTabs.indexOf(current) + direction) ?: return
        select(next)
        persist()
        animateTabContent(direction)
    }

    private fun animateTabContent(direction: Int) {
        val content = binding.content
        content.animate().cancel()
        content.translationX = 0f; content.alpha = 1f
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return
        content.translationX = dips(20).toFloat() * direction
        content.alpha = .88f
        content.animate().translationX(0f).alpha(1f).setDuration(170).start()
    }

    fun close(tab: BrowserTab) {
        if (tab !in tabs) return
        val wasCurrent = current === tab
        val modeTabs = tabs.filter { it.privateTab == tab.privateTab }
        val index = modeTabs.indexOf(tab)
        val next = modeTabs.getOrNull(index + 1) ?: modeTabs.getOrNull(index - 1)
        if (wasCurrent && fullView != null) exitFullscreen()
        if (!tab.privateTab) {
            tabStates.save(tab)
            closedTabs.add(0, tab.savedEntry())
            if (closedTabs.size > 10) tabStates.delete(closedTabs.removeAt(closedTabs.lastIndex).id)
        }
        tabs.remove(tab)
        tab.liveWeb?.let { binding.webContainer.removeView(it) }
        elementPicker.close()
        if (privateWindow && tabs.isEmpty()) tab.liveWeb?.clearCache(true)
        tab.destroy()
        if (lastNormal === tab) lastNormal = null
        if (lastIncognito === tab) lastIncognito = null
        privacy.clearIfEnded()
        if (tabs.none { it.privateTab }) { TaskTabs.clear(this); sitePermissions.clearPrivate() }
        if (wasCurrent) {
            if (next != null) select(next)
            else newTab(privateTab = tab.privateTab)
        }
        refresh(current)
        persist()
    }

    fun closeAllIncognito(keepTabSheet: Boolean = false) {
        val privateTabs = tabs.filter { it.privateTab }
        if (privateTabs.isEmpty()) return
        if (current.privateTab && fullView != null) exitFullscreen()
        if (privateWindow) privateTabs.firstNotNullOfOrNull { it.liveWeb }?.clearCache(true)
        val previous = current
        privateTabs.forEach { tab -> tab.liveWeb?.let { binding.webContainer.removeView(it) }; tab.destroy(); tabs.remove(tab) }
        lastIncognito = null
        privacy.clearIfEnded(); TaskTabs.clear(this); sitePermissions.clearPrivate()
        if (privateWindow) { privacy.returnNormal(true, keepTabSheet); return }
        if (previous.privateTab) {
            val next = lastTab(false)
            if (next != null) select(next) else newTab(privateTab = false)
        }
        refresh(current); persist()
    }

    fun toggleIncognito() {
        if (modeCount(true) == 0) privacy.open()
        else if (privacy.separateWindow) privacy.closeWindow()
        else closeAllIncognito()
    }

    fun reopenClosedTab() {
        if (current.privateTab || privateWindow) { notice("Switch to normal tabs to reopen a closed tab"); return }
        val entry = closedTabs.removeFirstOrNull() ?: run { notice("No recently closed tabs"); return }
        val tab = BrowserTab(this, false, entry.id)
        tab.deferLoad(entry.url, entry.title)
        tab.visitedPage = entry.visitedPage
        tabs.add(tab)
        select(tab)
        persist()
    }

    private fun BrowserTab.savedEntry() = SavedTab(id, url, title, visitedPage)

    internal fun leaveLockedIncognito() {
        if (privateWindow) privacy.returnNormal(false)
        else lastTab(false)?.let { select(it); persist() } ?: newTab(privateTab = false)
    }

    fun persist() {
        if (!::current.isInitialized || privateWindow) return
        val normal = tabs.filterNot { it.privateTab }
        store.save(normal.map { it.savedEntry() }, normal.indexOf(lastNormal ?: current).coerceAtLeast(0), closedTabs)
    }

    override fun onPause() {
        foreground = false
        if (!browserReady) { super.onPause(); return }
        backgroundAt = android.os.SystemClock.elapsedRealtime()
        if (::current.isInitialized) tabStates.save(current)
        cancelSuggestions(binding.address)
        cancelSuggestions(binding.startSearch)
        if (profileProtected()) binding.root.visibility = View.INVISIBLE
        if (!privateWindow) updates.suspendChecks()
        incognitoLock.background(); persist(); super.onPause()
    }
    override fun onStart() {
        super.onStart()
        updateAppOpened = true
    }
    override fun onResume() {
        super.onResume()
        if (!browserReady) return
        if (ProfileStorage.id(this) != Profiles(this).active) { finish(); return }
        foreground = true
        if (profileProtected() && (profileLocked || backgroundAt > 0 && android.os.SystemClock.elapsedRealtime() - backgroundAt >= 60_000)) {
            profileLocked = true
            binding.root.visibility = View.INVISIBLE
            incognitoLock.dismissProfileDialogs()
            if (!profilePrompt) {
                profilePrompt = true
                profilePin(ProfileStorage.id(this), {
                    profilePrompt = false; profileLocked = false; backgroundAt = 0
                    resumeBrowser()
                    pendingProfileIntent?.let { pendingProfileIntent = null; handleIntent(it) }
                }, { profilePrompt = false; finishAndRemoveTask() })
            }
            return
        }
        backgroundAt = 0
        try {
            resumeBrowser()
            reportProfileLaunch(intent, true)
        } catch (error: RuntimeException) {
            if (!intent.hasExtra("profileLaunchToken") && !privateWindow && ProfileStorage.id(this) == "main") throw error
            android.util.Log.w("RemmiumProfiles", "Browser resume failed", error)
            profileStartupFailed(PROFILE_UNSUPPORTED)
        } catch (error: LinkageError) {
            android.util.Log.w("RemmiumProfiles", "WebView provider resume failed", error)
            profileStartupFailed(PROFILE_UNSUPPORTED, unsupported = ProfileStorage.id(this) != "main" && !privateWindow)
        }
    }
    private fun resumeBrowser() {
        retainingIncognito = false
        val multiple = Profiles(this).all.size > 1
        tabs.forEach {
            it.liveWeb?.importantForAutofill = if (multiple || it.privateTab) View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS else View.IMPORTANT_FOR_AUTOFILL_AUTO
        }
        if (::current.isInitialized) {
            incognitoLock.selected(current.privateTab)
            if (!current.privateTab || !incognitoLock.locked) { current.web.onResume(); current.loadDeferred() }
        }
        if (::store.isInitialized && !privateWindow) {
            historyRetention.onForeground()
            Downloads.schedule()
            val opened = updateAppOpened
            updateAppOpened = false
            updates.resume(opened)
        }
    }
    private fun privateSnapshot(): TaskTabs.PrivateTabs? {
        val privateTabs = tabs.filter { it.privateTab }
        if (privateTabs.isEmpty()) return null
        return TaskTabs.PrivateTabs(privateTabs.map { it.url }, privateTabs.indexOf(lastIncognito).coerceAtLeast(0), current.privateTab, privacy.retainedState())
    }
    override fun onRestoreInstanceState(state: Bundle) {
        if (browserReady && state.getString("profileId") == ProfileStorage.id(this)) super.onRestoreInstanceState(state)
    }
    override fun onSaveInstanceState(outState: Bundle) {
        if (!browserReady) { super.onSaveInstanceState(outState); return }
        outState.putString("profileId", ProfileStorage.id(this))
        if (::current.isInitialized) tabStates.save(current)
        persist()
        outState.putInt("otherModeCount", otherModeCount)
        retainingIncognito = privateSnapshot()?.let { TaskTabs.save(this, outState, it) } == true
        super.onSaveInstanceState(outState)
    }
    override fun onRetainNonConfigurationInstance(): Any {
        if (!browserReady) return RetainedTask(null, 0)
        val snapshot = privateSnapshot()
        retainingIncognito = snapshot != null
        return RetainedTask(snapshot, otherModeCount)
    }
    override fun onDestroy() {
        if (!browserReady) {
            tabs.forEach { runCatching { it.destroy() } }
            if (::backup.isInitialized) backup.close()
            super.onDestroy()
            return
        }
        historyRetention.close()
        cancelSuggestions(binding.address)
        cancelSuggestions(binding.startSearch)
        if (!privateWindow) updates.close()
        elementPicker.close()
        binding.webContainer.removeAllViews()
        tabs.forEach { it.destroy() }; tabs.clear()
        if (isFinishing || !retainingIncognito) { privacy.clearIfEnded(); TaskTabs.clear(this) }
        backup.close()
        if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE) && WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_SHOULD_INTERCEPT_REQUEST))
            ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(null)
        super.onDestroy()
    }

    fun clearTabStates() {
        if (privateWindow) return
        tabs.forEach { it.clearSavedState() }
        tabStates.clear()
        closedTabs.clear()
        persist()
    }

    fun updateSuggestions() {
        val privateTab = current.privateTab
        val entries = library.suggestions()
        setSuggestions(binding.address, entries)
        setSuggestions(binding.startSearch, entries)
        binding.address.imeOptions = EditorInfo.IME_ACTION_GO or if (privateTab) EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING else 0
        binding.startSearch.imeOptions = EditorInfo.IME_ACTION_SEARCH or if (privateTab) EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING else 0
        binding.address.importantForAutofill = if (privateTab) View.IMPORTANT_FOR_AUTOFILL_NO else View.IMPORTANT_FOR_AUTOFILL_AUTO
        binding.startSearch.importantForAutofill = binding.address.importantForAutofill
    }

    private fun setSuggestions(field: AutoCompleteTextView, entries: List<LibraryEntry> = library.suggestions()) {
        cancelSuggestions(field)
        field.setAdapter(SearchSuggestions(field, entries, { foreground }) {
            GoogleSuggestions.enabled(BrowserStore(this), currentPrivateMode())
        })
    }

    private fun cancelSuggestions(field: AutoCompleteTextView) {
        (field.adapter as? SearchSuggestions)?.cancel()
        field.dismissDropDown()
    }

    fun refresh(tab: BrowserTab) {
        if (!::current.isInitialized || current !== tab) return
        if (!binding.address.hasFocus()) renderAddress(false)
        val home = tab.url == "about:blank"
        if (home && binding.startPage.visibility != View.VISIBLE) binding.startSearch.setText("", false)
        binding.startPage.visibility = if (home) View.VISIBLE else View.GONE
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
        binding.tabs.contentDescription = "${if (tab.privateTab) "Incognito" else "Normal"} tabs (${modeCount(tab.privateTab)}). Long press for new tab, swipe to switch tabs."
        binding.startQr.visibility = if (tab.url == "about:blank") View.VISIBLE else View.GONE
        binding.address.hint = if (tab.privateTab) "Incognito · Search or enter URL" else "Search or enter URL"
        binding.blocked.text = tab.blocked.get().toString()
        binding.blocked.visibility = if (tab.blocked.get() > 0) View.VISIBLE else View.GONE
        binding.back.alpha = if (tab.liveWeb?.canGoBack() == true || !home || tabs.count { it.privateTab == tab.privateTab } > 1) 1f else .4f
        binding.forward.alpha = if (tab.liveWeb?.canGoForward() == true) 1f else .4f
    }

    private fun renderAddress(editing: Boolean) {
        val url = current.url.takeUnless { it == "about:blank" }.orEmpty()
        val title = current.title.takeIf { url.isNotBlank() && it.isNotBlank() && it != "New tab" && it != url }
        val value = if (editing || title == null) url else "$title  ||  $url"
        binding.address.setText(value, false)
        if (editing) binding.address.selectAll() else binding.address.setSelection(0)
    }

    private fun backPage(exitOnEmpty: Boolean = false) {
        if (fullView != null) { exitFullscreen(); return }
        val history = current.web.copyBackForwardList()
        val previous = (history.currentIndex - 1 downTo 0).firstOrNull { history.getItemAtIndex(it)?.url != "about:blank" }
        if (previous != null) current.web.goBackOrForward(previous - history.currentIndex)
        else if (exitOnEmpty && current.url == "about:blank" && tabs.size == 1 && !current.privateTab) finish()
        else close(current)
    }
    @Deprecated("Use OnBackInvokedDispatcher on newer Android")
    override fun onBackPressed() { if (::current.isInitialized && !profileLocked) backPage(exitOnEmpty = true) else finish() }

    fun fullscreen(view: View, callback: WebChromeClient.CustomViewCallback) {
        if (hasPrivateSelection() && incognitoLock.locked) { callback.onCustomViewHidden(); return }
        fullView?.let { exitFullscreen() }
        fullView = view
        fullCallback = callback
        current.fullscreenContent(true)
        current.media.fullscreen(true)
        binding.addressRow.visibility = View.GONE
        binding.progress.visibility = View.GONE
        binding.bottomBar.visibility = View.GONE
        binding.content.addView(view, FrameLayout.LayoutParams(-1, -1))
        if (current.media.enabled) {
            val media = current.media
            fullDownload = Ui.iconButton(this, R.drawable.ic_download, "Download video; drag left or right to move", android.graphics.Color.WHITE) { media.selectLast() }.apply {
                background = Ui.rounded(this@MainActivity, 0xcc202632.toInt(), 8)
                MediaOverlayGestures.bind(this, binding.content, media)
            }
            binding.content.addView(fullDownload, FrameLayout.LayoutParams((32 * dp).toInt(), (32 * dp).toInt(), android.view.Gravity.TOP or android.view.Gravity.LEFT))
            refreshMediaOverlay(current)
        }
        if (Build.VERSION.SDK_INT >= 30) window.insetsController?.apply {
            systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(android.view.WindowInsets.Type.systemBars())
        } else window.decorView.systemUiVisibility = 5894
    }
    fun refreshMediaOverlay(tab: BrowserTab) {
        tab.mediaContentChanged()
        if (::current.isInitialized && current === tab) fullDownload?.visibility = if (tab.media.hasPlayedVideo) View.VISIBLE else View.GONE
    }
    fun exitFullscreen(rendererGone: Boolean = false) {
        if (::current.isInitialized && !rendererGone) { current.media.fullscreen(false); current.fullscreenContent(false) }
        fullView?.let { binding.content.removeView(it) }
        fullDownload?.let { binding.content.removeView(it) }; fullDownload = null
        fullView = null
        if (!rendererGone) fullCallback?.onCustomViewHidden()
        fullCallback = null
        binding.addressRow.visibility = View.VISIBLE
        binding.progress.visibility = View.VISIBLE
        binding.bottomBar.visibility = View.VISIBLE
        if (Build.VERSION.SDK_INT >= 30) window.insetsController?.show(android.view.WindowInsets.Type.systemBars())
        window.decorView.systemUiVisibility = if (darkTheme) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    }

    fun showTabs(animate: Boolean = true) {
        if (hasPrivateSelection() && incognitoLock.locked) incognitoLock.requestIfLocked()
        else TabSets(this).show(animate = animate)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        sitePermissions.permissionResult(requestCode, grantResults)
        if (!privateWindow) updates.permissionResult(requestCode)
        if (requestCode == 920) {
            val action = pendingDownload
            pendingDownload = null
            if (checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                action?.invoke()
                requestDownloadNotifications()
            } else PermissionUi.denied(this, "Storage", "Storage access is required to save downloads on this Android version.")
        }
        if (requestCode == 921 && !PermissionUi.notificationsEnabled(this)) PermissionUi.notificationsDenied(this)
    }
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (incognitoLock.result(requestCode, resultCode)) return
        sitePermissions.activityResult(requestCode, resultCode, data)
        backup.result(requestCode, resultCode, data)
        DownloadFolder.result(this, requestCode, resultCode, data)
        if (requestCode == 940 && resultCode == RESULT_OK) data?.getStringExtra("qr")?.let { navigate(it) }
    }

}
