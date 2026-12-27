package com.remmium

import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs

/** Drag the small fullscreen control without triggering its download click. */
internal object MediaOverlayGestures {
    fun bind(view: View, container: View, media: MediaDetector) {
        val slop = ViewConfiguration.get(view.context).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startPosition = 1f
        var moving = false
        var active = false
        fun travel() = (container.width - view.width).coerceAtLeast(0).toFloat()
        fun place() { view.translationX = travel() * media.overlayPosition }
        val layout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> place() }
        view.addOnLayoutChangeListener(layout)
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                container.addOnLayoutChangeListener(layout)
                place()
            }
            override fun onViewDetachedFromWindow(v: View) {
                container.removeOnLayoutChangeListener(layout)
            }
        })
        fun move(event: MotionEvent) {
            val dx = event.rawX - downX
            if (abs(dx) > slop || abs(event.rawY - downY) > slop) moving = true
            if (moving) {
                val span = travel()
                if (span > 0f) media.moveOverlay(startPosition + dx / span)
                place()
                view.isPressed = false
            }
        }
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY; startPosition = media.overlayPosition
                    active = true; moving = false; view.isPressed = true
                    view.parent?.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> if (active) move(event)
                MotionEvent.ACTION_UP -> {
                    if (active) { move(event); if (!moving) view.performClick() }
                    active = false; view.isPressed = false
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> { active = false; view.isPressed = false }
            }
            true
        }
    }
}
