package io.github.twinportgames.core

import android.app.Presentation
import android.content.Context
import android.view.Display
import android.view.KeyEvent
import android.view.MotionEvent

/**
 * The companion screen window on a secondary display (ADR 0003). Once the player touches it, input focus moves here, so key
 * and joystick-motion events (the Duo's D-pad is a hat axis) are forwarded to the game activity. Otherwise the controller
 * would go dead in the game after a notepad stroke.
 */
class CompanionPresentation(
    context: Context,
    display: Display,
    private val onKey: (KeyEvent) -> Boolean,
    private val onMotion: (MotionEvent) -> Boolean,
    private val onTouch: () -> Unit = {},
) : Presentation(context, display) {
    override fun dispatchKeyEvent(event: KeyEvent): Boolean = onKey(event) || super.dispatchKeyEvent(event)

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean = onMotion(ev) || super.dispatchGenericMotionEvent(ev)

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean { onTouch(); return super.dispatchTouchEvent(ev) }
}
