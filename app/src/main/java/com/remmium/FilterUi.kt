package com.remmium

import android.app.AlertDialog
import android.widget.*

class FilterUi(private val activity: MainActivity) {
    fun show() {
        val page = UiPage(activity, "Filter lists")
        val panel = page.body
        val dialog = page.dialog
        val values = AdBlocker.lists().toMutableList()
        panel.addView(Switch(activity).apply {
            text = "Auto update on launch"; isChecked = AdBlocker.autoUpdate()
            minHeight = activity.dips(48); setPadding(activity.dips(16), 0, activity.dips(16), 0)
            setOnCheckedChangeListener { _, checked -> AdBlocker.setAutoUpdate(checked) }
        })
        if (values.isEmpty()) panel.addView(Ui.empty(activity, "No filter lists", R.drawable.ic_filter))
        values.forEachIndexed { index, filter ->
            val row = LinearLayout(activity).apply { gravity = android.view.Gravity.CENTER_VERTICAL; setPadding(activity.dips(16), activity.dips(8), activity.dips(8), activity.dips(8)) }
            row.addView(Switch(activity).apply {
                text = filter.url; isChecked = filter.enabled
                minHeight = activity.dips(48); textSize = 14f
                setOnCheckedChangeListener { _, checked -> values[index] = values[index].copy(enabled = checked); AdBlocker.change(values.toList()) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(Ui.iconButton(activity, R.drawable.ic_trash, "Remove filter list", activity.uiColor(R.attr.uiDelete)) { values.removeAt(index); AdBlocker.change(values.toList()); dialog.dismiss(); show() })
            panel.addView(row)
        }
        page.action("Done") { dialog.dismiss() }
        page.action("Update") {
            activity.notice("Updating filter lists…")
            AdBlocker.requestUpdate { count -> activity.notice("$count filter lists updated"); if (dialog.isShowing) { dialog.dismiss(); show() } }
        }
        page.action("Add") {
            val input = Ui.field(activity, "Filter list URL").apply { inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI }
            BrowserAlert(activity).setTitle("Add filter URL").setView(Ui.fieldPanel(activity, input)).setNegativeButton("Cancel", null).setPositiveButton("Add") { _, _ ->
                runCatching {
                    val url = AdBlocker.normalize(input.text.toString())
                    require(values.none { it.url == url })
                    values += FilterList(url); AdBlocker.change(values.toList())
                    dialog.dismiss(); show()
                }.onFailure { activity.notice("Invalid or duplicate filter URL") }
            }.show()
        }
        page.show()
    }
}
