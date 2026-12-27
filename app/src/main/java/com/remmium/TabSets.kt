package com.remmium

import android.view.Gravity
import android.widget.*

class TabSets(private val activity: MainActivity) {
    fun show(mode: Boolean = activity.current.privateTab, animate: Boolean = true) {
        var selectedMode = mode
        val panel = Ui.column(activity, 12)
        val switches = LinearLayout(activity).apply { background = Ui.rounded(activity, activity.uiColor(R.attr.uiMuted), 18); setPadding(4, 4, 4, 4) }
        val rows = Ui.column(activity)
        val dialog = Ui.bottom(activity, Ui.scroll(activity, panel))
        panel.addView(Ui.text(activity, "Tabs", 20f).apply { setTypeface(null, android.graphics.Typeface.BOLD); setPadding(activity.dips(8), 0, 0, activity.dips(12)) })
        panel.addView(switches)
        panel.addView(rows)
        val actions = Ui.column(activity)
        panel.addView(actions)
        fun render() {
            switches.removeAllViews(); rows.removeAllViews(); actions.removeAllViews()
            for (privateMode in listOf(false, true)) switches.addView(Ui.button(activity, "${if (privateMode) "Incognito" else "Normal"} (${activity.modeCount(privateMode)})", activity.uiColor(if (privateMode) R.attr.uiIncognito else R.attr.uiAccent)) {
                if (privateMode && activity.privacy.separateWindow || !privateMode && activity.privateWindow) {
                    dialog.window?.setWindowAnimations(0); dialog.dismiss(); activity.privacy.switchWindow(privateMode)
                } else {
                    selectedMode = privateMode
                    if (privateMode && activity.incognitoLock.locked && activity.lastTab(true) != null) {
                        dialog.dismiss(); activity.select(activity.lastTab(true)!!); return@button
                    }
                    activity.lastTab(privateMode)?.let { if (it !== activity.current) { activity.select(it); activity.persist() } }
                    render()
                }
            }.apply {
                if (privateMode == selectedMode) { background = Ui.rounded(activity, activity.uiColor(R.attr.uiSurface), 14); isEnabled = false; isSelected = true }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            val tabs = activity.tabs.filter { it.privateTab == selectedMode }
            if (tabs.isEmpty()) rows.addView(Ui.empty(activity, if (selectedMode) "No incognito tabs" else "No normal tabs", if (selectedMode) R.drawable.ic_incognito else R.drawable.ic_tab))
            tabs.forEach { tab ->
                val row = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
                row.addView(Ui.row(activity, tab.title, tab.url.takeUnless { it == "about:blank" }, if (tab === activity.current) R.drawable.ic_check else if (selectedMode) R.drawable.ic_incognito else R.drawable.ic_tab) { dialog.dismiss(); activity.select(tab); activity.persist() }, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(Ui.iconButton(activity, R.drawable.ic_close, "Close tab") {
                    val lastPrivateWindow = activity.privateWindow && activity.tabs.size == 1
                    if (lastPrivateWindow) { dialog.window?.setWindowAnimations(0); dialog.dismiss() }
                    activity.close(tab, keepTabSheet = true)
                    if (!activity.isFinishing) {
                        if (activity.modeCount(selectedMode) == 0 && activity.current.privateTab != selectedMode) selectedMode = activity.current.privateTab
                        render()
                    }
                })
                rows.addView(row)
            }
            actions.addView(Ui.row(activity, if (selectedMode) "New incognito tab" else "New tab") { dialog.dismiss(); if (selectedMode) activity.privacy.open() else activity.newTab(privateTab = false) })
            if (selectedMode && tabs.isNotEmpty()) actions.addView(Ui.row(activity, "Close all incognito tabs", destructive = true) {
                if (activity.privateWindow) { dialog.window?.setWindowAnimations(0); dialog.dismiss() }
                activity.closeAllIncognito(keepTabSheet = true)
                if (!activity.isFinishing) { selectedMode = false; render() }
            })
        }
        panel.addView(Ui.button(activity, "Close") { dialog.dismiss() })
        render()
        Ui.showBottom(dialog, animate)
    }
}
