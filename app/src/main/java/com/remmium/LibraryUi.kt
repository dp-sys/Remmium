package com.remmium

import android.app.AlertDialog
import android.content.ClipData
import android.net.Uri
import android.view.DragEvent
import android.view.View
import android.widget.*

class LibraryUi(private val activity: MainActivity) {
    private val db get() = activity.library
    private var reordering = false

    fun history() {
        val rows = db.entries("history")
        val page = UiPage(activity, "History")
        if (rows.isEmpty()) page.body.addView(Ui.empty(activity, "History is empty", R.drawable.ic_history))
        else page.list(ListView(activity).apply {
            divider = null; dividerHeight = 0
            adapter = object : BaseAdapter() {
                override fun getCount() = rows.size
                override fun getItem(position: Int) = rows[position]
                override fun getItemId(position: Int) = rows[position].id
                override fun getView(position: Int, recycled: android.view.View?, parent: android.view.ViewGroup): android.view.View {
                    val entry = getItem(position)
                    return Ui.row(activity, entry.title, entry.url, R.drawable.ic_history) {}.apply { isClickable = false; isFocusable = false }
                }
            }
            setOnItemClickListener { _, _, position, _ -> page.dialog.dismiss(); activity.navigate(rows[position].url) }
        })
        page.action("Clear") { page.dialog.dismiss(); PrivacyUi(activity).show() }
        page.action("Close") { page.dialog.dismiss() }
        page.show()
    }

    fun bookmarks(folder: String? = null) {
        if (folder == null) {
            val folders = db.folders()
            val page = UiPage(activity, "Bookmark folders")
            folders.forEach { name -> page.body.addView(Ui.row(activity, name.ifBlank { "Bookmarks" }, resource = R.drawable.ic_folder) { page.dialog.dismiss(); bookmarks(name) }) }
            page.action("Close") { page.dialog.dismiss() }
            page.action("New folder") { page.dialog.dismiss(); newFolder() }
            page.show()
            return
        }
        val records = db.entries("bookmark").filter { it.folder == folder }
        val page = UiPage(activity, folder.ifBlank { "Bookmarks" }) { bookmarks() }
        val panel = page.body
        val dialog = page.dialog
        page.action("Back") { page.leave() }
        page.action("Add") { dialog.dismiss(); edit("bookmark", folder = folder) }
        if (folder.isNotBlank()) panel.addView(Ui.row(activity, "Remove folder", destructive = true) {
                BrowserAlert(activity).setTitle("Remove folder?").setMessage("Bookmarks in this folder move to Bookmarks.")
                    .setNegativeButton("Cancel", null).setPositiveButton("Remove") { _, _ -> db.removeFolder(folder); dialog.dismiss(); bookmarks() }.show().getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(activity.uiColor(R.attr.uiDelete))
        })
        if (records.isEmpty()) panel.addView(Ui.empty(activity, "No bookmarks", R.drawable.ic_bookmark))
        records.forEach { entry ->
            panel.addView(Ui.row(activity, entry.title, entry.url, R.drawable.ic_bookmark) { dialog.dismiss(); activity.navigate(entry.url) }.apply {
                setOnLongClickListener {
                    Ui.actionDialog(activity, entry.title, listOf(
                        "Edit" to { edit("bookmark", entry) },
                        "Add to start page" to { db.add("shortcut", entry.title, entry.url); renderShortcuts(); activity.notice("Added to start page") },
                        "Delete" to { db.delete(entry.id); dialog.dismiss(); bookmarks(folder) }
                    ))
                    true
                }
            })
        }
        page.show()
    }

    private fun newFolder() {
        val input = Ui.field(activity, "Folder name")
        BrowserAlert(activity).setTitle("New bookmark folder").setView(Ui.fieldPanel(activity, input)).setNegativeButton("Cancel", null)
            .setPositiveButton("Create") { _, _ -> db.folder(input.text.toString()); bookmarks() }.show()
    }

