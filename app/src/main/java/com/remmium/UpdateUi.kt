package com.remmium

import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.Spinner

internal class UpdateUi(private val activity: MainActivity) {
    fun show() {
        val updater = activity.updates
        if (!updater.allowed()) return
        val page = UiPage(activity, "Update") { SettingsUi(activity).about() }
        val panel = page.body.apply { setPadding(activity.dips(14), 0, activity.dips(14), activity.dips(16)) }
        panel.addView(Ui.section(activity, "App update"))
        panel.addView(Ui.text(activity, "Installed version: ${updater.installed}").apply {
            setPadding(activity.dips(12), activity.dips(8), activity.dips(12), activity.dips(8))
        })
        panel.addView(Ui.text(activity, "Auto check for update & notify", 14f, activity.uiColor(R.attr.uiSecondary)).apply {
            setPadding(activity.dips(12), activity.dips(10), activity.dips(12), activity.dips(2))
        })
        val frequencies = UpdateFrequency.entries
        panel.addView(Spinner(activity).apply {
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, frequencies.map { it.label })
            minimumHeight = activity.dips(48)
            setPadding(activity.dips(12), 0, activity.dips(12), 0)
            setSelection(frequencies.indexOf(updater.frequency))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: AdapterView<*>?) {}
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    val selected = frequencies[position]
                    if (selected != updater.frequency) updater.frequency(selected)
                }
            }
        }, LinearLayout.LayoutParams(-1, -2))
        val status = Ui.text(activity, updater.status, 14f, activity.uiColor(R.attr.uiSecondary)).apply {
            setPadding(activity.dips(12), activity.dips(12), activity.dips(12), activity.dips(8))
        }
        panel.addView(status)
        val check = Ui.button(activity, "Check for update") { updater.check() }
        val update = Ui.button(activity, "Update now") { updater.updateNow() }
        panel.addView(check)
        panel.addView(update)
        val refresh = {
            status.text = updater.status
            check.isEnabled = updater.allowed() && !updater.checking && !updater.downloading
            update.isEnabled = check.isEnabled
            update.visibility = if (updater.available != null) View.VISIBLE else View.GONE
        }
        updater.changed = refresh
        page.dialog.setOnDismissListener { if (updater.changed === refresh) updater.changed = null }
        refresh()
        page.show()
    }
}
