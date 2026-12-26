package com.remmium

import android.os.LocaleList
import android.content.res.Resources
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

    private fun wantsDark(url: String) = activity.store.flag("darkContent") && !activity.store.flag("site:${AdBlocker.host(url)}:darkOff")

    fun beforeNavigation(url: String) {
        val desired = wantsDark(url)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING))
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, desired && activity.darkTheme)
        else if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK) && android.os.Build.VERSION.SDK_INT < 33)
            WebSettingsCompat.setForceDark(settings, if (desired && activity.darkTheme) WebSettingsCompat.FORCE_DARK_ON else WebSettingsCompat.FORCE_DARK_OFF)
    }

    fun finished() {
        if (englishFallback) tab.web.evaluateJavascript(englishScript, null)
        beforeNavigation(tab.url)
        val algorithmic = WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING) && activity.darkTheme
        if (wantsDark(tab.url) && !algorithmic) tab.web.evaluateJavascript(darkScript, null)
    }

    companion object {
        fun configureLocale(english: Boolean) {
            val locales = if (english) LocaleList(Locale.US) else Resources.getSystem().configuration.locales
            LocaleList.setDefault(locales)
            Locale.setDefault(locales.get(0))
        }
    }
}
