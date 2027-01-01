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
        val bar = Ui.column(activity, 4).apply { background = Ui.rounded(activity, activity.uiColor(R.attr.uiSurface), 18); elevation = activity.dips(8).toFloat() }
        val buttons = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        listOf("Widen", "Narrow", "Preview", "Block", "Cancel").forEach { name ->
            buttons.addView(Ui.button(activity, name, activity.uiColor(if (name == "Block") R.attr.uiDelete else R.attr.uiText)) {
                    when (name) {
                        "Cancel" -> close()
                        "Block" -> confirm(target)
                        else -> target.web.evaluateJavascript("window.__remmiumPicker?.${name.lowercase()}()", null)
                    }
            }, LinearLayout.LayoutParams(-2, -2, 1f))
        }
        val row = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(HorizontalScrollView(activity).apply { isFillViewport = true; isHorizontalScrollBarEnabled = false; addView(buttons) },
            LinearLayout.LayoutParams(0, -2, 1f))
        var atTop = false
        row.addView(Ui.iconButton(activity, R.drawable.ic_menu, "Move controls to top") {
            atTop = !atTop
            val params = bar.layoutParams as FrameLayout.LayoutParams
            params.gravity = if (atTop) Gravity.TOP else Gravity.BOTTOM
            bar.layoutParams = params
            row.getChildAt(1).contentDescription = if (atTop) "Move controls to bottom" else "Move controls to top"
        }.apply { setPadding(activity.dips(5), 0, activity.dips(5), 0) }, LinearLayout.LayoutParams(activity.dips(32), activity.dips(48)))
        bar.addView(row)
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
    fun close(rendererGone: BrowserTab? = null) {
        tab?.takeUnless { it === rendererGone }?.liveWeb?.evaluateJavascript("window.__remmiumPicker?.close()", null)
        controls?.let { activity.binding.content.removeView(it) }
        tab = null; controls = null
    }

    fun manage() {
        val host = AdBlocker.host(activity.current.url)
        val target = activity.current
        val rules = activity.privacy.elements(host, target.privateTab).toMutableList()
        val page = UiPage(activity, "Tap an element rule to undo")
        if (rules.isEmpty()) page.body.addView(Ui.empty(activity, "No blocked elements for this site", R.drawable.ic_block))
        rules.forEachIndexed { index, rule -> page.body.addView(Ui.row(activity, rule, resource = R.drawable.ic_trash, destructive = true) {
            rules.removeAt(index)
            activity.privacy.setElements(host, rules, target.privateTab)
            target.applyCosmetic()
            page.dialog.dismiss(); manage()
        }) }
        page.action("Close") { page.dialog.dismiss() }
        page.show()
    }

    companion object {
        fun selectors(store: BrowserStore, host: String): List<String> = runCatching {
            val array = JSONArray(store.text("elements:$host", "[]"))
            List(array.length()) { array.getString(it) }
        }.getOrDefault(emptyList())
    }
}
