package com.remmium

import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.abs

/** Five columns, two rows; a horizontal swipe snaps to the next menu page. */
class MenuPager(private val activity: MainActivity, actions: List<Pair<String, () -> Unit>>, private val select: (() -> Unit) -> Unit) : FrameLayout(activity) {
    private val pages = actions.chunked(10)
    private var page = 0
    private var downX = 0f
    private var downY = 0f
    private val slop = ViewConfiguration.get(activity).scaledTouchSlop
    val dots = LinearLayout(activity).apply { gravity = Gravity.CENTER; orientation = LinearLayout.HORIZONTAL }

    init { showPage(0) }

    private fun showPage(index: Int) {
        if (pages.isEmpty()) return
        page = index.coerceIn(pages.indices)
        removeAllViews()
        val table = Ui.column(activity)
        for (rowIndex in 0..1) {
            val row = LinearLayout(activity)
            for (column in 0..4) {
                val item = pages[page].getOrNull(rowIndex * 5 + column)
                val view = if (item == null) View(activity) else tile(item.first, item.second)
                row.addView(view, LinearLayout.LayoutParams(0, -2, 1f))
            }
            table.addView(row)
        }
        addView(table, LayoutParams(-1, -2))
        dots.removeAllViews()
        pages.indices.forEach { number ->
            dots.addView(FrameLayout(activity).apply {
                contentDescription = "Menu page ${number + 1} of ${pages.size}"
                isSelected = number == page; isFocusable = true
                addView(View(activity).apply { background = Ui.rounded(activity, activity.uiColor(if (number == page) R.attr.uiAccent else R.attr.uiOutline), 6) }, LayoutParams(activity.dips(if (number == page) 18 else 7), activity.dips(7), Gravity.CENTER))
                setOnClickListener { showPage(number) }
            }, LinearLayout.LayoutParams(activity.dips(40), activity.dips(40)))
        }
    }

    private fun tile(label: String, action: () -> Unit) = Ui.column(activity, 3).apply {
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; minimumHeight = activity.dips(88); background = Ui.ripple(activity)
        setPadding(activity.dips(3), activity.dips(12), activity.dips(3), activity.dips(8))
        val color = activity.uiColor(if (label == "Incognito tab") R.attr.uiIncognito else R.attr.uiText)
        addView(Ui.icon(activity, Ui.iconFor(label), color))
        addView(Ui.text(activity, label, 12f, color).apply { gravity = Gravity.CENTER; setPadding(0, activity.dips(8), 0, 0) })
        contentDescription = label
        isEnabled = label != "Share url qr" || activity.current.url != "about:blank"
        alpha = if (isEnabled) 1f else .35f
        setOnClickListener { if (isEnabled) select(action) }
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) { downX = event.x; downY = event.y }
        if (event.actionMasked == MotionEvent.ACTION_MOVE && abs(event.x - downX) > slop && abs(event.x - downX) > abs(event.y - downY)) {
            parent.requestDisallowInterceptTouchEvent(true); return true
        }
        return super.onInterceptTouchEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) { downX = event.x; downY = event.y }
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            val distance = event.x - downX
            if (abs(distance) > activity.dips(28)) showPage(page + if (distance < 0) 1 else -1)
            parent.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }
}
