package com.remmium

import android.app.AlertDialog
import android.view.Gravity
import android.widget.*
import org.json.JSONArray
import org.json.JSONTokener

class ElementPicker(private val activity: MainActivity) {
    private var controls: LinearLayout? = null
    private var tab: BrowserTab? = null

    fun start() {
        close()
        val target = activity.current
        if (AdBlocker.host(target.url).isBlank()) { activity.notice("Open a web page first"); return }
        tab = target
        target.web.evaluateJavascript(activity.assets.open("element-picker.js").bufferedReader().use { it.readText() }, null)
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(0xff213936.toInt())
        }
        listOf("Widen", "Narrow", "Preview", "Block", "Cancel").forEach { name ->
            bar.addView(Button(activity).apply {
                text = name; isAllCaps = false; textSize = 11f; minWidth = 0; minimumWidth = 0; setPadding(0, 0, 0, 0)
                setOnClickListener {
                    when (name) {
                        "Cancel" -> close()
                        "Block" -> confirm(target)
                        else -> target.web.evaluateJavascript("window.__remmiumPicker?.${name.lowercase()}()", null)
                    }
                }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        controls = bar
        activity.binding.content.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        activity.notice("Tap an element to highlight it")
    }

    private fun confirm(target: BrowserTab) {
        val host = AdBlocker.host(target.url)
        target.web.evaluateJavascript("window.__remmiumPicker?.selector() || ''") { result ->
            val selector = runCatching { JSONTokener(result).nextValue() as String }.getOrDefault("")
            if (selector.isBlank() || selector.length > 1000 || selector.any { it == '{' || it == '}' }) {
                activity.notice("Tap an element first")
                return@evaluateJavascript
            }
            val values = activity.privacy.elements(host, target.privateTab).toMutableList()
            if (selector !in values) values += selector
            activity.privacy.setElements(host, values, target.privateTab)
            close()
            target.applyCosmetic()
        }
    }
    fun close() {
        tab?.web?.evaluateJavascript("window.__remmiumPicker?.close()", null)
        controls?.let { activity.binding.content.removeView(it) }
        tab = null; controls = null
    }

    fun manage() {
        val host = AdBlocker.host(activity.current.url)
        val target = activity.current
        val rules = activity.privacy.elements(host, target.privateTab).toMutableList()
        if (rules.isEmpty()) { activity.notice("No blocked elements for this site"); return }
        AlertDialog.Builder(activity).setTitle("Tap an element rule to undo").setItems(rules.toTypedArray()) { _, index ->
            rules.removeAt(index)
            activity.privacy.setElements(host, rules, target.privateTab)
            target.applyCosmetic()
            manage()
        }.setNegativeButton("Close", null).show()
    }

    companion object {
        fun selectors(store: BrowserStore, host: String): List<String> = runCatching {
            val array = JSONArray(store.text("elements:$host", "[]"))
            List(array.length()) { array.getString(it) }
        }.getOrDefault(emptyList())
    }
}
