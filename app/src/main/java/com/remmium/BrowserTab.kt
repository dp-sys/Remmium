package com.remmium

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.*
import android.os.SystemClock
import kotlinx.coroutines.*
import org.json.JSONArray
import java.util.concurrent.atomic.AtomicInteger

@SuppressLint("SetJavaScriptEnabled")
class BrowserTab(val activity: MainActivity, val privateTab: Boolean = false, val id: String = java.util.UUID.randomUUID().toString()) {
    var liveWeb: BrowserWebView? = null
        private set
    val web get() = checkNotNull(liveWeb)
    @Volatile var url = "about:blank"
    var title = "New tab"
    var visitedPage = false
    var saveStateAllowed = true
        private set
    private var deferredUrl: String? = null
    private var deferredSource = ""
    private var deferredHttpsFirst = false
    val awaitingReload get() = deferredUrl != null
    var rendererRecoveries = 0
    var progress = 100
    var desktop = false
    var secure = false
        private set
    private var loadFailed = false
    private val capturedHeaders = LinkedHashMap<String, Map<String, String>>()
    val origins = DownloadOrigins()
    private lateinit var downloadBridge: WebViewDownloadBridge
    private lateinit var defaultAgent: String
    var fallbackUrl: String? = null
    lateinit var media: MediaDetector
        private set
    private lateinit var content: BrowserContent
    private lateinit var contextMenu: PageContextMenu
    val blocked = AtomicInteger(0)
    private lateinit var scope: CoroutineScope
    private var lastGesture = 0L
    private val blockedRefresh = java.util.concurrent.atomic.AtomicBoolean(false)
    private var cosmeticJob: Job? = null
    private var cosmeticRevision = 0
    private var appliedSelectors: List<String>? = null

