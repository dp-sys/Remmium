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
class BrowserTab(val activity: MainActivity, val privateTab: Boolean = false) {
    val web = BrowserWebView(activity, privateTab)
    @Volatile var url = "about:blank"
    var title = "New tab"
    var progress = 100
    var desktop = false
    val defaultAgent = web.settings.userAgentString
    var fallbackUrl: String? = null
    val media = MediaDetector(this)
    val blocked = AtomicInteger(0)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var lastGesture = 0L
    private val blockedRefresh = java.util.concurrent.atomic.AtomicBoolean(false)

    init {
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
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
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false)
        media.install()
        web.setDownloadListener { url, agent, disposition, mime, size ->
            activity.downloadFile(this, url, agent.orEmpty(), disposition.orEmpty(), mime.orEmpty(), size)
        }
        web.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                media.pageStarted()
                blocked.set(0)
                this@BrowserTab.url = url
                activity.refresh(this@BrowserTab)
            }
            override fun onPageFinished(view: WebView, url: String) {
                media.pageFinished()
                this@BrowserTab.url = url
                title = view.title ?: url
                activity.refresh(this@BrowserTab)
                activity.persist()
                applyCosmetic()
            }
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val target = request.url
                if (!request.isForMainFrame) return false
                if (request.hasGesture()) lastGesture = SystemClock.elapsedRealtime()
                if (target.scheme in listOf("https", "http", "about")) {
                    val crossSite = !sameSite(AdBlocker.host(url), AdBlocker.host(target.toString()))
                    if (activity.store.flag("redirectBlock", true) && crossSite && !request.hasGesture() &&
                        SystemClock.elapsedRealtime() - lastGesture > 3000 && url != "about:blank") {
                        recordBlocked(); activity.notice("Automatic redirect blocked"); return true
                    }
                    if (target.scheme == "http") { go(target.toString()); return true }
                    applyDesktop(activity.store.flag("site:${AdBlocker.host(target.toString())}:desktop"))
                    return false
                }
                activity.external(target.toString())
                return true
            }
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (AdBlocker.blocked(request, url)) { recordBlocked(); return AdBlocker.empty() }
                media.sniff(request)
                return null
            }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame && fallbackUrl != null && request.url.scheme == "https") {
                    val fallback = fallbackUrl!!
                    fallbackUrl = null
                    activity.offerHttp(this@BrowserTab, fallback)
                }
            }
            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: android.net.http.SslError) {
                handler.cancel()
                fallbackUrl = null
                activity.notice("Secure connection failed. SSL error blocked.")
            }
        }
        web.webChromeClient = object : WebChromeClient() {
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
                val tab = activity.newTab(privateTab = privateTab)
                (resultMsg.obj as WebView.WebViewTransport).webView = tab.web
                resultMsg.sendToTarget()
                return true
            }
            override fun onShowCustomView(view: android.view.View, callback: CustomViewCallback) = activity.fullscreen(view, callback)
            override fun onHideCustomView() = activity.exitFullscreen()
        }
    }

    fun go(target: String, httpsFirst: Boolean = true) {
        lastGesture = SystemClock.elapsedRealtime()
        val parsed = Uri.parse(target)
        if (parsed.scheme !in listOf("https", "http", "about")) {
            activity.external(target)
            return
        }
        fallbackUrl = if (httpsFirst && parsed.scheme == "http") target else null
        url = if (fallbackUrl != null) target.replaceFirst("http:", "https:") else target
        applyDesktop(activity.store.flag("site:${AdBlocker.host(url)}:desktop"))
        web.loadUrl(url, if (activity.store.flag("english", true)) mapOf("Accept-Language" to "en-US,en;q=0.9") else emptyMap())
        activity.refresh(this)
    }

    fun toggleDesktop() {
        applyDesktop(!desktop)
        activity.store.put("site:${AdBlocker.host(url)}:desktop", desktop)
        web.reload()
    }
    private fun applyDesktop(value: Boolean) {
        if (desktop == value) return
        desktop = value
        web.settings.userAgentString = if (desktop) defaultAgent.replace("Mobile", "").replace(Regex("Android [^;]+;"), "X11; Linux x86_64;") else defaultAgent
    }

    fun cookies(url: String): String = CookieManager.getInstance().getCookie(url).orEmpty()

    fun recordBlocked() {
        blocked.incrementAndGet()
        if (blockedRefresh.compareAndSet(false, true)) android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            blockedRefresh.set(false)
            if (!activity.isDestroyed) activity.refresh(this)
        }, 75)
    }

    fun applyCosmetic() {
        val page = url
        scope.launch {
            val selectors = withContext(Dispatchers.Default) { AdBlocker.cosmetic(page) + ElementPicker.selectors(activity.store, AdBlocker.host(page)) }
            if (page != url) return@launch
            web.evaluateJavascript("document.getElementById('__remmiumCosmetic')?.remove();var s=document.createElement('style');s.id='__remmiumCosmetic';(document.head||document.documentElement).appendChild(s);", null)
            selectors.chunked(500).forEach { batch ->
                val json = JSONArray(batch).toString()
                web.evaluateJavascript("(function(){var s=document.getElementById('__remmiumCosmetic');if(!s)return;for(var x of $json){try{s.sheet.insertRule(x+'{display:none!important}',s.sheet.cssRules.length)}catch(e){}}})()", null)
            }
        }
    }

    fun destroy() { scope.cancel(); media.destroy(); web.destroy() }
}
