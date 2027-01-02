package com.remmium

import android.app.AlertDialog
import android.app.role.RoleManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.InputType
import android.widget.*

object SearchEngines {
    val names = listOf("Google", "DuckDuckGo", "Bing", "Brave", "Custom")
    val urls = listOf("https://www.google.com/search?q=%s", "https://duckduckgo.com/?q=%s", "https://www.bing.com/search?q=%s", "https://search.brave.com/search?q=%s")
    fun valid(value: String): Boolean {
        val uri = Uri.parse(value.replace("%s", "test"))
        return value.length <= 2000 && value.windowed(2).count { it == "%s" } == 1 && uri.scheme in listOf("http", "https") && !uri.host.isNullOrBlank() && uri.userInfo == null
    }
}

class SettingsUi(private val activity: MainActivity) {
    private val store = BrowserStore(activity)
    fun show() {
        val page = UiPage(activity, "Settings")
        val panel = page.body.apply { setPadding(activity.dips(14), 0, activity.dips(14), activity.dips(16)) }
        fun group(text: String) = panel.addView(Ui.section(activity, text))
        fun label(text: String) = panel.addView(Ui.text(activity, text, 14f, activity.uiColor(R.attr.uiSecondary)).apply { setPadding(activity.dips(12), activity.dips(10), activity.dips(12), activity.dips(2)) })
        fun spinner(items: List<String>, index: Int): Spinner = Spinner(activity).apply {
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, items)
            minimumHeight = activity.dips(48); setPadding(activity.dips(12), 0, activity.dips(12), 0)
            setSelection(index.coerceIn(items.indices)); panel.addView(this, LinearLayout.LayoutParams(-1, -2))
        }
        val themes = listOf("system", "light", "dark")
        group("Profiles")
        panel.addView(Ui.row(activity, "Manage profiles") { activity.switchProfiles(true) })
        group("Appearance")
        label("Theme")
        val theme = spinner(listOf("Follow system", "Light", "Dark"), themes.indexOf(store.text("theme", "system")))
        val darkContent = Switch(activity).apply {
            text = "Dark web content"
            minHeight = activity.dips(52); setPadding(activity.dips(12), 0, activity.dips(12), 0)
            isChecked = store.flag("darkContent", true)
            visibility = if (themes[theme.selectedItemPosition] == "dark") android.view.View.VISIBLE else android.view.View.GONE
            panel.addView(this)
        }
        theme.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                darkContent.visibility = if (themes[position] == "dark") android.view.View.VISIBLE else android.view.View.GONE
            }
        }
        val iconButton = Ui.button(activity, "App icon · Icon ${LauncherIcons.selected(activity)}") {}
        iconButton.gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
        iconButton.setTextColor(activity.uiColor(R.attr.uiText))
        panel.addView(iconButton)
        iconButton.setOnClickListener { LauncherIcons.show(activity) { iconButton.text = "App icon · Icon $it"; activity.libraryUi.renderShortcuts() } }
        label("Menu rows")
        val menuRows = spinner((1..3).map { it.toString() }, store.prefs.getInt("menuRows", 2) - 1)
        label("Menu cols")
        val menuCols = spinner((3..5).map { it.toString() }, store.prefs.getInt("menuCols", 5) - 3)
        val oldZoom = store.prefs.getInt("zoom", 100).coerceIn(50, 150)
        val zoomLabel = Ui.text(activity, "Default zoom · $oldZoom%", 14f, activity.uiColor(R.attr.uiSecondary)).apply { setPadding(activity.dips(12), activity.dips(10), activity.dips(12), 0) }
        panel.addView(zoomLabel)
        val zoomRow = LinearLayout(activity).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
        val zoom = SeekBar(activity).apply { max = 100; progress = oldZoom - 50; contentDescription = "Default zoom" }
        zoom.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { zoomLabel.text = "Default zoom · ${progress + 50}%" }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        zoomRow.addView(zoom, LinearLayout.LayoutParams(0, -2, 1f))
        zoomRow.addView(Ui.iconButton(activity, R.drawable.ic_reload, "Reset default zoom to 100%") { zoom.progress = 50 })
        panel.addView(zoomRow)
        group("General")
        label("Search engine")
        val current = store.text("search", SearchEngines.urls.first())
        val engine = spinner(SearchEngines.names, SearchEngines.urls.indexOf(current).takeIf { it >= 0 } ?: 4)
        val custom = Ui.field(activity, "Custom search URL with %s").apply {
            setSingleLine(); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(current); panel.addView(this)
            visibility = if (engine.selectedItemPosition == 4) android.view.View.VISIBLE else android.view.View.GONE
        }
        engine.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, view: android.view.View?, position: Int, id: Long) { custom.visibility = if (position == 4) android.view.View.VISIBLE else android.view.View.GONE }
        }
        val options = listOf(
            Triple(GoogleSuggestions.NORMAL_KEY, "Google suggestions (Normal)", true),
            Triple(GoogleSuggestions.INCOGNITO_KEY, "Google suggestions (Incognito)", false),
            Triple("media", "Media grabber", true), Triple("english", "Request sites in English", true),
            Triple("external", "Allow links to open other apps", false),
            Triple("adblock", "Ad blocking", true), Triple("redirectBlock", "Block popups and automatic redirects", true)
        )
        val boxes = options.map { (key, text, default) ->
            if (key == "external") group("Privacy")
            Switch(activity).apply { this.text = text; isChecked = store.flag(key, default); minHeight = activity.dips(52); setPadding(activity.dips(12), activity.dips(8), activity.dips(12), activity.dips(8)); panel.addView(this) }
        }
        val oldRetention = HistoryRetention.selected(store)
        label("Keep history for")
        if (!store.flag(HistoryRetention.CONFIRMED)) label("By default, entries older than 90 days are removed.")
        val retention = spinner(HistoryRetention.entries.map { it.label }, oldRetention.ordinal)
        group("Downloads")
        label("Download threads")
        val threads = spinner((1..16).map { it.toString() }, store.prefs.getInt("threads", 4) - 1)
        label("Simultaneous downloads")
        val simultaneous = spinner(listOf("0 = Unlimited") + (1..10).map { it.toString() }, store.prefs.getInt("simultaneous", 3))
        label("Global speed limit (KB/s, 0 = off)")
        val speed = Ui.field(activity).apply { inputType = InputType.TYPE_CLASS_NUMBER; setText(store.prefs.getInt("speed", 0).toString()); panel.addView(this) }
        val dialog = page.dialog
        fun action(text: String, callback: () -> Unit) {
            panel.addView(Ui.row(activity, text) { dialog.dismiss(); callback() })
        }
        action("Download folder · ${DownloadFolder.label(activity)}") { DownloadFolder.choose(activity) }
        group("Incognito privacy")
        action("Incognito lock · ${if (activity.incognitoLock.enabled) "On" else "Off"}") { activity.incognitoLock.configure() }
        group("Browser")
        action("Set as default browser") { defaultBrowser() }
        action("Filter lists") { FilterUi(activity).show() }
        action("Clear browsing data") { PrivacyUi(activity).show() }
        action("Reset site permissions") { activity.sitePermissions.clearForSite() }
        action("App permissions") { PermissionUi.openSettings(activity) }
        group("Backup")
        action("Export backup") { activity.backup.export() }
        action("Restore backup") { activity.backup.import() }
        action("About") { about() }
        page.action("Cancel") { dialog.dismiss() }
        page.action("Save") save@{
            val search = SearchEngines.urls.getOrNull(engine.selectedItemPosition) ?: custom.text.toString().trim()
            val limit = speed.text.toString().toIntOrNull()
            if (!SearchEngines.valid(search) || limit == null || limit !in 0..1_000_000) { activity.notice("Enter a valid search URL and speed limit"); return@save }
            val recreate = store.text("theme", "system") != themes[theme.selectedItemPosition] || store.flag("darkContent", true) != darkContent.isChecked || options.indices.any { i -> options[i].first in listOf("media", "english") && store.flag(options[i].first, options[i].third) != boxes[i].isChecked }
            val editor = store.prefs.edit().putString("theme", themes[theme.selectedItemPosition]).putString("search", search)
                .putBoolean("darkContent", darkContent.isChecked)
                .putInt("menuRows", menuRows.selectedItemPosition + 1).putInt("menuCols", menuCols.selectedItemPosition + 3).putInt("zoom", zoom.progress + 50)
                .putInt("threads", threads.selectedItemPosition + 1).putInt("simultaneous", simultaneous.selectedItemPosition).putInt("speed", limit)
            options.forEachIndexed { index, option -> editor.putBoolean(option.first, boxes[index].isChecked) }
            val newRetention = HistoryRetention.entries[retention.selectedItemPosition]
            if (newRetention != oldRetention) editor.putString(HistoryRetention.KEY, newRetention.key).putBoolean(HistoryRetention.CONFIRMED, true)
            if (!editor.commit()) { activity.notice("Settings could not be saved"); return@save }
            if (newRetention != oldRetention) activity.historyRetention.cleanup()
            activity.updateSuggestions()
            Downloads.schedule()
            activity.persist()
            dialog.dismiss()
            if (recreate) activity.recreate()
            else if (oldZoom != zoom.progress + 50) activity.tabs.forEach { it.applyDefaultZoom(zoom.progress + 50, oldZoom) }
        }
        page.show()
    }

    internal fun about() {
        val version = activity.packageManager.getPackageInfo(activity.packageName, 0).versionName.orEmpty()
        val url = "https://github.com/dp-sys"
        val message = android.text.SpannableString("Developer: Mariappan\nVersion: $version\n\n$url")
        val builder = BrowserAlert(activity).setTitle("About Remmium").setMessage(message).setPositiveButton("Close", null)
        if (!activity.privateWindow && !activity.hasPrivateSelection()) {
            builder.setNeutralButton("Update") { _, _ -> UpdateUi(activity).show() }
        }
        val dialog = builder.create()
        message.setSpan(object : android.text.style.ClickableSpan() {
            override fun onClick(widget: android.view.View) {
                dialog.dismiss()
                activity.newTab(url)
            }
        }, message.length - url.length, message.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        dialog.show()
        dialog.findViewById<TextView>(android.R.id.message)?.movementMethod = android.text.method.LinkMovementMethod.getInstance()
    }

    private fun defaultBrowser() {
        if (Build.VERSION.SDK_INT >= 29) {
            val manager = activity.getSystemService(RoleManager::class.java)
            if (manager.isRoleAvailable(RoleManager.ROLE_BROWSER) && !manager.isRoleHeld(RoleManager.ROLE_BROWSER)) {
                activity.startActivityForResult(manager.createRequestRoleIntent(RoleManager.ROLE_BROWSER), 942); return
            }
            if (manager.isRoleHeld(RoleManager.ROLE_BROWSER)) { activity.notice("Remmium is the default browser"); return }
        }
        runCatching { activity.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }.onFailure { activity.notice("Open Android default app settings") }
    }
}
