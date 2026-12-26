package com.remmium

import android.app.AlertDialog
import android.widget.*

class FilterUi(private val activity: MainActivity) {
    fun show() {
        val panel = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(16, 12, 16, 12) }
        val dialog = AlertDialog.Builder(activity).setTitle("Filter lists").setView(ScrollView(activity).apply { addView(panel) })
            .setPositiveButton("Done", null).setNeutralButton("Update", null).setNegativeButton("Add", null).create()
        val values = AdBlocker.lists().toMutableList()
        values.forEachIndexed { index, filter ->
            val row = LinearLayout(activity)
            row.addView(CheckBox(activity).apply {
                text = filter.url; isChecked = filter.enabled
                setOnCheckedChangeListener { _, checked -> values[index] = values[index].copy(enabled = checked); AdBlocker.change(values.toList()) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(Button(activity).apply {
                text = "×"
                setOnClickListener { values.removeAt(index); AdBlocker.change(values.toList()); dialog.dismiss(); show() }
            })
            panel.addView(row)
        }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            activity.notice("Updating filter lists…")
            AdBlocker.requestUpdate { count -> activity.notice("$count filter lists updated"); dialog.dismiss(); show() }
        }
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            val input = EditText(activity).apply { hint = "Filter list URL"; inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI }
            AlertDialog.Builder(activity).setTitle("Add filter URL").setView(input).setNegativeButton("Cancel", null).setPositiveButton("Add") { _, _ ->
                runCatching {
                    val url = AdBlocker.normalize(input.text.toString())
                    require(values.none { it.url == url })
                    values += FilterList(url); AdBlocker.change(values.toList())
                    dialog.dismiss(); show()
                }.onFailure { activity.notice("Invalid or duplicate filter URL") }
            }.show()
        }
    }
}
