package com.remmium

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.webkit.*
import androidx.webkit.Profile
import androidx.webkit.ProfileStore
import androidx.webkit.ProcessGlobalConfig
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.File
import java.util.UUID

class PrivateSession(private val activity: MainActivity) {
    val multiProfile = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
    private var name: String? = null
    private var profile: Profile? = null
    private var restricted = false
    val restrictedMode get() = !activity.privateWindow && !multiProfile
    private val prefix = "remmium-private-"

    init {
        if (multiProfile && !activity.privateWindow) {
            val store = ProfileStore.getInstance()
            store.allProfileNames.filter { it.startsWith(prefix) }.forEach { runCatching { store.deleteProfile(it) } }
        }
    }

    fun open() {
        if (activity.privateWindow || multiProfile) activity.newTab(privateTab = true)
        else if (Build.VERSION.SDK_INT >= 28 || WebViewFeature.isStartupFeatureSupported(activity, WebViewFeature.STARTUP_FEATURE_SET_DATA_DIRECTORY_SUFFIX)) {
            activity.startActivity(Intent(activity, PrivateActivity::class.java))
        } else {
            activity.notice("Limited private mode: cookies and scripts are disabled on this WebView")
            activity.newTab(privateTab = true)
        }
    }

    fun bind(web: BrowserWebView, privateTab: Boolean) {
        if (!privateTab || activity.privateWindow) return
        if (multiProfile) {
            val selected = name ?: (prefix + UUID.randomUUID().toString()).also { name = it }
            WebViewCompat.setProfile(web, selected)
            profile = WebViewCompat.getProfile(web)
            if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE) && WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_SHOULD_INTERCEPT_REQUEST)) profile?.serviceWorkerController?.setServiceWorkerClient(object : ServiceWorkerClient() {
                override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? =
                    if (AdBlocker.blocked(request, "")) AdBlocker.empty() else null
            })
        } else {
            restricted = true
            CookieManager.getInstance().setAcceptCookie(false)
        }
    }

    fun cookies(tab: BrowserTab): CookieManager = if (tab.privateTab && multiProfile && !activity.privateWindow) profile!!.cookieManager else CookieManager.getInstance()

    fun clearIfEnded() {
        if (activity.tabs.any { it.privateTab }) return
        profile?.let {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) WebStorageCompat.deleteBrowsingData(it.webStorage) {}
            else { it.cookieManager.removeAllCookies(null); it.webStorage.deleteAllData() }
            it.geolocationPermissions.clearAll()
        }
        name?.let { runCatching { ProfileStore.getInstance().deleteProfile(it) } }
        name = null
        profile = null
        if (restricted) {
            CookieManager.getInstance().setAcceptCookie(true)
            restricted = false
        }
    }

    fun selected(tab: BrowserTab) {
        if (restrictedMode) CookieManager.getInstance().setAcceptCookie(!tab.privateTab)
    }
}

class PrivateActivity : MainActivity() {
    override val privateWindow = true
    companion object { private var configured = false; private const val SUFFIX = "remmium_private" }
    override fun onCreate(savedInstanceState: Bundle?) {
        if (!configured) {
            if (Build.VERSION.SDK_INT >= 28) WebView.setDataDirectorySuffix(SUFFIX)
            else if (WebViewFeature.isStartupFeatureSupported(this, WebViewFeature.STARTUP_FEATURE_SET_DATA_DIRECTORY_SUFFIX))
                ProcessGlobalConfig.apply(ProcessGlobalConfig().setDataDirectorySuffix(this, SUFFIX))
            File(applicationInfo.dataDir, "app_webview_$SUFFIX").deleteRecursively()
            configured = true
        }
        super.onCreate(savedInstanceState)
    }

    override fun onDestroy() {
        if (isFinishing) {
            tabs.forEach { it.web.clearCache(true); it.web.clearFormData() }
            CookieManager.getInstance().removeAllCookies(null)
            WebStorage.getInstance().deleteAllData()
            GeolocationPermissions.getInstance().clearAll()
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) WebStorageCompat.deleteBrowsingData(WebStorage.getInstance()) {}
        }
        super.onDestroy()
    }
}
