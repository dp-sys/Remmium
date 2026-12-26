package com.remmium

import android.view.Gravity
import android.widget.*

class TabSets(private val activity: MainActivity) {
    fun show(mode: Boolean = activity.current.privateTab) {
        val panel = Ui.column(activity, 12)
        val switches = LinearLayout(activity).apply { background = Ui.rounded(activity, activity.uiColor(R.attr.uiMuted), 18); setPadding(4, 4, 4, 4) }
        val rows = Ui.column(activity)
        val dialog = Ui.bottom(activity, Ui.scroll(activity, panel))
        panel.addView(Ui.text(activity, "Tabs", 20f).apply { setTypeface(null, android.graphics.Typeface.BOLD); setPadding(activity.dips(8), 0, 0, activity.dips(12)) })
        for (privateMode in listOf(false, true)) switches.addView(Ui.button(activity, "${if (privateMode) "Incognito" else "Normal"} (${activity.modeCount(privateMode)})", activity.uiColor(if (privateMode) R.attr.uiIncognito else R.attr.uiAccent)) {
                dialog.dismiss()
                if (privateMode && activity.privacy.separateWindow || !privateMode && activity.privateWindow) activity.privacy.switchWindow(privateMode)
                else show(privateMode)
            }.apply {
            if (privateMode == mode) { background = Ui.rounded(activity, activity.uiColor(R.attr.uiSurface), 14); isEnabled = false; isSelected = true }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        panel.addView(switches)
        val tabs = activity.tabs.filter { it.privateTab == mode }
        if (tabs.isEmpty()) rows.addView(Ui.empty(activity, if (mode) "No incognito tabs" else "No normal tabs", if (mode) R.drawable.ic_incognito else R.drawable.ic_tab))
        tabs.forEach { tab ->
            val row = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
            row.addView(Ui.row(activity, tab.title, tab.url.takeUnless { it == "about:blank" }, if (tab === activity.current) R.drawable.ic_check else if (mode) R.drawable.ic_incognito else R.drawable.ic_tab) { dialog.dismiss(); activity.select(tab) }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(Ui.iconButton(activity, R.drawable.ic_close, "Close tab") { dialog.dismiss(); activity.close(tab); if (!activity.isFinishing) show(mode) })
            rows.addView(row)
        }
        panel.addView(rows)
        panel.addView(Ui.row(activity, if (mode) "New incognito tab" else "New tab") { dialog.dismiss(); if (mode) activity.privacy.open() else activity.newTab(privateTab = false) })
        if (mode && tabs.isNotEmpty()) panel.addView(Ui.row(activity, "Close all incognito tabs", destructive = true) { dialog.dismiss(); activity.closeAllIncognito() })
        panel.addView(Ui.button(activity, "Close") { dialog.dismiss() })
        Ui.showBottom(dialog)
    }
}
