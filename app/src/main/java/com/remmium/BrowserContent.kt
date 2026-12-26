package com.remmium

import android.os.LocaleList
import android.content.res.Resources
import android.graphics.Color
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.util.Locale

class BrowserContent(private val tab: BrowserTab) {
    private val activity = tab.activity
    private val settings get() = tab.web.settings
    private var englishFallback = false
    private val darkScript by lazy { activity.assets.open("dark.js").bufferedReader().use { it.readText() } }
    private val englishScript by lazy { activity.assets.open("english.js").bufferedReader().use { it.readText() } }

    fun install() {
        if (activity.store.flag("english", true)) {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT))
                WebViewCompat.addDocumentStartJavaScript(tab.web, englishScript, setOf("*"))
            else englishFallback = true
        }
    }

    private val algorithmic = WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)
    private var navigation = 0L

    private fun wantsDark(url: String) = activity.darkTheme && activity.store.flag("darkContent", true) && !tab.siteFlag(AdBlocker.host(url), "darkOff")

    fun beforeNavigation(url: String) {
        navigation++
        val desired = wantsDark(url)
        tab.web.setBackgroundColor(if (desired) Color.rgb(18, 18, 18) else Color.WHITE)
        nativeDarkening(desired && !settings.javaScriptEnabled)
    }

    private fun nativeDarkening(desired: Boolean) {
        if (algorithmic)
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, desired)
        else if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK) && android.os.Build.VERSION.SDK_INT < 33)
            WebSettingsCompat.setForceDark(settings, if (desired) WebSettingsCompat.FORCE_DARK_ON else WebSettingsCompat.FORCE_DARK_OFF)
    }

    fun visible(url: String) {
        if (url != tab.url || !settings.javaScriptEnabled) return
        if (!wantsDark(url)) {
            tab.web.evaluateJavascript("if(window.__remmiumDarkStop)window.__remmiumDarkStop();", null)
            return
        }
        val current = navigation
        nativeDarkening(false)
        tab.web.evaluateJavascript(darkScript) { result ->
            if (navigation != current || tab.url != url || !wantsDark(url)) return@evaluateJavascript
            // A provider may advertise native darkening and still leave an authored page light.
            // Prefer the page-level result, falling back to native darkening if injection failed.
            val handled = result == "true"
            nativeDarkening(!handled)
            android.util.Log.d("RemmiumTheme", "Dark content page=$handled nativeFallback=${!handled && algorithmic}")
        }
    }

    fun finished() {
        if (englishFallback) tab.web.evaluateJavascript(englishScript, null)
        beforeNavigation(tab.url)
        visible(tab.url)
    }

    companion object {
        fun configureLocale(english: Boolean) {
            val locales = if (english) LocaleList(Locale.US) else Resources.getSystem().configuration.locales
            LocaleList.setDefault(locales)
            Locale.setDefault(locales.get(0))
        }
    }
}
