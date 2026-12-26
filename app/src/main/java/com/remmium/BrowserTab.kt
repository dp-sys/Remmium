package com.remmium

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.*

@SuppressLint("SetJavaScriptEnabled")
class BrowserTab(val activity: MainActivity, val privateTab: Boolean = false) {
    val web = BrowserWebView(activity, privateTab)
    var url = "about:blank"
    var title = "New tab"
    var progress = 100
    var desktop = false
    val defaultAgent = web.settings.userAgentString
    var fallbackUrl: String? = null
    val media = MediaDetector(this)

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
                this@BrowserTab.url = url
                activity.refresh(this@BrowserTab)
            }
            override fun onPageFinished(view: WebView, url: String) {
                media.pageFinished()
                this@BrowserTab.url = url
                title = view.title ?: url
                activity.refresh(this@BrowserTab)
                activity.persist()
            }
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val target = request.url
                if (!request.isForMainFrame) return false
                if (target.scheme in listOf("https", "http", "about")) return false
                activity.external(target.toString())
                return true
            }
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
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
                if (!isUserGesture) return false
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
        val parsed = Uri.parse(target)
        if (parsed.scheme !in listOf("https", "http", "about")) {
            activity.external(target)
            return
        }
        fallbackUrl = if (httpsFirst && parsed.scheme == "http") target else null
        url = if (fallbackUrl != null) target.replaceFirst("http:", "https:") else target
        web.loadUrl(url, if (activity.store.flag("english", true)) mapOf("Accept-Language" to "en-US,en;q=0.9") else emptyMap())
        activity.refresh(this)
    }

    fun toggleDesktop() {
        desktop = !desktop
        web.settings.userAgentString = if (desktop) defaultAgent.replace("Mobile", "").replace(Regex("Android [^;]+;"), "X11; Linux x86_64;") else defaultAgent
        web.reload()
    }

    fun cookies(url: String): String = CookieManager.getInstance().getCookie(url).orEmpty()
}
