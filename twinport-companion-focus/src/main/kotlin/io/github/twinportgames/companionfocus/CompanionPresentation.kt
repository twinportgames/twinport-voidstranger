package io.github.twinportgames.companionfocus

import android.app.Activity
import android.app.Presentation
import android.os.Bundle
import android.view.Display
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.Menu
import android.view.MotionEvent
import android.view.SearchEvent
import android.view.View
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController

/**
 * The companion window on the second display (ADR 0003, ADR 0015). It is never focusable, so touching it does not move the
 * controller away from the game: Android only moves display focus to a touched window that can take keys
 * (WindowManagerService.onPointerDownOutsideFocusLocked, android16-release line 9035: "If the window that received the input event
 * cannot receive keys, don't move the display it's on to the top"; WindowState.canReceiveKeys line 2829 tests FLAG_NOT_FOCUSABLE).
 * Any key or joystick event it receives anyway (devices that lock the controller to the lower screen) is handed to [host].
 * Touch, mouse and stylus stay here. It hides the second display's system bars itself.
 */
open class CompanionPresentation(val host: Activity, display: Display) : Presentation(host, display) {
    /** Called for the start (ACTION_DOWN) of every touch on the companion, before the views see it. A host may replace it; [onTouchEvent] is the one that cannot be lost. */
    var onTouch: (() -> Unit)? = null
    /** Called for every touch event (all actions) on the companion, before the views see it and before [onTouch]. CompanionHost wires its `onCompanionTouch` here. */
    var onTouchEvent: ((MotionEvent) -> Unit)? = null
    /** Called when a key or joystick event arrived here and was handed to the host: the controller is aimed at this display. */
    var onForwarded: (() -> Unit)? = null
    /** Called when the companion starts or stops holding the focus for text; CompanionHost stands its focus guard down meanwhile. */
    var onTextEntryChanged: ((Boolean) -> Unit)? = null

    private val entry: TextEntry = TextEntry(object : TextEntry.Effects {
        override fun applyFocusable() = this@CompanionPresentation.applyFocusable()
        override fun showKeyboard() = this@CompanionPresentation.showKeyboard()
        override fun hideKeyboard() = this@CompanionPresentation.hideKeyboard()
        override fun keyboardVisible(): Boolean = window?.decorView?.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true
        override fun schedule(delayMs: Long) { val d = window?.decorView ?: return; d.removeCallbacks(tick); d.postDelayed(tick, delayMs) }
        override fun cancelSchedule() { window?.decorView?.removeCallbacks(tick) }
        override fun holdChanged(held: Boolean) { if (!held) hideSystemBars(); onTextEntryChanged?.invoke(held) }
    })
    private val tick: Runnable = Runnable { entry.onTick() }
    private var textEditor: View? = null
    private var softInputBefore: Int? = null

    /** True while a note is typed: the soft keyboard's keys and Back stay with the companion. */
    val textEntry: Boolean get() = entry.typing

    /** True while the window is focusable for text (a text tool is selected, or a note is typed): the focus guard stands down. */
    val holdsFocus: Boolean get() = entry.holdsFocus

