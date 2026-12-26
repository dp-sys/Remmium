package com.remmium

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class BrowserStore(context: Context) {
    @Suppress("DEPRECATION")
    val prefs = context.getSharedPreferences("browser", Context.MODE_PRIVATE or Context.MODE_MULTI_PROCESS)
    fun text(key: String, default: String = "") = prefs.getString(key, default) ?: default
    fun flag(key: String, default: Boolean = false) = prefs.getBoolean(key, default)
    fun put(key: String, value: String) = prefs.edit().putString(key, value).apply()
    fun put(key: String, value: Boolean) = prefs.edit().putBoolean(key, value).apply()

    fun restore(): List<String> = runCatching {
        val array = JSONArray(text("tabs", "[]"))
        List(array.length()) { array.getString(it) }
    }.getOrDefault(emptyList())

    fun save(urls: List<String>, selected: Int) {
        prefs.edit().putString("tabs", JSONArray(urls).toString()).putInt("selected", selected).apply()
    }

    val selected get() = prefs.getInt("selected", 0)
}
