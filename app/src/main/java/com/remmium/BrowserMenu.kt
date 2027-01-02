package com.remmium

import android.app.AlertDialog
import android.content.*
import android.widget.*
import android.view.View

fun MainActivity.menu() {
    val actions = listOf<Pair<String, () -> Unit>>(
        "Bookmarks" to { libraryUi.bookmarks() }, "Bookmark page" to { libraryUi.edit("bookmark") },
        "Add shortcut" to { libraryUi.edit("shortcut") }, "Downloads" to { DownloadsUi(this).show() },
        "History" to { if (!current.privateTab) libraryUi.history() else notice("Private browsing has no history") },
        "Share" to { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, current.url), "Share link")) },
        "Share url qr" to { shareUrlQr() },
        "Copy link" to { (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Link", current.url)); notice("Copied") },
        "Find" to { findPage() }, "Scan QR" to { startActivityForResult(Intent(this, QrActivity::class.java), 940) },
        "Incognito" to { toggleIncognito() }, "Site settings" to { siteOptions() }, "Block element" to { elementPicker.start() },
        "Desktop" to { current.toggleDesktop() },
        "Clear data" to { PrivacyUi(this).show() }, "Blocked elements" to { elementPicker.manage() },
        "Filters" to { FilterUi(this).show() }, "Media" to { current.media.selectLast() }, "New tab" to { newTab() },
        "Reopen closed tab" to { reopenClosedTab() },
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
    BrowserAlert(this).setTitle(host).setMultiChoiceItems(arrayOf("Disable ad blocking", "Disable dark content", "Desktop mode"), values) { _, index, checked -> values[index] = checked }
        .setPositiveButton("Save") { _, _ ->
            keys.forEachIndexed { i, key -> tab.setSiteFlag(host, key, values[i]) }
            if (current.desktop != values[2]) current.toggleDesktop() else current.web.reload()
        }.setNegativeButton("Cancel", null).show()
}

fun MainActivity.grid(title: String, actions: List<Pair<String, () -> Unit>>) {
    val panel = Ui.column(this, 6)
    val dialog = Ui.bottom(this, Ui.scroll(this, panel))
    val ordered = MenuOrder.ordered(actions.filter { it.first != "Exit" }, store.text(MenuOrder.KEY, "[]"))
    val header = LinearLayout(this).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
    header.addView(Ui.text(this, title, 14f).apply { setTypeface(null, android.graphics.Typeface.BOLD); setPadding(dips(8), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
    val profile = Profiles(this).get(ProfileStorage.id(this))
    header.addView(LinearLayout(this).apply {
        gravity = android.view.Gravity.CENTER_VERTICAL
        minimumHeight = dips(44)
        setPadding(dips(8), 0, dips(8), 0)
        background = Ui.ripple(this@grid)
        addView(profileIcon(profile, 32))
        addView(Ui.text(this@grid, profile.name, 14f).apply {
            setPadding(dips(8), 0, 0, 0)
            maxWidth = dips(120)
            setSingleLine()
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        setOnClickListener { dialog.dismiss(); switchProfiles() }
    }, LinearLayout.LayoutParams(-2, -2))
    header.addView(Ui.iconButton(this, R.drawable.ic_edit, "Customize menu") {
        dialog.dismiss()
        MenuOrder.edit(this, ordered.map { it.first }) { menu() }
    }.apply { setPadding(dips(6), dips(6), dips(6), dips(6)) }, LinearLayout.LayoutParams(dips(40), dips(40)))
    panel.addView(header)
    val pager = MenuPager(this, ordered) { action -> dialog.dismiss(); action() }
    panel.addView(pager)
    panel.addView(pager.dots)
    val footer = LinearLayout(this).apply { gravity = android.view.Gravity.END or android.view.Gravity.CENTER_VERTICAL }
    fun footerButton(label: String, icon: Int, action: () -> Unit) = LinearLayout(this).apply {
        gravity = android.view.Gravity.CENTER; minimumHeight = dips(34); background = Ui.ripple(this@grid)
        addView(Ui.icon(this@grid, icon), LinearLayout.LayoutParams(dips(18), dips(18)))
        addView(Ui.text(this@grid, label, 11f).apply { setPadding(dips(6), 0, 0, 0) })
        setOnClickListener { dialog.dismiss(); action() }
    }
    actions.firstOrNull { it.first == "Exit" }?.let { (_, exit) ->
        footer.addView(footerButton("Exit", R.drawable.ic_exit, exit), LinearLayout.LayoutParams(0, -2, 1f))
    }
    footer.addView(footerButton("Settings", R.drawable.ic_settings) { SettingsUi(this).show() }, LinearLayout.LayoutParams(0, -2, 1f))
    footer.addView(footerButton("Close", R.drawable.ic_down) {}, LinearLayout.LayoutParams(0, -2, 1f))
    panel.addView(footer)
    Ui.showBottom(dialog)
}

private fun MainActivity.findPage() {
    val input = EditText(this).apply { hint = "Find in page"; setSingleLine(); minHeight = dips(48); background = getDrawable(R.drawable.search_pill); setPadding(dips(16), 0, dips(16), 0) }
    val panel = Ui.column(this, 16).apply { addView(input) }
    val dialog = BrowserAlert(this).setTitle("Find in page").setView(panel)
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
