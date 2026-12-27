package com.remmium

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class SavedTab(val id: String, val url: String, val title: String, val visitedPage: Boolean = url != "about:blank")

class BrowserStore(context: Context) {
    @Suppress("DEPRECATION")
    val prefs = context.getSharedPreferences("browser", Context.MODE_PRIVATE or Context.MODE_MULTI_PROCESS)
    fun text(key: String, default: String = "") = prefs.getString(key, default) ?: default
    fun flag(key: String, default: Boolean = false) = prefs.getBoolean(key, default)
    fun put(key: String, value: String) = prefs.edit().putString(key, value).apply()
    fun put(key: String, value: Boolean) = prefs.edit().putBoolean(key, value).apply()

    fun restore(): List<SavedTab> = runCatching {
        val array = JSONArray(text("tabs", "[]"))
        List(array.length()) { i ->
            val item = array.get(i)
            val url = if (item is JSONObject) item.getString("url") else item as String
            val id = (item as? JSONObject)?.optString("id")?.takeIf { runCatching { UUID.fromString(it).toString() == it }.getOrDefault(false) } ?: UUID.randomUUID().toString()
            SavedTab(id, url, (item as? JSONObject)?.optString("title")?.ifBlank { url } ?: if (url == "about:blank") "New tab" else url,
                (item as? JSONObject)?.optBoolean("visitedPage", url != "about:blank") ?: (url != "about:blank"))
        }
    }.getOrDefault(emptyList())

    fun save(tabs: List<SavedTab>, selected: Int) {
        val entries = JSONArray(tabs.map { JSONObject().put("id", it.id).put("url", it.url).put("title", it.title).put("visitedPage", it.visitedPage) })
        prefs.edit().putString("tabs", entries.toString()).putInt("selected", selected).apply()
    }

    val selected get() = prefs.getInt("selected", 0)
}
