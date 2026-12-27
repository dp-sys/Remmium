package com.remmium

import android.app.AlertDialog
import android.widget.ArrayAdapter
import android.widget.Spinner
import java.util.Calendar

internal enum class HistoryRetention(val key: String, val label: String) {
    DAYS_30("30", "30 days"), DAYS_90("90", "90 days"), YEAR("year", "1 year"), FOREVER("forever", "Forever");

    fun cutoff(now: Long = System.currentTimeMillis()): Long? = when (this) {
        DAYS_30 -> now - 30L * 86_400_000
        DAYS_90 -> now - 90L * 86_400_000
        YEAR -> Calendar.getInstance().apply { timeInMillis = now; add(Calendar.YEAR, -1) }.timeInMillis
        FOREVER -> null
    }

    companion object {
        const val KEY = "historyRetention"
        const val CONFIRMED = "historyRetentionConfirmed"
        fun selected(store: BrowserStore) = entries.firstOrNull { it.key == store.text(KEY, DAYS_90.key) } ?: DAYS_90
    }
}

internal class HistoryRetentionControl(private val activity: MainActivity) {
    private var started = false
    private var prompt: AlertDialog? = null

    fun onForeground() {
        if (activity.privateWindow || !activity.isForeground || activity.isFinishing || activity.isDestroyed) return
        if (activity.store.flag(HistoryRetention.CONFIRMED)) {
            if (!started) cleanup()
        } else if (!activity.hasPrivateSelection() && prompt?.isShowing != true) {
            val panel = Ui.column(activity, 16)
            panel.addView(Ui.text(activity, "By default, history and recent searches older than 90 days will be removed. Choose how long to keep them.", 15f))
            val options = HistoryRetention.entries
            val spinner = Spinner(activity).apply {
                adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, options.map { it.label })
                setSelection(HistoryRetention.selected(activity.store).ordinal)
            }
            panel.addView(spinner)
            prompt = BrowserAlert(activity).setTitle("Keep history for").setView(panel).setCancelable(false)
                .setPositiveButton("Save") { _, _ ->
                    val choice = options[spinner.selectedItemPosition]
                    if (activity.store.prefs.edit().putString(HistoryRetention.KEY, choice.key).putBoolean(HistoryRetention.CONFIRMED, true).commit()) cleanup()
                    else activity.notice("Could not save history preference")
                }.show()
        }
    }

    fun cleanup() {
        started = true
        activity.library.pruneHistoryAsync {
            if (!activity.isDestroyed && !activity.isFinishing) activity.updateSuggestions()
        }
    }

    fun close() { prompt?.dismiss(); prompt = null }
}
