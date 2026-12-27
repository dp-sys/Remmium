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

class PrivateSession(private val activity: MainActivity, retained: State? = null) {
    data class State(val profileName: String?, val flags: Map<String, Boolean>, val elements: Map<String, List<String>>, val downloadSession: String)
    val multiProfile = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
    private var name: String? = retained?.profileName
    private var profile: Profile? = null
    private var restricted = false
    var downloadSession = retained?.downloadSession.orEmpty()
        private set
    val separateWindow = !activity.privateWindow && !multiProfile && (Build.VERSION.SDK_INT >= 28 || WebViewFeature.isStartupFeatureSupported(activity, WebViewFeature.STARTUP_FEATURE_SET_DATA_DIRECTORY_SUFFIX))
    val restrictedMode get() = !activity.privateWindow && !multiProfile && !separateWindow
    private val siteFlags = java.util.concurrent.ConcurrentHashMap<String, Boolean>(retained?.flags.orEmpty())
    private val elementRules = java.util.concurrent.ConcurrentHashMap<String, List<String>>(retained?.elements.orEmpty())
    private val prefix = "remmium-private-"

    init {
        if (multiProfile && !activity.privateWindow) {
            val store = ProfileStore.getInstance()
            store.allProfileNames.filter { it.startsWith(prefix) && it != name }.forEach { runCatching { store.deleteProfile(it) } }
        }
    }

    fun open(url: String = "about:blank") {
        if (activity.privateWindow || multiProfile) activity.newTab(url, privateTab = true)
        else if (separateWindow) {
            activity.startActivity(privateIntent().putExtra("newIncognito", true).putExtra("incognitoUrl", url))
        } else {
            activity.notice("Limited private mode: cookies and scripts are disabled on this WebView")
            activity.newTab(url, privateTab = true)
        }
    }

    private fun privateIntent() = Intent(activity, PrivateActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        .putExtra("otherModeCount", activity.modeCount(false))
    fun switchWindow(privateMode: Boolean) {
        if (privateMode && separateWindow) activity.startActivity(privateIntent().putExtra("showTabSets", true).putExtra("tabSheetNoAnimation", true).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION))
        else if (!privateMode && activity.privateWindow) returnNormal(false, true)
    }
    fun closeWindow() {
        if (separateWindow) activity.startActivity(privateIntent().putExtra("closeIncognito", true).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION))
    }
    fun returnNormal(close: Boolean, showTabs: Boolean = false) {
        activity.startActivity(Intent(activity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            .putExtra("otherModeCount", if (close) 0 else activity.tabs.size).putExtra("showTabSets", showTabs).putExtra("tabSheetNoAnimation", showTabs)
            .apply { if (showTabs) addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION) })
        if (close) activity.finish()
    }

    fun bind(web: BrowserWebView, privateTab: Boolean) {
        if (privateTab && downloadSession.isBlank()) downloadSession = UUID.randomUUID().toString()
        if (!privateTab || activity.privateWindow) return
        if (multiProfile) {
            val selected = name ?: (prefix + UUID.randomUUID().toString()).also { name = it }
            WebViewCompat.setProfile(web, selected)
            profile = WebViewCompat.getProfile(web)
            if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE) && WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_SHOULD_INTERCEPT_REQUEST)) profile?.serviceWorkerController?.setServiceWorkerClient(object : ServiceWorkerClient() {
                override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? =
                    if (AdBlocker.blocked(request, "") { site -> siteFlag(site, "adOff", true) }) AdBlocker.empty() else null
            })
        } else if (restrictedMode) {
            restricted = true
            CookieManager.getInstance().setAcceptCookie(false)
        }
    }

    fun cookies(tab: BrowserTab): CookieManager = if (tab.privateTab && multiProfile && !activity.privateWindow) profile!!.cookieManager else CookieManager.getInstance()

    fun clearIfEnded() {
        if (activity.tabs.any { it.privateTab }) return
        if (downloadSession.isNotBlank()) { Downloads.endPrivateSession(downloadSession); downloadSession = "" }
        siteFlags.clear(); elementRules.clear()
        if (activity.privateWindow) (activity as? PrivateActivity)?.clearPrivateData()
        val previousProfile = profile ?: name?.let { runCatching { ProfileStore.getInstance().getProfile(it) }.getOrNull() }
        previousProfile?.let {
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
    fun siteFlag(host: String, key: String, privateTab: Boolean): Boolean = if (privateTab) siteFlags["$host:$key"] ?: activity.store.flag("site:$host:$key") else activity.store.flag("site:$host:$key")
    fun setSiteFlag(host: String, key: String, value: Boolean, privateTab: Boolean) {
        if (privateTab) siteFlags["$host:$key"] = value else activity.store.put("site:$host:$key", value)
    }
    fun elements(host: String, privateTab: Boolean) = if (privateTab) elementRules[host] ?: ElementPicker.selectors(activity.store, host) else ElementPicker.selectors(activity.store, host)
    fun setElements(host: String, rules: List<String>, privateTab: Boolean) {
        if (privateTab) elementRules[host] = rules.toList() else activity.store.put("elements:$host", org.json.JSONArray(rules).toString())
    }
    fun retainedState() = State(name, siteFlags.toMap(), elementRules.toMap(), downloadSession)
}

class PrivateActivity : MainActivity() {
    override val privateWindow = true
    companion object { private var configured = false; private const val SUFFIX = "remmium_private" }
    override fun onCreate(savedInstanceState: Bundle?) {
        val restoring = TaskTabs.restore(this, savedInstanceState) != null || lastNonConfigurationInstance != null
        if (!configured) {
            if (Build.VERSION.SDK_INT >= 28) WebView.setDataDirectorySuffix(SUFFIX)
            else if (WebViewFeature.isStartupFeatureSupported(this, WebViewFeature.STARTUP_FEATURE_SET_DATA_DIRECTORY_SUFFIX))
                ProcessGlobalConfig.apply(ProcessGlobalConfig().setDataDirectorySuffix(this, SUFFIX))
            if (!restoring) File(applicationInfo.dataDir, "app_webview_$SUFFIX").deleteRecursively()
            configured = true
        } else if (!restoring) clearPrivateData()
        super.onCreate(savedInstanceState)
    }

    internal fun clearPrivateData() {
        CookieManager.getInstance().removeAllCookies(null)
        WebStorage.getInstance().deleteAllData()
        WebViewDatabase.getInstance(this).clearFormData()
        GeolocationPermissions.getInstance().clearAll()
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) WebStorageCompat.deleteBrowsingData(WebStorage.getInstance()) {}
    }

    override fun onDestroy() {
        if (isFinishing) {
            tabs.forEach { it.liveWeb?.apply { clearCache(true); clearFormData() } }
            clearPrivateData()
        }
        super.onDestroy()
    }
}
