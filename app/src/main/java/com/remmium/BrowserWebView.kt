package com.remmium

import android.content.Context
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.webkit.WebView

class BrowserWebView(context: Context, val privateTab: Boolean = false) : WebView(context) {
    init { if (Profiles(context).all.size > 1) importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS }
    var lastTouch = 0L
        private set
    var touchX = 0f
        private set
    var touchY = 0f
        private set
    override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
        if (event.actionMasked == android.view.MotionEvent.ACTION_UP || event.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
            lastTouch = android.os.SystemClock.elapsedRealtime()
            touchX = event.x; touchY = event.y
        }
        return super.onTouchEvent(event)
    }
    override fun onGenericMotionEvent(event: android.view.MotionEvent): Boolean {
        if (event.actionMasked == android.view.MotionEvent.ACTION_BUTTON_PRESS || event.actionMasked == android.view.MotionEvent.ACTION_BUTTON_RELEASE) {
            lastTouch = android.os.SystemClock.elapsedRealtime()
            touchX = event.x; touchY = event.y
        }
        return super.onGenericMotionEvent(event)
    }
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val connection = super.onCreateInputConnection(outAttrs)
        if (privateTab) outAttrs.imeOptions = outAttrs.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        return connection
    }
}
