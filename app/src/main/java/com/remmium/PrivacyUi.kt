package com.remmium

import android.app.AlertDialog
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.WebStorage
import android.webkit.WebViewDatabase
import android.widget.*

class PrivacyUi(private val activity: MainActivity) {
    fun show() {
        if (activity.current.privateTab) { activity.notice("Close private tabs to clear private browsing data"); return }
        val panel = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 12, 24, 12) }
        val ranges = arrayOf("Last hour", "Last 24 hours", "Last 7 days", "All time")
        val spinner = Spinner(activity).apply { adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, ranges); setSelection(3) }
        panel.addView(TextView(activity).apply { text = "History time range" }); panel.addView(spinner)
        val types = listOf("History", "Cookies (all time)", "Cache (all time)", "Site storage (all time)", "Form and site permission data (all time)")
        val boxes = types.map { label -> CheckBox(activity).apply { text = label; isChecked = label == "History"; panel.addView(this) } }
        val allWeb = CheckBox(activity).apply { text = "All WebView browsing data (all time)"; if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DELETE_BROWSING_DATA)) panel.addView(this) }
        BrowserAlert(activity).setTitle("Clear browsing data").setView(Ui.scroll(activity, panel)).setNegativeButton("Cancel", null).setPositiveButton("Clear") { _, _ ->
            val now = System.currentTimeMillis()
            val start = when (spinner.selectedItemPosition) { 0 -> now - 3_600_000; 1 -> now - 86_400_000; 2 -> now - 604_800_000; else -> 0L }
            if (boxes[0].isChecked) activity.library.clearHistory(start) { success ->
                if (!activity.isDestroyed && !activity.isFinishing) {
                    activity.updateSuggestions()
                    activity.notice(if (success) "Selected browsing data cleared" else "Could not clear history")
                }
            }
            if (boxes.any { it.isChecked } || allWeb.isChecked) activity.clearTabStates()
            if (allWeb.isChecked && androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DELETE_BROWSING_DATA))
                androidx.webkit.WebStorageCompat.deleteBrowsingData(WebStorage.getInstance()) {}
            if (boxes[1].isChecked) CookieManager.getInstance().removeAllCookies { CookieManager.getInstance().flush() }
            if (boxes[2].isChecked) {
                activity.tabs.filterNot { it.privateTab }.forEach { it.liveWeb?.clearCache(true) }
                ShortcutIcons.clear(activity)
            }
            if (boxes[3].isChecked) WebStorage.getInstance().deleteAllData()
            if (boxes[4].isChecked) {
                WebViewDatabase.getInstance(activity).clearFormData()
                WebViewDatabase.getInstance(activity).clearHttpAuthUsernamePassword()
                activity.tabs.filterNot { it.privateTab }.forEach { it.liveWeb?.clearFormData() }
                GeolocationPermissions.getInstance().clearAll()
                val editor = activity.store.prefs.edit()
                activity.store.prefs.all.keys.filter { it.startsWith("perm:") }.forEach { editor.remove(it) }
                editor.apply()
            }
            if (!boxes[0].isChecked) {
                activity.updateSuggestions()
                activity.notice("Selected browsing data cleared")
            }
        }.show()
    }
}
