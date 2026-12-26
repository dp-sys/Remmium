package com.remmium

import android.app.AlertDialog
import android.net.Uri
import android.widget.*

class LibraryUi(private val activity: MainActivity) {
    private val db get() = activity.library

    fun history() {
        val rows = db.entries("history")
        if (rows.isEmpty()) { activity.notice("History is empty"); return }
        AlertDialog.Builder(activity).setTitle("History").setItems(rows.map { "${it.title}\n${it.url}" }.toTypedArray()) { _, index ->
            activity.navigate(rows[index].url)
        }.setNegativeButton("Close", null).setNeutralButton("Clear") { _, _ -> PrivacyUi(activity).show() }.show()
    }

    fun bookmarks(folder: String? = null) {
        if (folder == null) {
            val folders = db.folders()
            AlertDialog.Builder(activity).setTitle("Bookmark folders")
                .setItems(folders.map { it.ifBlank { "Bookmarks" } }.toTypedArray()) { _, index -> bookmarks(folders[index]) }
                .setPositiveButton("New folder") { _, _ -> newFolder() }.setNegativeButton("Close", null).show()
            return
        }
        val records = db.entries("bookmark").filter { it.folder == folder }
        val panel = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val dialog = AlertDialog.Builder(activity).setTitle(folder.ifBlank { "Bookmarks" }).setView(ScrollView(activity).apply { addView(panel) })
            .setNegativeButton("Back") { _, _ -> bookmarks() }.setPositiveButton("Add") { _, _ -> edit("bookmark", folder = folder) }.create()
        if (folder.isNotBlank()) panel.addView(Button(activity).apply {
            text = "Remove folder"
            setOnClickListener {
                AlertDialog.Builder(activity).setTitle("Remove folder?").setMessage("Bookmarks in this folder move to Bookmarks.")
                    .setNegativeButton("Cancel", null).setPositiveButton("Remove") { _, _ -> db.removeFolder(folder); dialog.dismiss(); bookmarks() }.show()
            }
        })
        if (records.isEmpty()) panel.addView(TextView(activity).apply { text = "No bookmarks" })
        records.forEach { entry ->
            panel.addView(Button(activity).apply {
                isAllCaps = false; text = entry.title
                setOnClickListener { dialog.dismiss(); activity.navigate(entry.url) }
                setOnLongClickListener {
                    AlertDialog.Builder(activity).setTitle(entry.title).setItems(arrayOf("Edit", "Add to start page", "Delete")) { _, index ->
                        when (index) {
                            0 -> edit("bookmark", entry)
                            1 -> { db.add("shortcut", entry.title, entry.url); renderShortcuts(); activity.notice("Added to start page") }
                            2 -> { db.delete(entry.id); dialog.dismiss(); bookmarks(folder) }
                        }
                    }.show()
                    true
                }
            })
        }
        dialog.show()
    }

    private fun newFolder() {
        val input = EditText(activity).apply { hint = "Folder name" }
        AlertDialog.Builder(activity).setTitle("New bookmark folder").setView(input).setNegativeButton("Cancel", null)
            .setPositiveButton("Create") { _, _ -> db.folder(input.text.toString()); bookmarks() }.show()
    }

    fun edit(kind: String, entry: LibraryEntry? = null, folder: String = "") {
        val panel = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(16, 8, 16, 8) }
        val title = EditText(activity).apply { hint = "Title"; setText(entry?.title ?: activity.current.title.takeUnless { it == "New tab" || activity.current.privateTab }.orEmpty()) }
        val url = EditText(activity).apply { hint = "https://example.com"; setText(entry?.url ?: activity.current.url.takeUnless { it == "about:blank" || activity.current.privateTab }.orEmpty()); inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI }
        panel.addView(title); panel.addView(url)
        val folders = db.folders()
        val selector = Spinner(activity).apply {
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, folders.map { it.ifBlank { "Bookmarks" } })
            setSelection(folders.indexOf(entry?.folder ?: folder).coerceAtLeast(0))
        }
        if (kind == "bookmark") panel.addView(selector)
        AlertDialog.Builder(activity).setTitle(if (kind == "bookmark") "Bookmark" else "Start page shortcut").setView(panel)
            .setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
                val value = url.text.toString().trim().let { if (it.contains("://")) it else "https://$it" }
                val parsed = Uri.parse(value)
                if (parsed.scheme !in listOf("https", "http") || parsed.host.isNullOrBlank()) { activity.notice("Invalid web URL"); return@setPositiveButton }
                db.add(kind, title.text.toString().ifBlank { parsed.host.orEmpty() }, value, if (kind == "bookmark") folders[selector.selectedItemPosition] else "", entry?.id)
                renderShortcuts()
                activity.notice("Saved")
            }.show()
    }

    fun renderShortcuts() {
        val panel = activity.binding.shortcuts
        panel.removeAllViews()
        if (activity.current.privateTab) {
            panel.addView(TextView(activity).apply { text = "Private browsing"; gravity = android.view.Gravity.CENTER })
            return
        }
        val grid = GridLayout(activity).apply { columnCount = 3 }
        db.entries("shortcut").forEach { entry ->
            grid.addView(Button(activity).apply {
                text = entry.title; isAllCaps = false; maxLines = 2
                setOnClickListener { activity.navigate(entry.url) }
                setOnLongClickListener {
                    AlertDialog.Builder(activity).setTitle(entry.title).setItems(arrayOf("Edit", "Remove")) { _, index ->
                        if (index == 0) edit("shortcut", entry) else { db.delete(entry.id); renderShortcuts() }
                    }.show(); true
                }
            }, GridLayout.LayoutParams().apply { width = 0; columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f) })
        }
        grid.addView(Button(activity).apply { text = "+"; setOnClickListener { edit("shortcut") } }, GridLayout.LayoutParams().apply { width = 0; columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f) })
        panel.addView(grid)
    }
}