    fun openWeb(): BrowserWebView {
        liveWeb?.let { return it }
        val web = BrowserWebView(android.view.ContextThemeWrapper(activity, if (activity.darkTheme) R.style.AppThemeDark else R.style.AppTheme), privateTab)
        activity.privacy.bind(web, privateTab)
        liveWeb = web
        defaultAgent = web.settings.userAgentString
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        downloadBridge = WebViewDownloadBridge(this)
        media = MediaDetector(this)
        content = BrowserContent(this)
        contextMenu = PageContextMenu(this)
        web.settings.apply {
            javaScriptEnabled = !privateTab || !activity.privacy.restrictedMode
            domStorageEnabled = !privateTab || !activity.privacy.restrictedMode
            if (privateTab) {
                saveFormData = false
                cacheMode = WebSettings.LOAD_NO_CACHE
                web.importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            }
            mediaPlaybackRequiresUserGesture = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            useWideViewPort = true
            loadWithOverviewMode = true
        }
        applyDefaultZoom(activity.store.prefs.getInt("zoom", 100))
        activity.privacy.cookies(this).setAcceptThirdPartyCookies(web, false)
        downloadBridge.install()
        media.install()
        content.install()
        contextMenu.install()
        web.setDownloadListener { url, agent, disposition, mime, size ->
            activity.downloadFile(this, url, agent.orEmpty(), disposition.orEmpty(), mime.orEmpty(), size)
        }
        web.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                cosmeticJob?.cancel()
                cosmeticRevision++
                appliedSelectors = null
                if (this@BrowserTab.url != url) saveStateAllowed = true
                media.pageStarted()
                downloadBridge.pageStarted()
                origins.started(url)
                secure = false; loadFailed = false
                blocked.set(0)
                this@BrowserTab.url = url
                if (url != "about:blank") visitedPage = true
                title = if (url == "about:blank") "New tab" else url
                content.beforeNavigation(url)
                activity.refresh(this@BrowserTab)
            }
            override fun onPageCommitVisible(view: WebView, url: String) {
                content.visible(url)
                applyCosmetic()
            }
            override fun onPageFinished(view: WebView, url: String) {
                origins.finished(url)
                media.pageFinished()
                downloadBridge.pageFinished()
                contextMenu.pageFinished()
                this@BrowserTab.url = url
                secure = url.startsWith("https:") && !loadFailed && view.certificate != null
                title = if (url == "about:blank") "New tab" else view.title?.ifBlank { url } ?: url
                activity.refresh(this@BrowserTab)
                activity.tabStates.save(this@BrowserTab)
                activity.persist()
                if (!privateTab && url.startsWith("http")) {
                    activity.library.record("history", title, url)
                }
                applyCosmetic()
                content.finished()
                activity.completeFileRefresh(this@BrowserTab)
            }
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val target = request.url
                if (target.scheme !in listOf("https", "http", "about", "blob", "data")) {
                    if (request.isForMainFrame || request.hasGesture()) activity.external(target.toString())
                    else activity.notice("Automatic app link blocked")
                    return true
                }
                if (!request.isForMainFrame) return false
                if (request.hasGesture()) lastGesture = SystemClock.elapsedRealtime()
                if (target.scheme in listOf("https", "http", "about")) {
                    val crossSite = !sameSite(AdBlocker.host(url), AdBlocker.host(target.toString()))
                    val allowedElapsed = if (request.isRedirect) 30000 else 3000
                    if (activity.store.flag("redirectBlock", true) && crossSite && !request.hasGesture() &&
                        SystemClock.elapsedRealtime() - lastGesture > allowedElapsed && url != "about:blank") {
                        recordBlocked(); activity.notice("Automatic redirect blocked"); return true
                    }
                    if (request.isRedirect) origins.redirect(target.toString()) else origins.begin(target.toString(), origins.page, allowAlias = !request.hasGesture())
                    if (target.scheme == "http") { go(target.toString(), preserveOrigin = request.isRedirect); return true }
                    applyDesktop(siteFlag(AdBlocker.host(target.toString()), "desktop"))
                    content.beforeNavigation(target.toString())
                    return false
                }
                activity.external(target.toString())
                return true
            }
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (AdBlocker.blocked(request, url) { siteFlag(it, "adOff") }) { recordBlocked(); return AdBlocker.empty() }
                synchronized(capturedHeaders) {
                    capturedHeaders[request.url.toString()] = request.requestHeaders.filter { (key, value) -> key.length <= 100 && value.length <= 8192 }
                    if (capturedHeaders.size > 160) capturedHeaders.remove(capturedHeaders.keys.first())
                }
                media.sniff(request)
                return null
            }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) { secure = false; loadFailed = true; activity.refresh(this@BrowserTab) }
                if (request.isForMainFrame && fallbackUrl != null && request.url.scheme == "https") {
                    val fallback = fallbackUrl!!
                    fallbackUrl = null
                    activity.offerHttp(this@BrowserTab, fallback)
                }
            }
            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: android.net.http.SslError) {
                handler.cancel()
                secure = false; loadFailed = true; activity.refresh(this@BrowserTab)
                fallbackUrl = null
                activity.notice("Secure connection failed. SSL error blocked.")
            }
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                activity.recoverRenderer(this@BrowserTab, detail.didCrash())
                return true
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onReceivedIcon(view: WebView, icon: Bitmap) {
                if (!privateTab) ShortcutIcons.remember(activity, view.url ?: url, icon)
            }
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress = newProgress
                activity.refresh(this@BrowserTab)
            }
            override fun onReceivedTitle(view: WebView, value: String?) {
                title = value ?: url
                activity.refresh(this@BrowserTab)
            }
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message): Boolean {
                if (!isUserGesture && activity.store.flag("redirectBlock", true)) { recordBlocked(); return false }
                val tab = activity.newTab(privateTab = privateTab, load = false)
                tab.origins.referrerHint(origins.page)
                (resultMsg.obj as WebView.WebViewTransport).webView = tab.web
                resultMsg.sendToTarget()
                return true
            }
            override fun onShowCustomView(view: android.view.View, callback: CustomViewCallback) = activity.fullscreen(view, callback)
            override fun onHideCustomView() = activity.exitFullscreen()
            override fun onPermissionRequest(request: PermissionRequest) = activity.sitePermissions.media(this@BrowserTab, request)
            override fun onPermissionRequestCanceled(request: PermissionRequest) = activity.sitePermissions.cancel(request)
            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) = activity.sitePermissions.location(this@BrowserTab, origin, callback)
            override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean = activity.sitePermissions.chooser(callback, params)
        }
        return web
    }

    fun deferLoad(target: String, savedTitle: String = if (target == "about:blank") "New tab" else target, httpsFirst: Boolean = false, sourcePage: String = "") {
        url = target
        if (target != "about:blank") visitedPage = true
        title = savedTitle
        deferredUrl = target
        deferredHttpsFirst = httpsFirst
        deferredSource = sourcePage
    }

    fun loadDeferred(): Boolean {
        val target = deferredUrl ?: return false
        if (!privateTab && saveStateAllowed && activity.tabStates.exists(id)) {
            lastGesture = SystemClock.elapsedRealtime()
            applyDesktop(siteFlag(AdBlocker.host(target), "desktop"))
            content.beforeNavigation(target)
            origins.begin(target, "")
            val item = activity.tabStates.restore(this)?.currentItem
            if (item != null) {
                deferredUrl = null
                url = item.url ?: target
                title = item.title ?: url
                activity.refresh(this)
                activity.persist()
                return true
            }
        }
        go(target, httpsFirst = deferredHttpsFirst, sourcePage = deferredSource)
        return true
    }

    fun go(target: String, httpsFirst: Boolean = true, sourcePage: String = origins.page, preserveOrigin: Boolean = false) {
        if (target != url) saveStateAllowed = true
        deferredUrl = null
        lastGesture = SystemClock.elapsedRealtime()
        val parsed = Uri.parse(target)
        if (parsed.scheme !in listOf("https", "http", "about") && !(target.startsWith("data:image/") && target.length <= 160_000)) {
            activity.external(target)
            return
        }
        fallbackUrl = if (httpsFirst && parsed.scheme == "http") target else null
        url = if (fallbackUrl != null) target.replaceFirst("http:", "https:") else target
        if (url != "about:blank") visitedPage = true
        if (preserveOrigin) origins.redirect(url) else origins.begin(url, sourcePage)
        applyDesktop(siteFlag(AdBlocker.host(url), "desktop"))
        content.beforeNavigation(url)
        web.loadUrl(url, if (activity.store.flag("english", true)) mapOf("Accept-Language" to "en-US,en;q=0.9") else emptyMap())
        activity.refresh(this)
    }

    fun fullscreenContent(value: Boolean) = content.fullscreen(value)
    fun mediaContentChanged() = content.mediaChanged()
    fun downloadFrameRank(spec: TransferSpec) = if (liveWeb == null) 0 else downloadBridge.match(spec)?.second ?: 0
    fun sniff(request: WebResourceRequest) { if (::media.isInitialized && liveWeb != null) media.sniff(request) }

    fun clearSavedState() {
        if (privateTab) return
        saveStateAllowed = false
        visitedPage = url != "about:blank"
        liveWeb?.clearHistory()
    }

    fun applyDefaultZoom(percent: Int, previous: Int? = null) {
        val web = liveWeb ?: return
        val zoom = percent.coerceIn(50, 150)
        // WebView's explicit initial scale is in device pixels; 0 restores its normal viewport fitting.
        web.setInitialScale(if (zoom == 100) 0 else (zoom * activity.dp + .5f).toInt())
        if (previous != null && url != "about:blank" && previous != zoom) runCatching { web.zoomBy(zoom.toFloat() / previous.coerceIn(50, 150)) }
    }

    fun toggleDesktop() {
        applyDesktop(!desktop)
        setSiteFlag(AdBlocker.host(url), "desktop", desktop)
        web.reload()
    }
    private fun applyDesktop(value: Boolean) {
        if (desktop == value) return
        desktop = value
        web.settings.userAgentString = if (desktop) defaultAgent.replace("Mobile", "").replace(Regex("Android [^;]+;"), "X11; Linux x86_64;") else defaultAgent
    }

    fun cookies(url: String): String = if (privateTab && activity.privacy.restrictedMode) "" else activity.privacy.cookies(this).getCookie(url).orEmpty()
    fun requestHeaders(target: String): Map<String, String> = synchronized(capturedHeaders) { capturedHeaders[target].orEmpty() }
    fun downloadHeaders(target: String, sourcePage: String, captured: Map<String, String> = emptyMap(), agent: String = ""): Map<String, String> {
        val exact = requestHeaders(target)
        val headers = LinkedHashMap<String, String>()
        (captured.entries + exact.entries).forEach { (name, value) -> headers[name.lowercase(java.util.Locale.ROOT)] = value }
        fun fallback(name: String, value: String) { if (value.isNotBlank()) headers.putIfAbsent(name, value) }
        fallback("user-agent", agent.ifBlank { web.settings.userAgentString })
        fallback("cookie", cookies(target))
        val page = Uri.parse(sourcePage)
        val destination = Uri.parse(target)
        if (sourcePage != target && page.scheme in listOf("http", "https") && !page.host.isNullOrBlank()) {
            val origin = "${page.scheme}://${page.encodedAuthority}"
            val sameOrigin = page.scheme == destination.scheme && page.encodedAuthority == destination.encodedAuthority
            // Prefer WebView's actual referrer and origin; respect an explicit downgrade.
            if (!(page.scheme == "https" && destination.scheme == "http"))
                fallback("referer", if (sameOrigin) sourcePage.substringBefore('#') else "$origin/")
        }
        return headers
    }
    fun originalDownloadHeaders(source: DownloadOrigin, captured: Map<String, String> = emptyMap(), agent: String = ""): Map<String, String> {
        val result = downloadHeaders(source.url, source.page, captured, agent).toMutableMap()
        // A redirect or subsequent page request may have updated the original host's cookies.
        cookies(source.url).takeIf { it.isNotBlank() }?.let { result["cookie"] = it }
        return result
    }
    fun siteFlag(host: String, key: String) = activity.privacy.siteFlag(host, key, privateTab)
    fun setSiteFlag(host: String, key: String, value: Boolean) = activity.privacy.setSiteFlag(host, key, value, privateTab)

    fun recordBlocked() {
        blocked.incrementAndGet()
        if (blockedRefresh.compareAndSet(false, true)) android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            blockedRefresh.set(false)
            if (!activity.isDestroyed) activity.refresh(this)
        }, 75)
    }

    fun applyCosmetic() {
        val web = liveWeb ?: return
        val page = url
        cosmeticJob?.cancel()
        cosmeticJob = scope.launch {
            val selectors = withContext(Dispatchers.Default) {
                (AdBlocker.cosmetic(page) { siteFlag(it, "adOff") } + activity.privacy.elements(AdBlocker.host(page), privateTab)).distinct()
            }
            if (page != url) return@launch
            if (appliedSelectors == selectors) return@launch
            val revision = ++cosmeticRevision
            val quotedPage = org.json.JSONObject.quote(page)
            appliedSelectors = selectors
            web.evaluateJavascript("(function(){if(location.href.split('#')[0]!==$quotedPage.split('#')[0])return false;var root=document.head||document.documentElement;if(!root)return false;document.getElementById('__remmiumCosmetic')?.remove();var s=document.createElement('style');s.id='__remmiumCosmetic';s.dataset.revision='$revision';root.appendChild(s);return !!s.sheet})()") { result ->
                if (result != "true" && cosmeticRevision == revision) appliedSelectors = null
            }
            selectors.chunked(500).forEach { batch ->
                val json = JSONArray(batch).toString()
                web.evaluateJavascript("(function(){var s=document.getElementById('__remmiumCosmetic');if(!s||s.dataset.revision!=='$revision'||!s.sheet)return;var a=$json;function add(x){s.sheet.insertRule(x+'{display:none!important}',s.sheet.cssRules.length)}for(var i=0;i<a.length;i+=100){var g=a.slice(i,i+100);try{add(g.join(','))}catch(e){for(var x of g){try{add(x)}catch(e){}}}}})()", null)
            }
        }
    }

    fun destroy() {
        activity.cancelFileRefresh(this)
        val web = liveWeb ?: return
        scope.cancel(); media.destroy(); downloadBridge.destroy(); contextMenu.destroy()
        synchronized(capturedHeaders) { capturedHeaders.clear() }
        web.destroy()
        liveWeb = null
    }
}
