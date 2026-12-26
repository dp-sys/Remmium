package com.remmium

import android.app.AlertDialog
import android.content.*
import android.widget.*
import android.view.View

fun MainActivity.menu() {
    val actions = listOf<Pair<String, () -> Unit>>(
        "Incognito tab" to { privacy.open() }, "Bookmarks" to { libraryUi.bookmarks() }, "Bookmark page" to { libraryUi.edit("bookmark") },
        "History" to { if (!current.privateTab) libraryUi.history() else notice("Private browsing has no history") },
        "Add shortcut" to { libraryUi.edit("shortcut") }, "Clear data" to { PrivacyUi(this).show() },
        "Block element" to { elementPicker.start() }, "Blocked elements" to { elementPicker.manage() },
        "Filters" to { FilterUi(this).show() }, "Site options" to { siteOptions() },
        "Downloads" to { DownloadsUi(this).show() },
        "Media" to { current.media.selectLast() },
        "New tab" to { newTab() }, "Find" to { findPage() }, "Desktop" to { current.toggleDesktop() },
        "Share" to { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, current.url), "Share link")) },
        "Share url qr" to { shareUrlQr() },
        "Copy link" to { (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Link", current.url)); notice("Copied") },
        "Settings" to { SettingsUi(this).show() }, "Scan QR" to { startActivityForResult(Intent(this, QrActivity::class.java), 940) },
        "Exit" to { persist(); if (privateWindow) finishAffinity() else finishAndRemoveTask() }
    )
    grid("Menu", actions)
}
private fun MainActivity.siteOptions() {
    val host = AdBlocker.host(current.url)
    if (host.isBlank()) { notice("Open a web page first"); return }
    val keys = arrayOf("adOff", "darkOff", "desktop")
    val tab = current
    val values = keys.map { tab.siteFlag(host, it) }.toBooleanArray()
    AlertDialog.Builder(this).setTitle(host).setMultiChoiceItems(arrayOf("Disable ad blocking", "Disable dark content", "Desktop mode"), values) { _, index, checked -> values[index] = checked }
        .setPositiveButton("Save") { _, _ ->
            keys.forEachIndexed { i, key -> tab.setSiteFlag(host, key, values[i]) }
            if (current.desktop != values[2]) current.toggleDesktop() else current.web.reload()
        }.setNegativeButton("Cancel", null).show()
}

fun MainActivity.grid(title: String, actions: List<Pair<String, () -> Unit>>) {
    val panel = Ui.column(this, 10)
    val dialog = Ui.bottom(this, Ui.scroll(this, panel))
    panel.addView(Ui.text(this, title, 18f).apply { setTypeface(null, android.graphics.Typeface.BOLD); setPadding(dips(10), dips(5), 0, dips(6)) })
    val pager = MenuPager(this, actions.filter { it.first != "Exit" }) { action -> dialog.dismiss(); action() }
    panel.addView(pager)
    panel.addView(pager.dots)
    val footer = LinearLayout(this).apply { gravity = android.view.Gravity.END or android.view.Gravity.CENTER_VERTICAL }
    actions.firstOrNull { it.first == "Exit" }?.let { (_, exit) ->
        footer.addView(Ui.row(this, "Exit", resource = R.drawable.ic_exit) { dialog.dismiss(); exit() }, LinearLayout.LayoutParams(0, -2, 1f))
    }
    footer.addView(Ui.row(this, "Close", resource = R.drawable.ic_down) { dialog.dismiss() }, LinearLayout.LayoutParams(0, -2, 1f))
    panel.addView(footer)
    Ui.showBottom(dialog)
}

private fun MainActivity.findPage() {
    val input = EditText(this).apply { hint = "Find in page"; setSingleLine(); minHeight = dips(48); background = getDrawable(R.drawable.search_pill); setPadding(dips(16), 0, dips(16), 0) }
    val panel = Ui.column(this, 16).apply { addView(input) }
    val dialog = AlertDialog.Builder(this).setTitle("Find in page").setView(panel)
        .setPositiveButton("Next", null).setNeutralButton("Previous", null)
        .setNegativeButton("Close") { _, _ -> current.web.clearMatches() }.create()
    input.addTextChangedListener(object : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { current.web.findAllAsync(s.toString()) }
        override fun afterTextChanged(s: android.text.Editable?) {}
    })
    dialog.setOnDismissListener { current.web.clearMatches() }
    Ui.showBottom(dialog)
    dialog.getButton(-1).setOnClickListener { current.web.findNext(true) }
    dialog.getButton(-3).setOnClickListener { current.web.findNext(false) }
}
