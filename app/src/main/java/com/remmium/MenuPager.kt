package com.remmium

import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.abs

/** Configurable grid; a horizontal swipe snaps to the next menu page. */
class MenuPager(private val activity: MainActivity, actions: List<Pair<String, () -> Unit>>, private val select: (() -> Unit) -> Unit) : FrameLayout(activity) {
    private val columns = activity.store.prefs.getInt("menuCols", 5).coerceIn(3, 5)
    private val rows = activity.store.prefs.getInt("menuRows", 2).coerceIn(1, 3)
    private val pages = actions.chunked(rows * columns)
    private var page = 0
    private var currentTable: View? = null
    private var downX = 0f
    private var downY = 0f
    private val slop = ViewConfiguration.get(activity).scaledTouchSlop
    val dots = LinearLayout(activity).apply { gravity = Gravity.CENTER; orientation = LinearLayout.HORIZONTAL }

    init { showPage(0) }

    private fun showPage(index: Int) {
        if (pages.isEmpty()) return
        val target = index.coerceIn(pages.indices)
        if (currentTable != null && target == page) return
        val direction = if (target > page) 1 else -1
        val previous = currentTable
        previous?.animate()?.cancel()
        page = target
        removeAllViews()
        val table = Ui.column(activity)
        for (rowIndex in 0 until rows) {
            val row = LinearLayout(activity)
            for (column in 0 until columns) {
                val item = pages[page].getOrNull(rowIndex * columns + column)
                val view = if (item == null) View(activity) else tile(item.first, item.second)
                row.addView(view, LinearLayout.LayoutParams(0, -2, 1f))
            }
            table.addView(row)
        }
        currentTable = table
        if (previous != null && width > 0 && android.animation.ValueAnimator.areAnimatorsEnabled()) {
            val offset = width.toFloat() * direction
            previous.translationX = 0f
            addView(previous, LayoutParams(-1, -2))
            table.translationX = offset
            addView(table, LayoutParams(-1, -2))
            previous.animate().translationX(-offset).setDuration(180).withEndAction { if (previous !== currentTable) removeView(previous) }.start()
            table.animate().translationX(0f).setDuration(180).start()
        } else addView(table, LayoutParams(-1, -2))
        dots.removeAllViews()
        pages.indices.forEach { number ->
            dots.addView(FrameLayout(activity).apply {
                contentDescription = "Menu page ${number + 1} of ${pages.size}"
                isSelected = number == page; isFocusable = true
                addView(View(activity).apply { background = Ui.rounded(activity, activity.uiColor(if (number == page) R.attr.uiAccent else R.attr.uiOutline), 6) }, LayoutParams(activity.dips(if (number == page) 13 else 5), activity.dips(5), Gravity.CENTER))
                setOnClickListener { showPage(number) }
            }, LinearLayout.LayoutParams(activity.dips(28), activity.dips(22)))
        }
    }

    private fun tile(label: String, action: () -> Unit) = Ui.column(activity, 2).apply {
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; minimumHeight = activity.dips(58); background = Ui.ripple(activity)
        setPadding(activity.dips(2), activity.dips(5), activity.dips(2), activity.dips(4))
        val color = activity.uiColor(if (label == "Incognito" && activity.modeCount(true) > 0) R.attr.uiIncognito else R.attr.uiText)
        addView(Ui.icon(activity, Ui.iconFor(label), color), LinearLayout.LayoutParams(activity.dips(19), activity.dips(19)))
        addView(Ui.text(activity, label, 10f, color).apply { gravity = Gravity.CENTER; includeFontPadding = false; setPadding(0, activity.dips(4), 0, 0) })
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
        if (event.actionMasked == MotionEvent.ACTION_CANCEL) parent.requestDisallowInterceptTouchEvent(false)
        return true
    }
}
