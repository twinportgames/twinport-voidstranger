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
    /** Called when text entry is switched; CompanionHost suspends its focus guard meanwhile. */
    var onTextEntryChanged: ((Boolean) -> Unit)? = null

    /** True while the companion takes text (a note being typed): the window is focusable so the soft keyboard can attach. */
    var textEntry = false
        private set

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

    /** Immersive on the second display: bars hidden, a swipe shows them briefly. Safe to call again (after the keyboard closes). */
    fun hideSystemBars() {
        window?.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    /**
     * Typing mode. On: the window becomes focusable, [editor] (the note's edit view) takes view focus and the soft keyboard is shown
     * for it; the keyboard's keys and Back stay here, the controller's are still handed to the host, and CompanionHost's focus guard
     * pauses (the keyboard window taking focus is expected). Off (done, Back, or a tap outside the edit): the keyboard is hidden, the
     * window is unfocusable again and the host takes the controller back once.
     */
    fun setTextEntry(on: Boolean, editor: View? = null) {
        if (textEntry == on) return
        textEntry = on
        val imm = context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
        if (on) {
            applyFocusable()
            textEditor = editor
            // The flag change reaches the window manager on the next traversal; the keyboard can only attach once the window has focus.
            editor?.post { editor.requestFocus(); imm?.showSoftInput(editor, 0) }
        } else {
            val token = (textEditor ?: window?.decorView)?.windowToken
            if (token != null) imm?.hideSoftInputFromWindow(token, 0)
            textEditor?.clearFocus(); textEditor = null
            applyFocusable()
            hideSystemBars()
        }
        onTextEntryChanged?.invoke(on)
    }

    private var textEditor: View? = null

    /** Follows the system focus lock: focusable (and handing every key on) while the controller is locked to this screen. */
    fun setFocusLock(lock: FocusLock) {
        if (focusLock == lock) return
        focusLock = lock
        applyFocusable()
    }

    private fun applyFocusable() {
        val w = window ?: return
        val flag = android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (CompanionInput.windowFocusable(textEntry, focusLock)) w.clearFlags(flag) else w.addFlags(flag)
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
            return base.dispatchTouchEvent(event)
        }

        // Java default methods, delegated by hand so the wrapper changes nothing else.
        override fun onSearchRequested(searchEvent: SearchEvent?): Boolean = base.onSearchRequested(searchEvent)
        override fun onWindowStartingActionMode(callback: android.view.ActionMode.Callback?, type: Int): android.view.ActionMode? = base.onWindowStartingActionMode(callback, type)
        override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>?, menu: Menu?, deviceId: Int) = base.onProvideKeyboardShortcuts(data, menu, deviceId)
        override fun onPointerCaptureChanged(hasCapture: Boolean) = base.onPointerCaptureChanged(hasCapture)
    }
}