    /** The system focus lock as CompanionHost last read it. Locked to this screen, the window is focusable so the controller's keys arrive here. */
    var focusLock = FocusLock.AUTO
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val w = window ?: return
        w.addFlags(CompanionInput.WINDOW_FLAGS)
        applyFocusable()
        w.callback = Forwarding(w.callback)
        w.setDecorFitsSystemWindows(false)
    }

    override fun onStart() {
        super.onStart()
        hideSystemBars()
    }

    override fun onStop() {
        window?.decorView?.removeCallbacks(tick) // no keyboard retry outlives the window
        super.onStop()
    }

    /** Immersive on the second display: bars hidden, a swipe shows them briefly. Safe to call again (after the keyboard closes). */
    fun hideSystemBars() {
        window?.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    /**
     * A text tool was selected (true) or left (false). Armed, the window is focusable and CompanionHost's focus guard stands down,
     * so the touch that starts a note moves the system's display focus here and the keyboard can come up at once. Every key still
     * goes to the host until a note is typed. Call it before [setTextEntry]; see [TextEntry].
     */
    fun armTextEntry(on: Boolean) = entry.arm(on)

    /**
     * Typing mode. On: the window is focusable, [editor] (the note's edit view) takes view focus and the soft keyboard is asked for
     * until it is up; the keyboard's keys and Back stay here, the controller's are still handed to the host, and CompanionHost's
     * focus guard stands down. Off (done, Back, or a tap outside the edit): the keyboard is hidden; unless the window is still
     * armed ([armTextEntry]) it is unfocusable again and the host takes the controller back once.
     */
    fun setTextEntry(on: Boolean, editor: View? = null) {
        if (on) {
            textEditor = editor
            if (softInputBefore == null) window?.let { w ->
                softInputBefore = w.attributes.softInputMode
                // Shown by the system itself when the window gains focus with the editor focused, whatever the timing of our own requests.
                val keepAdjust = w.attributes.softInputMode and android.view.WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST
                w.setSoftInputMode(keepAdjust or android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
            }
            entry.begin()
        } else {
            entry.end()
            softInputBefore?.let { window?.setSoftInputMode(it) }; softInputBefore = null
            textEditor?.clearFocus(); textEditor = null
        }
    }

    private fun showKeyboard() {
        val e = textEditor ?: return
        if (!e.hasFocus()) e.requestFocus()
        val imm = context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
        // A start the system refused (no window focus yet, or the other display had the focus) leaves no input connection behind.
        imm?.restartInput(e)
        imm?.showSoftInput(e, 0)
        window?.insetsController?.show(WindowInsets.Type.ime())
    }

    private fun hideKeyboard() {
        val token = (textEditor ?: window?.decorView)?.windowToken ?: return
        context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(token, 0)
    }

    /** Follows the system focus lock: focusable (and handing every key on) while the controller is locked to this screen. */
    fun setFocusLock(lock: FocusLock) {
        if (focusLock == lock) return
        focusLock = lock
        applyFocusable()
    }

    private fun applyFocusable() {
        val w = window ?: return
        val flag = android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (CompanionInput.windowFocusable(holdsFocus, focusLock)) w.clearFlags(flag) else w.addFlags(flag)
    }

    /** Wraps the window's callback: keys and joystick motion go to the host activity, everything else to the Presentation. */
    private inner class Forwarding(private val base: Window.Callback) : Window.Callback by base {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (!CompanionInput.forwardsKey(textEntry, event.source, event.keyCode)) return base.dispatchKeyEvent(event)
            onForwarded?.invoke()
            host.dispatchKeyEvent(event)
            return true // never let the companion's views, or whatever is under us, act on a controller key
        }

        override fun dispatchKeyShortcutEvent(event: KeyEvent): Boolean =
            if (CompanionInput.forwardsKey(textEntry, event.source, event.keyCode)) host.dispatchKeyShortcutEvent(event) else base.dispatchKeyShortcutEvent(event)

        override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
            if (!CompanionInput.forwardsMotion(event.source)) return base.dispatchGenericMotionEvent(event)
            onForwarded?.invoke()
            host.dispatchGenericMotionEvent(event)
            return true
        }

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            CompanionInput.relayTouch(event, event.actionMasked == MotionEvent.ACTION_DOWN, onTouchEvent, onTouch)
            val handled = base.dispatchTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP) entry.onTouchUp() // after the views: this touch may have started the note
            return handled
        }

        override fun onWindowFocusChanged(hasFocus: Boolean) {
            base.onWindowFocusChanged(hasFocus)
            entry.onWindowFocus(hasFocus)
        }

        // Java default methods, delegated by hand so the wrapper changes nothing else.
        override fun onSearchRequested(searchEvent: SearchEvent?): Boolean = base.onSearchRequested(searchEvent)
        override fun onWindowStartingActionMode(callback: android.view.ActionMode.Callback?, type: Int): android.view.ActionMode? = base.onWindowStartingActionMode(callback, type)
        override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>?, menu: Menu?, deviceId: Int) = base.onProvideKeyboardShortcuts(data, menu, deviceId)
        override fun onPointerCaptureChanged(hasCapture: Boolean) = base.onPointerCaptureChanged(hasCapture)
    }
}
