package io.github.twinportgames.core

import android.app.Presentation
import android.content.Context
import android.os.Bundle
import android.view.Display
import android.view.MotionEvent
import android.view.WindowManager

/**
 * The companion screen window on a secondary display (ADR 0003). Touch-only (ADR 0015): the window is never focusable, so
 * the controller keeps driving the game and nothing here needs key or joystick forwarding. The one exception is typing a
 * note: [setTextFocus] makes the window focusable only while the soft keyboard is needed.
 */
class CompanionPresentation(context: Context, display: Display, private val onTouch: () -> Unit = {}) : Presentation(context, display) {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window?.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
    }

    /** Allows key focus (soft keyboard) while a note is being typed, and takes it away again afterwards. */
    fun setTextFocus(on: Boolean) {
        val w = window ?: return
        if (on) w.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) else w.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean { onTouch(); return super.dispatchTouchEvent(ev) }
}
