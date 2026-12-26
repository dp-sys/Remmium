package com.remmium

import android.app.AlertDialog
import android.widget.*

class TabSets(private val activity: MainActivity) {
    fun show(mode: Boolean = activity.current.privateTab) {
        val panel = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(12, 8, 12, 8) }
        val switches = LinearLayout(activity)
        val rows = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val dialog = AlertDialog.Builder(activity).setTitle("Tabs").setView(panel).setNegativeButton("Close", null).create()
        for (privateMode in listOf(false, true)) switches.addView(Button(activity).apply {
            isAllCaps = false
            text = "${if (privateMode) "Incognito" else "Normal"} (${activity.modeCount(privateMode)})"
            isEnabled = privateMode != mode
            setOnClickListener {
                dialog.dismiss()
                if (privateMode && activity.privacy.separateWindow || !privateMode && activity.privateWindow) activity.privacy.switchWindow(privateMode)
                else show(privateMode)
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        panel.addView(switches)
        val tabs = activity.tabs.filter { it.privateTab == mode }
        if (tabs.isEmpty()) rows.addView(TextView(activity).apply { text = if (mode) "No incognito tabs" else "No normal tabs" })
        tabs.forEach { tab ->
            val row = LinearLayout(activity)
            row.addView(Button(activity).apply {
                isAllCaps = false; text = (if (tab === activity.current) "✓ " else "") + tab.title
                setOnClickListener { dialog.dismiss(); activity.select(tab) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(Button(activity).apply {
                text = "×"; contentDescription = "Close tab"
                setOnClickListener { dialog.dismiss(); activity.close(tab); if (!activity.isFinishing) show(mode) }
            })
            rows.addView(row)
        }
        panel.addView(ScrollView(activity).apply { addView(rows) }, LinearLayout.LayoutParams(-1, 0, 1f))
        panel.addView(Button(activity).apply {
            isAllCaps = false; text = if (mode) "New incognito tab" else "New tab"
            setOnClickListener { dialog.dismiss(); if (mode) activity.privacy.open() else activity.newTab(privateTab = false) }
        })
        if (mode && tabs.isNotEmpty()) panel.addView(Button(activity).apply {
            text = "Close all incognito tabs"; isAllCaps = false
            setOnClickListener { dialog.dismiss(); activity.closeAllIncognito() }
        })
        dialog.show()
        dialog.window?.setLayout(-1, (activity.resources.displayMetrics.heightPixels * .7f).toInt())
    }
}
