package com.remmium

import android.content.ClipData
import android.view.DragEvent
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import org.json.JSONArray

object MenuOrder {
    const val KEY = "menuOrder"

    fun decode(value: String): List<String> {
        require(value.length <= 4096)
        val array = JSONArray(value)
        require(array.length() <= 40)
        return List(array.length()) { index -> (array.get(index) as String).also { require(it.length in 1..100) } }.map {
            when (it) { "Incognito tab" -> "Incognito"; "Site options" -> "Site settings"; else -> it }
        }.distinct()
    }

    fun ordered(actions: List<Pair<String, () -> Unit>>, value: String): List<Pair<String, () -> Unit>> {
        val labels = runCatching { decode(value) }.getOrDefault(emptyList())
        val byLabel = actions.associateBy { it.first }
        return labels.mapNotNull(byLabel::get) + actions.filter { it.first !in labels }
    }

    fun edit(activity: MainActivity, labels: List<String>, reopen: () -> Unit) {
        val order = labels.toMutableList()
        val page = UiPage(activity, "Customize menu", reopen)

        fun render() {
            page.body.removeAllViews()
            page.body.addView(Ui.text(activity, "Hold the handle to drag, or use the arrows.", 13f, activity.uiColor(R.attr.uiSecondary)).apply { setPadding(activity.dips(16), activity.dips(8), activity.dips(16), activity.dips(8)) })
            order.forEachIndexed { index, label ->
                val row = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL; background = Ui.ripple(activity) }
                fun move(to: Int) {
                    if (to !in order.indices || to == index) return
                    order.removeAt(index); order.add(to, label); render()
                }
                row.addView(Ui.iconButton(activity, R.drawable.ic_menu, "Drag $label to reorder") {}.apply {
                    setOnLongClickListener { row.startDragAndDrop(ClipData.newPlainText("Menu item", label), View.DragShadowBuilder(row), label, 0) }
                })
                row.addView(Ui.text(activity, label, 15f), LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(Ui.iconButton(activity, R.drawable.ic_up, "Move $label up") { move(index - 1) }.apply { isEnabled = index > 0; alpha = if (isEnabled) 1f else .3f })
                row.addView(Ui.iconButton(activity, R.drawable.ic_down, "Move $label down") { move(index + 1) }.apply { isEnabled = index < order.lastIndex; alpha = if (isEnabled) 1f else .3f })
                row.setOnDragListener { _, event ->
                    val dragged = event.localState as? String ?: return@setOnDragListener false
                    if (dragged !in order) return@setOnDragListener false
                    when (event.action) {
                        DragEvent.ACTION_DRAG_ENTERED -> row.background = Ui.rounded(activity, activity.uiColor(R.attr.uiMuted))
                        DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> row.background = Ui.ripple(activity)
                        DragEvent.ACTION_DROP -> {
                            val from = order.indexOf(dragged)
                            if (from != index) { order.removeAt(from); order.add(index, dragged); render() }
                        }
                    }
                    true
                }
                page.body.addView(row)
            }
        }
        page.action("Cancel") { page.leave() }
        page.action("Save") {
            activity.store.put(KEY, JSONArray(order).toString())
            page.leave()
        }
        render()
        page.show()
    }
}
