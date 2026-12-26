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

    private val algorithmic = WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)

    private fun wantsDark(url: String) = activity.darkTheme && activity.store.flag("darkContent", true) && !tab.siteFlag(AdBlocker.host(url), "darkOff")

    fun beforeNavigation(url: String) {
        val desired = wantsDark(url)
        if (algorithmic)
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, desired)
        else if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK) && android.os.Build.VERSION.SDK_INT < 33)
            // Legacy force dark is deprecated for our target SDK; use the CSS fallback.
            WebSettingsCompat.setForceDark(settings, WebSettingsCompat.FORCE_DARK_OFF)
    }

    fun finished() {
        if (englishFallback) tab.web.evaluateJavascript(englishScript, null)
        beforeNavigation(tab.url)
        if (!algorithmic) {
            val script = if (wantsDark(tab.url)) darkScript else "if(window.__remmiumDarkStop)window.__remmiumDarkStop();"
            tab.web.evaluateJavascript(script, null)
        }
    }

    companion object {
        fun configureLocale(english: Boolean) {
            val locales = if (english) LocaleList(Locale.US) else Resources.getSystem().configuration.locales
            LocaleList.setDefault(locales)
            Locale.setDefault(locales.get(0))
        }
    }
}
