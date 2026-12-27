package com.remmium

import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs

/** Preserve tap/accessibility clicks while distinguishing a hold from a horizontal swipe. */
object TabGestures {
    fun bind(view: View, swipe: (Int) -> Unit) {
        val slop = ViewConfiguration.get(view.context).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var moving = false
        var held = false
        var active = false
        val hold = Runnable {
            if (active && !moving) { held = view.performLongClick(); view.isPressed = false }
        }
        fun reset() { view.removeCallbacks(hold); view.isPressed = false; active = false }
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    reset(); active = true; held = false; moving = false
                    downX = event.x; downY = event.y; view.isPressed = true
                    view.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> if (abs(event.x - downX) > slop || abs(event.y - downY) > slop) {
                    moving = true; view.removeCallbacks(hold); view.isPressed = false
                }
                MotionEvent.ACTION_UP -> {
                    val x = event.x - downX; val y = event.y - downY
                    if (active && !held) {
                        if (abs(x) >= view.context.dips(18) && abs(x) > abs(y)) swipe(if (x < 0) 1 else -1)
                        else if (!moving) view.performClick()
                    }
                    reset()
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> reset()
            }
            true
        }
    }
}