    fun edit(kind: String, entry: LibraryEntry? = null, folder: String = "") {
        val panel = Ui.column(activity, 16)
        val title = Ui.field(activity, "Title").apply { setText(entry?.title ?: activity.current.title.takeUnless { it == "New tab" || activity.current.privateTab }.orEmpty()) }
        val url = Ui.field(activity, "https://example.com").apply { setText(entry?.url ?: activity.current.url.takeUnless { it == "about:blank" || activity.current.privateTab }.orEmpty()); inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI }
        panel.addView(title); panel.addView(url, LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dips(10) })
        val folders = db.folders()
        val selector = Spinner(activity).apply {
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, folders.map { it.ifBlank { "Bookmarks" } })
            setSelection(folders.indexOf(entry?.folder ?: folder).coerceAtLeast(0))
        }
        if (kind == "bookmark") panel.addView(selector)
        val addShortcut = CheckBox(activity).apply { text = "Add to shortcut" }
        if (kind == "bookmark") panel.addView(addShortcut)
        BrowserAlert(activity).setTitle(if (kind == "bookmark") "Bookmark" else "Start page shortcut").setView(Ui.scroll(activity, panel))
            .setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
                val value = url.text.toString().trim().let { if (it.contains("://")) it else "https://$it" }
                val parsed = Uri.parse(value)
                if (parsed.scheme !in listOf("https", "http") || parsed.host.isNullOrBlank()) { activity.notice("Invalid web URL"); return@setPositiveButton }
                val savedTitle = title.text.toString().ifBlank { parsed.host.orEmpty() }
                db.add(kind, savedTitle, value, if (kind == "bookmark") folders[selector.selectedItemPosition] else "", entry?.id)
                if (kind == "bookmark" && addShortcut.isChecked) db.add("shortcut", savedTitle, value, id = db.entries("shortcut").firstOrNull { it.url == value }?.id)
                renderShortcuts()
                activity.notice("Saved")
            }.show()
    }

    fun renderShortcuts() {
        val panel = activity.binding.shortcuts
        activity.binding.startLogo.setImageResource(LauncherIcons.image(activity))
        panel.removeAllViews()
        val sortRow = activity.binding.shortcutSortRow
        sortRow.visibility = if (activity.current.privateTab) View.GONE else View.VISIBLE
        if (activity.current.privateTab) {
            reordering = false
            panel.addView(TextView(activity).apply { text = "Private browsing"; gravity = android.view.Gravity.CENTER })
            return
        }
        val sort = ShortcutSort.selected(activity.store)
        if (sort != ShortcutSort.CUSTOM) reordering = false
        activity.binding.shortcutSort.apply {
            text = sort.label
            contentDescription = "Sort shortcuts, ${sort.label}"
            val icon = activity.getDrawable(R.drawable.ic_sort)?.apply { setBounds(0, 0, activity.dips(14), activity.dips(14)) }
            setCompoundDrawablesRelative(null, null, icon, null)
            setOnClickListener { chooseSort() }
        }
        activity.binding.shortcutSortDone.apply {
            visibility = if (reordering) View.VISIBLE else View.GONE
            setOnClickListener { reordering = false; renderShortcuts() }
        }
        val entries = sort.ordered(db.entries("shortcut")).map<LibraryEntry, LibraryEntry?> { it } + listOf(null)
        entries.chunked(4).forEach { items ->
            val row = LinearLayout(activity)
            items.forEach { entry ->
                val tile = shortcut(entry)
                if (reordering) bindDrag(tile, entry)
                row.addView(tile, LinearLayout.LayoutParams(0, -2, 1f))
            }
            repeat(4 - items.size) { row.addView(android.view.View(activity), LinearLayout.LayoutParams(0, 1, 1f)) }
            panel.addView(row)
        }
    }

    private fun chooseSort() {
        val modes = ShortcutSort.entries
        BrowserAlert(activity).setTitle("Sort shortcuts")
            .setSingleChoiceItems(modes.map { it.label }.toTypedArray(), ShortcutSort.selected(activity.store).ordinal) { dialog, index ->
                val mode = modes[index]
                activity.store.put(ShortcutSort.KEY, mode.key)
                reordering = mode == ShortcutSort.CUSTOM
                dialog.dismiss()
                renderShortcuts()
                if (reordering) activity.notice("Hold and drag shortcuts to reorder. Tap Done when finished.")
            }.setNegativeButton("Cancel", null).show()
    }

    private fun bindDrag(tile: View, entry: LibraryEntry?) {
        tile.setOnClickListener(null)
        tile.setOnLongClickListener(null)
        if (entry != null) {
            tile.contentDescription = "${entry.title}. Hold and drag to reorder"
            tile.setOnLongClickListener {
                tile.startDragAndDrop(ClipData.newPlainText("Shortcut", ""), View.DragShadowBuilder(tile), entry.id, 0)
            }
        }
        tile.setOnDragListener { _, event ->
            val id = event.localState as? Long ?: return@setOnDragListener false
            when (event.action) {
                DragEvent.ACTION_DRAG_ENTERED -> tile.background = Ui.rounded(activity, activity.uiColor(R.attr.uiMuted))
                DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> tile.background = Ui.ripple(activity)
                DragEvent.ACTION_DRAG_LOCATION -> scrollWhileDragging(tile, event.y)
                DragEvent.ACTION_DROP -> {
                    val order = ShortcutSort.CUSTOM.ordered(db.entries("shortcut")).map { it.id }.toMutableList()
                    val from = order.indexOf(id)
                    val to = entry?.let { order.indexOf(it.id) } ?: order.lastIndex
                    if (from >= 0 && to >= 0 && from != to) {
                        order.removeAt(from)
                        order.add(to, id)
                        db.orderShortcuts(order)
                        tile.post { renderShortcuts() }
                    }
                }
            }
            true
        }
    }

    private fun scrollWhileDragging(tile: View, y: Float) {
        val scroll = activity.binding.startPage
        val tileLocation = IntArray(2).also { tile.getLocationOnScreen(it) }
        val scrollLocation = IntArray(2).also { scroll.getLocationOnScreen(it) }
        val relativeY = tileLocation[1] + y - scrollLocation[1]
        val edge = activity.dips(48)
        when {
            relativeY < edge -> scroll.scrollBy(0, -activity.dips(14))
            relativeY > scroll.height - edge -> scroll.scrollBy(0, activity.dips(14))
        }
    }

    private fun shortcut(entry: LibraryEntry?): LinearLayout = Ui.column(activity, 4).apply {
        gravity = android.view.Gravity.CENTER_HORIZONTAL
        background = Ui.ripple(activity)
        val edge = activity.dips(52)
        val bitmap = entry?.let { ShortcutIcons.get(activity, it.url) }
        val badge = if (entry == null || bitmap != null) ImageView(activity).apply {
            background = Ui.rounded(activity, activity.uiColor(R.attr.uiMuted), 30)
            clipToOutline = true; scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(activity.dips(8), activity.dips(8), activity.dips(8), activity.dips(8))
            if (bitmap != null) setImageBitmap(bitmap) else { setImageResource(R.drawable.ic_plus); setColorFilter(activity.uiColor(R.attr.uiAccent)) }
        } else Ui.text(activity, entry.title.trim().firstOrNull()?.uppercase() ?: "?", 23f, android.graphics.Color.WHITE).apply {
            gravity = android.view.Gravity.CENTER
            val colors = intArrayOf(0xff4977bd.toInt(), 0xff9766b5.toInt(), 0xffb85476.toInt(), 0xff328a88.toInt(), 0xff946d46.toInt())
            background = Ui.rounded(activity, colors[Math.floorMod(entry.url.hashCode(), colors.size)], 30)
        }
        addView(badge, LinearLayout.LayoutParams(edge, edge))
        addView(Ui.text(activity, entry?.title ?: "+", 12f).apply {
            gravity = android.view.Gravity.CENTER; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, activity.dips(6), 0, activity.dips(10))
        })
        contentDescription = entry?.title ?: "Add shortcut"
        setOnClickListener { if (entry == null) edit("shortcut") else activity.navigate(entry.url) }
        if (entry != null) setOnLongClickListener {
            Ui.actionDialog(activity, entry.title, listOf("Edit" to { edit("shortcut", entry) }, "Remove" to { db.delete(entry.id); renderShortcuts() }))
            true
        }
    }
}
