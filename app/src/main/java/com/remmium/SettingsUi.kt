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
    private val store = activity.store
    fun show() {
        val panel = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(20, 10, 20, 10) }
        fun label(text: String) = panel.addView(TextView(activity).apply { this.text = text; textSize = 14f; setPadding(0, 12, 0, 4) })
        fun spinner(items: List<String>, index: Int): Spinner = Spinner(activity).apply {
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, items)
            setSelection(index.coerceIn(items.indices)); panel.addView(this)
        }
        val themes = listOf("system", "light", "dark")
        label("Theme")
        val theme = spinner(listOf("Follow system", "Light", "Dark"), themes.indexOf(store.text("theme", "system")))
        val darkContent = CheckBox(activity).apply {
            text = "Dark web content"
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
        val iconButton = Button(activity).apply { isAllCaps = false; text = "App icon · Icon ${LauncherIcons.selected(activity)}" }
        panel.addView(iconButton)
        iconButton.setOnClickListener { LauncherIcons.show(activity) { iconButton.text = "App icon · Icon $it" } }
        label("Search engine")
        val current = store.text("search", SearchEngines.urls.first())
        val engine = spinner(SearchEngines.names, SearchEngines.urls.indexOf(current).takeIf { it >= 0 } ?: 4)
        val custom = EditText(activity).apply {
            hint = "Custom search URL with %s"; setSingleLine(); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(current); panel.addView(this)
            visibility = if (engine.selectedItemPosition == 4) android.view.View.VISIBLE else android.view.View.GONE
        }
        engine.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, view: android.view.View?, position: Int, id: Long) { custom.visibility = if (position == 4) android.view.View.VISIBLE else android.view.View.GONE }
        }
        val options = listOf(
            Triple("media", "Media grabber", true), Triple("english", "Request sites in English", true),
            Triple("external", "Allow links to open other apps", false),
            Triple("adblock", "Ad blocking", true), Triple("redirectBlock", "Block popups and automatic redirects", true)
        )
        val boxes = options.map { (key, text, default) -> CheckBox(activity).apply { this.text = text; isChecked = store.flag(key, default); panel.addView(this) } }
        label("Download threads")
        val threads = spinner((1..16).map { it.toString() }, store.prefs.getInt("threads", 4) - 1)
        label("Simultaneous downloads")
        val simultaneous = spinner(listOf("0 = Unlimited") + (1..10).map { it.toString() }, store.prefs.getInt("simultaneous", 3))
        label("Global speed limit (KB/s, 0 = off)")
        val speed = EditText(activity).apply { inputType = InputType.TYPE_CLASS_NUMBER; setText(store.prefs.getInt("speed", 0).toString()); panel.addView(this) }
        val dialog = AlertDialog.Builder(activity).setTitle("Settings").setView(ScrollView(activity).apply { addView(panel) })
            .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create()
        fun action(text: String, callback: () -> Unit) {
            panel.addView(Button(activity).apply { this.text = text; isAllCaps = false; setOnClickListener { dialog.dismiss(); callback() } })
        }
        action("Set as default browser") { defaultBrowser() }
        action("Filter lists") { FilterUi(activity).show() }
        action("Clear browsing data") { PrivacyUi(activity).show() }
        action("Reset site permissions") { activity.sitePermissions.clearForSite() }
        action("Download folder · ${DownloadFolder.label(activity)}") { DownloadFolder.choose(activity) }
        action("Export backup") { activity.backup.export() }
        action("Restore backup") { activity.backup.import() }
        action("About") { about() }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val search = SearchEngines.urls.getOrNull(engine.selectedItemPosition) ?: custom.text.toString().trim()
            val limit = speed.text.toString().toIntOrNull()
            if (!SearchEngines.valid(search) || limit == null || limit !in 0..1_000_000) { activity.notice("Enter a valid search URL and speed limit"); return@setOnClickListener }
            val recreate = store.text("theme", "system") != themes[theme.selectedItemPosition] || store.flag("darkContent", true) != darkContent.isChecked || options.indices.any { i -> options[i].first in listOf("media", "english") && store.flag(options[i].first, options[i].third) != boxes[i].isChecked }
            val editor = store.prefs.edit().putString("theme", themes[theme.selectedItemPosition]).putString("search", search)
                .putBoolean("darkContent", darkContent.isChecked)
                .putInt("threads", threads.selectedItemPosition + 1).putInt("simultaneous", simultaneous.selectedItemPosition).putInt("speed", limit)
            options.forEachIndexed { index, option -> editor.putBoolean(option.first, boxes[index].isChecked) }
            if (!editor.commit()) { activity.notice("Settings could not be saved"); return@setOnClickListener }
            Downloads.schedule()
            activity.persist()
            dialog.dismiss()
            if (recreate) activity.recreate()
        }
    }

    private fun about() {
        val version = activity.packageManager.getPackageInfo(activity.packageName, 0).versionName.orEmpty()
        val url = "https://github.com/dp-sys"
        val message = android.text.SpannableString("Developer: Mariappan\nVersion: $version\n\n$url")
        val dialog = AlertDialog.Builder(activity).setTitle("About Remmium").setMessage(message).setPositiveButton("Close", null).create()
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
