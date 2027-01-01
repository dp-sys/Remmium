package com.remmium

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

enum class BackupPart(val label: String) { SETTINGS("Settings"), BOOKMARKS("Bookmarks"), SHORTCUTS("Shortcuts"), FILTERS("Filter list URLs"), ELEMENTS("Blocked elements"), HISTORY("History") }

data class RemmiumBackup(val settings: Map<String, Any>?, val folders: List<String>?, val bookmarks: List<LibraryEntry>?,
    val shortcuts: List<LibraryEntry>?, val filters: List<FilterList>?, val elements: Map<String, List<String>>?, val history: List<LibraryEntry>?) {
    fun parts() = listOfNotNull(settings?.let { BackupPart.SETTINGS }, bookmarks?.let { BackupPart.BOOKMARKS }, shortcuts?.let { BackupPart.SHORTCUTS }, filters?.let { BackupPart.FILTERS }, elements?.let { BackupPart.ELEMENTS }, history?.let { BackupPart.HISTORY })
}

object BackupCodec {
    private val flags = setOf("media", "english", "external", "darkContent", "adblock", "redirectBlock", "filterAutoUpdate", GoogleSuggestions.NORMAL_KEY, GoogleSuggestions.INCOGNITO_KEY)
    private val numbers = mapOf("threads" to 1..16, "simultaneous" to 0..10, "speed" to 0..1_000_000, "appIcon" to 1..LauncherIcons.count, "menuRows" to 1..3, "menuCols" to 3..5, "zoom" to 50..150)
    private fun validHost(host: String) = host.length in 1..253 && host.none { it.isWhitespace() || it in "/?#@" } && !Uri.parse("https://$host").host.isNullOrBlank()
    private fun validSiteKey(key: String) = key.startsWith("site:") && key.substringAfterLast(':') in setOf("adOff", "darkOff", "desktop") && validHost(key.removePrefix("site:").substringBeforeLast(':'))
    private fun setting(key: String) = key in flags || key in numbers || key in listOf("theme", "search", MenuOrder.KEY, UpdateFrequency.KEY, HistoryRetention.KEY, ShortcutSort.KEY) || validSiteKey(key)
    private fun validateSetting(key: String, value: Any): Any {
        return when {
            key == "theme" -> (value as String).also { require(it in listOf("system", "light", "dark")) }
            key == "search" -> (value as String).also { require(SearchEngines.valid(it)) }
            key == MenuOrder.KEY -> (value as String).also { MenuOrder.decode(it) }
            key == UpdateFrequency.KEY -> (value as String).also { require(UpdateFrequency.entries.any { item -> item.key == it }) }
            key == HistoryRetention.KEY -> (value as String).also { require(HistoryRetention.entries.any { item -> item.key == it }) }
            key == ShortcutSort.KEY -> (value as String).also { require(ShortcutSort.entries.any { item -> item.key == it }) }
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

    fun encode(activity: MainActivity, parts: Set<BackupPart>): String = activity.library.ordered {
        require(parts.isNotEmpty())
        val prefs = activity.store.prefs.all
        val root = JSONObject().put("version", 2)
        if (BackupPart.SETTINGS in parts) {
            val settings = JSONObject(mapOf("theme" to "system", "search" to SearchEngines.urls.first(), "media" to true, "english" to true, "external" to false,
                "darkContent" to true, "adblock" to true, "redirectBlock" to true, "filterAutoUpdate" to false, "threads" to 4, "simultaneous" to 3, "speed" to 0, MenuOrder.KEY to "[]", "menuRows" to 2, "menuCols" to 5, "zoom" to 100, UpdateFrequency.KEY to UpdateFrequency.DAILY.key))
            prefs.forEach { (key, value) -> if (setting(key) && value != null) settings.put(key, validateSetting(key, value)) }
            settings.put(GoogleSuggestions.NORMAL_KEY, GoogleSuggestions.enabled(activity.store, false))
            settings.put(GoogleSuggestions.INCOGNITO_KEY, GoogleSuggestions.enabled(activity.store, true))
            settings.put(HistoryRetention.KEY, HistoryRetention.selected(activity.store).key)
            settings.put(ShortcutSort.KEY, ShortcutSort.selected(activity.store).key)
            settings.put("appIcon", LauncherIcons.selected(activity))
            root.put("settings", settings)
        }
        if (BackupPart.ELEMENTS in parts) {
            val elements = JSONObject()
            prefs.keys.filter { it.startsWith("elements:") && validHost(it.removePrefix("elements:")) }.forEach { key ->
                elements.put(key.removePrefix("elements:"), JSONArray(ElementPicker.selectors(activity.store, key.removePrefix("elements:"))))
            }
            root.put("elements", elements)
        }
        fun entries(kind: String) = JSONArray(
            (if (kind == "shortcut") ShortcutSort.OLDEST.ordered(activity.library.entries(kind)) else activity.library.entries(kind)).map {
                JSONObject().put("title", it.title).put("url", it.url).put("folder", it.folder).put("time", it.time).apply {
                    if (kind == "shortcut") put("position", it.shortcutPosition)
                }
            })
        if (BackupPart.BOOKMARKS in parts) root.put("folders", JSONArray(activity.library.folders().filter { it.isNotBlank() })).put("bookmarks", entries("bookmark"))
        if (BackupPart.SHORTCUTS in parts) root.put("shortcuts", entries("shortcut"))
        if (BackupPart.HISTORY in parts) root.put("history", entries("history")).put("searches", entries("search"))
        if (BackupPart.FILTERS in parts) root.put("filters", JSONArray(AdBlocker.lists().map { JSONObject().put("url", it.url).put("enabled", it.enabled) }))
        root.toString(2)
    }

    fun decode(text: String): RemmiumBackup {
        val root = JSONObject(text)
        val version = root.getInt("version")
        require(version in 1..2)
        val settings = if (root.has("settings")) root.getJSONObject("settings").let { rawSettings ->
            require(rawSettings.length() <= 3000)
            rawSettings.keys().asSequence().associateWith { validateSetting(it, rawSettings.get(it)) }
        } else null
        val folders = if (root.has("bookmarks")) root.getJSONArray("folders").let { folderArray ->
            require(folderArray.length() <= 1000)
            List(folderArray.length()) { folderArray.getString(it).also { name -> require(name.isNotBlank() && name.length <= 100 && name.none { c -> c.isISOControl() }) } }.also { require(it.distinct().size == it.size) }
        } else null
        fun entries(key: String, kind: String): List<LibraryEntry>? {
            if (!root.has(key)) return null
            val array = root.getJSONArray(key); require(array.length() <= 100_000)
            return List(array.length()) { i ->
                val item = array.getJSONObject(i)
                val title = item.getString("title"); require(title.length in 1..1000)
                val folder = item.optString("folder"); require(folder.isBlank() || kind == "bookmark" && folder in folders.orEmpty())
                val time = item.optLong("time", System.currentTimeMillis()).also { require(it >= 0) }
                val position = if (kind == "shortcut") item.optInt("position", 0).also { require(it >= 0) } else 0
                LibraryEntry(0, kind, title, url(item.getString("url")), folder, time, position)
            }
        }
        val filters = if (root.has("filters")) root.getJSONArray("filters").let { array ->
            require(array.length() <= 100)
            List(array.length()) { i -> array.getJSONObject(i).let { FilterList(AdBlocker.normalize(url(it.getString("url"))), it.getBoolean("enabled")) } }
        }.let { if (version == 1) AdBlocker.migrateDefaults(it) else AdBlocker.unique(it) } else null
        val elements = if (root.has("elements")) root.getJSONObject("elements").let { blocked ->
            require(blocked.length() <= 3000)
            blocked.keys().asSequence().associateWith { host ->
                require(validHost(host))
                val array = blocked.getJSONArray(host); require(array.length() <= 2000)
                List(array.length()) { index ->
                    array.getString(index).also { selector -> require(selector.length in 1..1000 && selector.none { c -> c in "{}" || c.isISOControl() }) }
                }
            }
        } else null
        val history = entries("history", "history")?.plus(entries("searches", "search").orEmpty())
        return RemmiumBackup(settings, folders, entries("bookmarks", "bookmark"), entries("shortcuts", "shortcut"), filters, elements, history).also { require(it.parts().isNotEmpty()) }
    }

    fun apply(activity: MainActivity, backup: RemmiumBackup) = activity.library.ordered {
        val library = activity.library
        val oldBookmarks = backup.bookmarks?.let { library.entries("bookmark") }
        val oldShortcuts = backup.shortcuts?.let { library.entries("shortcut") }
        val oldFolders = backup.folders?.let { library.folders() }
        val oldHistory = backup.history?.let { library.entries("history") + library.entries("search") }
        val retention = HistoryRetention.entries.firstOrNull { it.key == backup.settings?.get(HistoryRetention.KEY) }
            ?: HistoryRetention.selected(activity.store)
        val cutoff = retention.cutoff()?.takeIf { activity.store.flag(HistoryRetention.CONFIRMED) }
        val history = backup.history?.filter { cutoff == null || it.time >= cutoff }
        library.restore(backup.bookmarks, backup.shortcuts, backup.folders, history)
        val editor = activity.store.prefs.edit()
        if (backup.elements != null) activity.store.prefs.all.keys.filter { it.startsWith("elements:") }.forEach { editor.remove(it) }
        backup.settings?.filterKeys { it != "appIcon" }?.forEach { (key, value) ->
            when (value) {
                is String -> editor.putString(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
            }
        }
        backup.elements?.forEach { (host, selectors) -> editor.putString("elements:$host", JSONArray(selectors).toString()) }
        if (!editor.commit()) {
            library.restore(oldBookmarks, oldShortcuts, oldFolders, oldHistory)
            error("Could not save settings")
        }
        library.pruneHistory()
        backup.filters?.let { AdBlocker.change(it) }
        (backup.settings?.get("filterAutoUpdate") as? Boolean)?.let { AdBlocker.setAutoUpdate(it) }
        (backup.settings?.get("appIcon") as? Int)?.let { LauncherIcons.set(activity, it) }
    }
}
