package com.remmium

import android.app.AlertDialog
import android.content.*
import android.widget.*
import android.view.View

fun MainActivity.menu() {
    val actions = listOf<Pair<String, () -> Unit>>(
        "Private tab" to { privacy.open() }, "Bookmarks" to { libraryUi.bookmarks() }, "Bookmark page" to { libraryUi.edit("bookmark") },
        "History" to { if (!current.privateTab) libraryUi.history() else notice("Private browsing has no history") },
        "Add shortcut" to { libraryUi.edit("shortcut") }, "Clear data" to { PrivacyUi(this).show() },
        "Block element" to { elementPicker.start() }, "Blocked elements" to { elementPicker.manage() },
        "Filters" to { FilterUi(this).show() }, "Site options" to { siteOptions() },
        "Downloads" to { DownloadsUi(this).show() },
        "Media" to { current.media.selectLast() },
        "New tab" to { newTab() }, "Find" to { findPage() }, "Desktop" to { current.toggleDesktop() },
        "Share" to { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, current.url), "Share link")) },
        "Copy link" to { (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Link", current.url)); notice("Copied") },
        "Theme" to { chooseTheme() }
    )
    grid("Menu", actions)
}
private fun MainActivity.siteOptions() {
    val host = AdBlocker.host(current.url)
    if (host.isBlank()) { notice("Open a web page first"); return }
    val keys = arrayOf("adOff", "darkOff", "desktop")
    val values = keys.map { store.flag("site:$host:$it") }.toBooleanArray()
    AlertDialog.Builder(this).setTitle(host).setMultiChoiceItems(arrayOf("Disable ad blocking", "Disable dark content", "Desktop mode"), values) { _, index, checked -> values[index] = checked }
        .setPositiveButton("Save") { _, _ ->
            keys.forEachIndexed { i, key -> store.put("site:$host:$key", values[i]) }
            if (current.desktop != values[2]) current.toggleDesktop() else current.web.reload()
        }.setNegativeButton("Cancel", null).show()
}

fun MainActivity.grid(title: String, actions: List<Pair<String, () -> Unit>>) {
    val sheet = GridLayout(this).apply { columnCount = 3; setPadding(8, 8, 8, 8) }
    val dialog = AlertDialog.Builder(this).setTitle(title).setView(sheet).create()
    actions.forEach { (label, action) ->
        sheet.addView(Button(this).apply { text = label; isAllCaps = false; setOnClickListener { dialog.dismiss(); action() } },
            GridLayout.LayoutParams().apply { width = 0; columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f) })
    }
    dialog.show()
}

private fun MainActivity.findPage() {
    val input = EditText(this).apply { hint = "Find in page" }
    val dialog = AlertDialog.Builder(this).setTitle("Find in page").setView(input)
        .setPositiveButton("Next", null).setNeutralButton("Previous", null)
        .setNegativeButton("Close") { _, _ -> current.web.clearMatches() }.create()
    input.addTextChangedListener(object : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { current.web.findAllAsync(s.toString()) }
        override fun afterTextChanged(s: android.text.Editable?) {}
    })
    dialog.show()
    dialog.getButton(-1).setOnClickListener { current.web.findNext(true) }
    dialog.getButton(-3).setOnClickListener { current.web.findNext(false) }
}
private fun MainActivity.chooseTheme() {
    val themes = arrayOf("system", "light", "dark")
    AlertDialog.Builder(this).setTitle("Theme").setSingleChoiceItems(themes, themes.indexOf(store.text("theme", "system"))) { d, i ->
        store.put("theme", themes[i]); persist(); d.dismiss(); recreate()
    }.show()
}
