package io.github.twinportgames.companionfocus

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager

/**
 * Keeps one activity's companion window on the second display for as long as the app is in front, and keeps the controller on
 * that activity. Every activity of a port (launcher, browser, game) has one; see the README for the calls to forward.
 *
 * Cover: the companion is up from onStart to onStop and is dismissed when the activity finishes, so nothing of ours is left on
 * the second display after Home. Between two of our activities the incoming one takes the cover over without a gap: the
 * outgoing window stays underneath until the incoming one has drawn its first frame (at most 500 ms, see [CoverOwners]). The
 * focus guard's re-show replaces the activity's own window the same way.
 *
 * Focus guard: only while resumed. When the activity stops being the top resumed one (another display took the controller),
 * it brings its own task to the front again, which moves display focus back. It never acts after onPause, and it stands down
 * (no reclaim, no reshow) while the companion holds the focus for text; when that ends it takes the controller back once and
 * leaves the cover window as it is.
 *
 * [content] builds the companion's view for a new window (use the presentation's context). [onChanged] reports whether the
 * companion window is up, so the activity can switch between dual-screen and single-screen (drawer) mode.
 */
class CompanionHost(
    private val activity: Activity,
    private val content: (CompanionPresentation) -> View,
    private val onChanged: (showing: Boolean) -> Unit = {},
    private val log: (String) -> Unit = {},
    /**
     * False for a host whose engine stops taking input when its own window loses focus: the companion then stays unfocusable even
     * when the system locks the controller to its screen, and the host shows a hint instead (see [onFocusLock]).
     */
    private val forwardWhenLockedBelow: Boolean = true,
    /** Sees every touch event on the companion window (all actions), before its views do, whatever order [content] runs in. */
    var onCompanionTouch: ((MotionEvent) -> Unit)? = null,
) {
    /** The system focus lock, read at start and whenever the setting changes. */
    var focusLock = FocusLock.AUTO
        private set

    /** Called when [focusLock] changes (and once at the first start), e.g. to show "Set screen focus to Auto or Top". */
    var onFocusLock: ((FocusLock) -> Unit)? = null

    private var lockRead = false
    private val lockObserver = object : android.database.ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = readFocusLock()
    }

    private val handler = Handler(Looper.getMainLooper())
    // Lazy: system services are unavailable before Activity.onCreate, and hosts are often field initializers.
    private val dm by lazy { activity.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager }
    private val held = HeldKeys()
    private val reshowLimit = RateLimit(5, 10_000)
    private val reclaimLimit = RateLimit(4, 10_000)
    private var topResumed = false
    private var reported: Boolean? = null
    private var listening = false
    private var joystick: Pair<Int, Int>? = null // device id and source of the last joystick motion that was off centre

    /** The companion window while it is up. */
    var presentation: CompanionPresentation? = null
        private set

    private val lifecycle: CoverLifecycle = CoverLifecycle(object : CoverLifecycle.Cover {
        override fun show(): Boolean {
            val display = companionDisplay() ?: return false
            val p = CompanionPresentation(activity, display)
            return try {
                p.onTouch = { kickGuard("companion touch") }
                p.onTouchEvent = { e -> onCompanionTouch?.invoke(e) } // read at call time: set, replaced or cleared after show() still works
                p.onForwarded = { kickGuard("key on companion") }
                p.onTextEntryChanged = { held -> if (held) handler.removeCallbacks(guard) else kickGuard("text entry off", force = true) }
                p.setFocusLock(effectiveLock())
                p.setContentView(content(p))
                p.setOnDismissListener { if (presentation === p) { presentation = null; coverLost("dismissed by the system") } }
                p.show()
                presentation = p
                // show() only adds the window; its first frame comes later. An outgoing activity's cover waits for this.
                p.window?.decorView?.viewTreeObserver?.registerFrameCommitCallback { if (presentation === p) lifecycle.onFirstFrame() }
                log("companion shown on display ${display.displayId}")
                true
            } catch (e: WindowManager.InvalidDisplayException) {
                log("companion refused on display ${display.displayId}: ${e.message}")
                false
            }
        }

        override fun dismiss() {
            val p = presentation ?: return
            presentation = null
            p.setOnDismissListener(null)
            try { p.dismiss() } catch (e: IllegalArgumentException) { /* its display is already gone */ }
            log("companion dismissed")
        }

        override fun retire(): () -> Unit {
            val p = presentation ?: return {}
            presentation = null
            p.setOnDismissListener(null) // from here on it is only the picture underneath; the new window reports losses
            return {
                try { p.dismiss() } catch (e: IllegalArgumentException) { /* its display is already gone */ }
                log("companion dismissed (replaced)")
            }
        }

        override fun yielded() = report()
    })

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = check()
        override fun onDisplayRemoved(displayId: Int) = check()
        override fun onDisplayChanged(displayId: Int) = check()
    }

    val isShowing: Boolean get() = lifecycle.shown

    // ---- calls the activity forwards ----

    fun onStart() {
        if (!listening) {
            dm.registerDisplayListener(displayListener, handler); listening = true
            try { activity.contentResolver.registerContentObserver(android.provider.Settings.System.getUriFor(FocusLock.SETTING), false, lockObserver) } catch (e: RuntimeException) { }
        }
        readFocusLock()
        lifecycle.onStart(); report()
    }

    fun onResume() {
        lifecycle.onResume(); report()
        kickGuard("resume") // a launch from the lower screen's launcher can leave the controller down there
    }

    fun onPause() {
        lifecycle.onPause()
        handler.removeCallbacks(guard)
        releaseHeld("pause")
    }

    fun onStop() {
        lifecycle.onStop(); report()
        stopListening()
        handler.removeCallbacksAndMessages(null)
    }

    /** Call from onDestroy, and right after finish() if the cover should go at once. */
    fun onFinish() {
        lifecycle.onFinish(destroyed = activity.isDestroyed)
        stopListening()
        handler.removeCallbacksAndMessages(null)
    }

    fun onWindowFocusChanged(hasFocus: Boolean) {
        if (hasFocus) return
        releaseHeld("window focus lost")
        kickGuard("window focus lost")
    }

    fun onTopResumedActivityChanged(isTop: Boolean) {
        topResumed = isTop
        if (isTop) return
        releaseHeld("no longer top resumed")
        kickGuard("no longer top resumed")
    }

    /** Call for every key event the activity dispatches, so held keys can be released when focus is lost. */
    fun trackKey(e: KeyEvent) {
        if (e.action == KeyEvent.ACTION_DOWN || e.action == KeyEvent.ACTION_UP) held.onKey(e.deviceId, e.keyCode, e.source, e.action == KeyEvent.ACTION_DOWN)
    }

    /** Call for every joystick motion event the activity dispatches, so the sticks can be centred when focus is lost. */
    fun trackMotion(e: MotionEvent) {
        if (e.source and InputDevice.SOURCE_CLASS_JOYSTICK == 0) return
        val off = AXES.any { e.getAxisValue(it) != 0f }
        joystick = if (off) e.deviceId to e.source else null
    }

    // ---- system focus lock ----

    private fun stopListening() {
        if (!listening) return
        dm.unregisterDisplayListener(displayListener); listening = false
        try { activity.contentResolver.unregisterContentObserver(lockObserver) } catch (e: RuntimeException) { }
    }

    /** The lock the companion window acts on: a host that opted out keeps the companion unfocusable. */
    private fun effectiveLock() = if (forwardWhenLockedBelow) focusLock else FocusLock.AUTO

    /** Settings.System first (any app can read it), the system property through reflection as the fallback; neither there means AUTO. */
    private fun readFocusLock() {
        val setting = try { android.provider.Settings.System.getInt(activity.contentResolver, FocusLock.SETTING) } catch (e: Exception) { null }
        val property = if (setting != null) null else try {
            Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, FocusLock.PROPERTY) as? String
        } catch (e: Exception) { null }
        val lock = FocusLock.from(setting, property)
        if (lockRead && lock == focusLock) return
        lockRead = true; focusLock = lock
        log("screen focus lock: $lock (setting=$setting property=$property)")
        presentation?.setFocusLock(effectiveLock())
        onFocusLock?.invoke(lock)
        if (lock != FocusLock.BOTTOM) kickGuard("focus lock $lock")
    }

    // ---- cover ----

    private fun companionDisplay(): Display? {
        val displays = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
        val own = activity.display?.displayId ?: Display.DEFAULT_DISPLAY
        val id = CompanionInput.selectDisplay(displays.map { it.displayId }, own) ?: return null
        return displays.first { it.displayId == id }
    }

    private fun report() {
        val now = lifecycle.shown
        if (reported != now) { reported = now; onChanged(now) }
    }

    private fun coverLost(why: String) {
        log("companion lost: $why")
        lifecycle.onCoverLost(); report()
        handler.postDelayed({ check() }, 250)
    }

    /** A display came, went or changed: put the companion where it belongs. */
    private fun check() {
        if (!lifecycle.started) return
        val p = presentation
        val want = companionDisplay()
        if (p != null && (want == null || want.displayId != p.display.displayId || !p.isShowing)) {
            presentation = null
            p.setOnDismissListener(null)
            try { p.dismiss() } catch (e: IllegalArgumentException) { }
            lifecycle.onCoverLost()
        }
        if (!lifecycle.shown && want != null && reshowLimit.allow(SystemClock.uptimeMillis())) lifecycle.ensure()
        report()
    }

    // ---- focus guard ----

    private var forceOnce = false
    private val guard = Runnable { runGuard() }

    /** [force]: reclaim once even if we still look top resumed (after typing a note, when the companion held the focus on purpose). */
    private fun kickGuard(why: String, force: Boolean = false) {
        if (!lifecycle.guardActive) return
        if (force) forceOnce = true
        log("focus check: $why")
        handler.removeCallbacks(guard)
        handler.postDelayed(guard, GUARD_DELAY_MS) // debounce, and time for the top-resumed callback to arrive
    }

    private fun runGuard() {
        val textEntry = presentation?.holdsFocus == true // a text tool is selected or a note is typed: the companion keeps the focus
        val force = forceOnce; forceOnce = false
        if (!lifecycle.guardActive || !FocusPolicy.shouldReclaim(lifecycle.resumed, topResumed && !force, activity.isFinishing, textEntry, effectiveLock())) return
        if (!reclaimLimit.allow(SystemClock.uptimeMillis())) { log("focus reclaim skipped: too many in 10 s"); return }
        releaseHeld("reclaim")
        val how = try {
            (activity.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).moveTaskToFront(activity.taskId, 0)
            "moveTaskToFront"
        } catch (e: RuntimeException) {
            // SecurityException: no REORDER_TASKS (manifest not merged). Anything else: the system's background-launch check, which
            // on Android 16 throws its own NullPointerException back at us when it blocks the call (ZeroRanger, Duo, 2026-12-23:
            // a crash while Recents was coming up). Start ourselves again on our own display instead.
            try {
                val opts = ActivityOptions.makeBasic().setLaunchDisplayId(activity.display?.displayId ?: Display.DEFAULT_DISPLAY)
                activity.startActivity(Intent(activity, activity.javaClass).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP), opts.toBundle())
                "startActivity"
            } catch (e2: RuntimeException) { "failed: ${e2.message}" }
        }
        activity.window?.decorView?.requestFocus()
        log("focus reclaimed ($how)")
        // Whatever was started over our companion (an app from the lower screen's launcher) is above it now: come back on top.
        // Not after text entry: nothing is above the cover then, and a new window would rebuild the companion's view.
        if (FocusPolicy.reshowAfterReclaim(afterTextEntry = force, coverShown = lifecycle.shown) && reshowLimit.allow(SystemClock.uptimeMillis())) { lifecycle.reshow(); report() }
        handler.postDelayed(guard, GUARD_RECHECK_MS) // once more, in case the first call did not take; the rate limit ends it
    }

    // ---- held keys ----

    /** A key-up (flagged cancelled) for every key still down and one centred joystick event, sent through the activity's own dispatch. */
    private fun releaseHeld(why: String) {
        val keys = held.drain()
        val now = SystemClock.uptimeMillis()
        for (k in keys) activity.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, k.keyCode, 0, 0, k.deviceId, 0, KeyEvent.FLAG_CANCELED, k.source))
        val j = joystick; joystick = null
        if (j != null) {
            val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0 })
            val coords = arrayOf(MotionEvent.PointerCoords()) // every axis 0
            val e = MotionEvent.obtain(now, now, MotionEvent.ACTION_MOVE, 1, props, coords, 0, 0, 1f, 1f, j.first, 0, j.second, 0)
            activity.dispatchGenericMotionEvent(e)
            e.recycle()
        }
        if (keys.isNotEmpty() || j != null) log("released ${keys.size} held keys${if (j != null) " and centred the sticks" else ""}: $why")
    }

    private companion object {
        const val GUARD_DELAY_MS = 300L
        const val GUARD_RECHECK_MS = 900L
        val AXES = intArrayOf(
            MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ, MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_HAT_Y,
            MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_BRAKE, MotionEvent.AXIS_GAS,
        )
    }
}

/** The handoff timer of [CoverOwners.process]: its own main-thread handler, since a host clears its handler at onStop. */
internal object MainThreadCoverTimer : CoverTimer {
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    override fun schedule(delayMs: Long, task: () -> Unit): () -> Unit {
        val r = Runnable { task() }
        handler.postDelayed(r, delayMs)
        return { handler.removeCallbacks(r) }
    }
}
