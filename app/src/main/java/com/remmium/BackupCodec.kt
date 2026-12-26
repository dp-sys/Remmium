package com.remmium

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

data class RemmiumBackup(val settings: Map<String, Any>, val folders: List<String>, val bookmarks: List<LibraryEntry>,
    val shortcuts: List<LibraryEntry>, val filters: List<FilterList>, val elements: Map<String, List<String>>)

object BackupCodec {
    private val flags = setOf("media", "english", "external", "darkContent", "adblock", "redirectBlock")
    private val numbers = mapOf("threads" to 1..16, "simultaneous" to 1..10, "speed" to 0..1_000_000)
    private fun validHost(host: String) = host.length in 1..253 && host.none { it.isWhitespace() || it in "/?#@" } && !Uri.parse("https://$host").host.isNullOrBlank()
    private fun validSiteKey(key: String) = key.startsWith("site:") && key.substringAfterLast(':') in setOf("adOff", "darkOff", "desktop") && validHost(key.removePrefix("site:").substringBeforeLast(':'))
    private fun setting(key: String) = key in flags || key in numbers || key in listOf("theme", "search") || validSiteKey(key)
    private fun validateSetting(key: String, value: Any): Any {
        return when {
            key == "theme" -> (value as String).also { require(it in listOf("system", "light", "dark")) }
            key == "search" -> (value as String).also { require(SearchEngines.valid(it)) }
            key in flags || validSiteKey(key) -> value as Boolean
            key in numbers -> (value as Number).toInt().also { require(it.toDouble() == value.toDouble() && it in numbers.getValue(key)) }
            else -> error("Unknown setting")
        }
    }
    private fun url(value: String): String {
        val uri = Uri.parse(value)
        require(value.length <= 8192 && uri.scheme in listOf("http", "https") && !uri.host.isNullOrBlank() && uri.userInfo == null && value.none { it.isISOControl() })
        return value
    }

    fun encode(activity: MainActivity): String {
        val prefs = activity.store.prefs.all
        val settings = JSONObject()
        prefs.forEach { (key, value) -> if (setting(key) && value != null) settings.put(key, validateSetting(key, value)) }
        val elements = JSONObject()
        prefs.keys.filter { it.startsWith("elements:") && validHost(it.removePrefix("elements:")) }.forEach { key ->
            elements.put(key.removePrefix("elements:"), JSONArray(ElementPicker.selectors(activity.store, key.removePrefix("elements:"))))
        }
        fun entries(kind: String) = JSONArray(activity.library.entries(kind).map { JSONObject().put("title", it.title).put("url", it.url).put("folder", it.folder) })
        val filters = JSONArray(AdBlocker.lists().map { JSONObject().put("url", it.url).put("enabled", it.enabled) })
        return JSONObject().put("version", 1).put("settings", settings).put("folders", JSONArray(activity.library.folders().filter { it.isNotBlank() }))
            .put("bookmarks", entries("bookmark")).put("shortcuts", entries("shortcut")).put("filters", filters).put("elements", elements).toString(2)
    }

    fun decode(text: String): RemmiumBackup {
        val root = JSONObject(text)
        require(root.getInt("version") == 1)
        val rawSettings = root.getJSONObject("settings")
        require(rawSettings.length() <= 3000)
        val settings = rawSettings.keys().asSequence().associateWith { validateSetting(it, rawSettings.get(it)) }
        val folderArray = root.getJSONArray("folders")
        require(folderArray.length() <= 1000)
        val folders = List(folderArray.length()) { folderArray.getString(it).also { name -> require(name.isNotBlank() && name.length <= 100 && name.none { c -> c.isISOControl() }) } }
        require(folders.distinct().size == folders.size)
        fun entries(key: String, kind: String): List<LibraryEntry> {
            val array = root.getJSONArray(key); require(array.length() <= 10_000)
            return List(array.length()) { i ->
                val item = array.getJSONObject(i)
                val title = item.getString("title"); require(title.length in 1..1000)
                val folder = item.optString("folder"); require(folder.isBlank() || kind == "bookmark" && folder in folders)
                LibraryEntry(0, kind, title, url(item.getString("url")), folder, 0)
            }
        }
        val filters = root.getJSONArray("filters").let { array ->
            require(array.length() <= 100)
            List(array.length()) { i -> array.getJSONObject(i).let { FilterList(AdBlocker.normalize(url(it.getString("url"))), it.getBoolean("enabled")) } }
        }
        require(filters.map { it.url }.distinct().size == filters.size)
        val blocked = root.getJSONObject("elements")
        require(blocked.length() <= 3000)
        val elements = blocked.keys().asSequence().associateWith { host ->
            require(validHost(host))
            val array = blocked.getJSONArray(host); require(array.length() <= 2000)
            List(array.length()) { index ->
                array.getString(index).also { selector -> require(selector.length in 1..1000 && selector.none { c -> c in "{}" || c.isISOControl() }) }
            }
        }
        return RemmiumBackup(settings, folders, entries("bookmarks", "bookmark"), entries("shortcuts", "shortcut"), filters, elements)
    }

    fun apply(activity: MainActivity, backup: RemmiumBackup) {
        val library = activity.library
        val oldBookmarks = library.entries("bookmark")
        val oldShortcuts = library.entries("shortcut")
        val oldFolders = library.folders()
        library.restore(backup.bookmarks, backup.shortcuts, backup.folders)
        val editor = activity.store.prefs.edit()
        activity.store.prefs.all.keys.filter { setting(it) || it.startsWith("elements:") }.forEach { editor.remove(it) }
        backup.settings.forEach { (key, value) ->
            when (value) {
                is String -> editor.putString(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
            }
        }
        backup.elements.forEach { (host, selectors) -> editor.putString("elements:$host", JSONArray(selectors).toString()) }
        if (!editor.commit()) {
            library.restore(oldBookmarks, oldShortcuts, oldFolders)
            error("Could not save settings")
        }
        AdBlocker.change(backup.filters)
    }
}
