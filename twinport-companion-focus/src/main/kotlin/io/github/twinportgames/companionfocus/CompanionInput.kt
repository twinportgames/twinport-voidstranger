package io.github.twinportgames.companionfocus

import android.view.InputDevice
import android.view.KeyEvent
import android.view.WindowManager

/**
 * The rules of the companion window (ADR 0015), as plain functions over constants so they run in JVM tests:
 * which flags the window carries, which events it hands to the host activity, and which display it goes on.
 */
object CompanionInput {
    /** Never focusable, and touches outside it go to whatever is behind (ADR 0015 amendment, 2026-12-22). */
    const val WINDOW_FLAGS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL

    private fun isPadSource(source: Int) =
        (source and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD) || (source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK)

    private fun isGamepadButton(keyCode: Int) =
        keyCode in KeyEvent.KEYCODE_BUTTON_A..KeyEvent.KEYCODE_BUTTON_MODE || keyCode in KeyEvent.KEYCODE_BUTTON_1..KeyEvent.KEYCODE_BUTTON_16

    /**
     * Key events the companion window receives go to the host activity: all of them normally (the window should not get any, but a
     * device that locks the controller to the lower screen delivers them anyway). While the companion is taking text ([textFocus],
     * a note being typed), only a controller's keys are handed over; the keyboard's and Back stay with the companion.
     */
    fun forwardsKey(textFocus: Boolean, source: Int, keyCode: Int): Boolean =
        !textFocus || isPadSource(source) || isGamepadButton(keyCode)

    /** Joystick-class motion (sticks, hat D-pad, analog triggers) goes to the host activity. Touch, mouse and stylus stay. */
    /** Hands a companion touch on: [onCompanionTouch] sees every event, then the chained [onTouch] runs on ACTION_DOWN only. */
    fun <E> relayTouch(event: E, isDown: Boolean, onCompanionTouch: ((E) -> Unit)?, onTouch: (() -> Unit)?) {
        onCompanionTouch?.invoke(event)
        if (isDown) onTouch?.invoke()
    }

    fun forwardsMotion(source: Int): Boolean = source and InputDevice.SOURCE_CLASS_JOYSTICK != 0

    /**
     * Whether the companion window can take keys: only while it holds the focus for text ([TextEntry.holdsFocus]: a text tool is
     * selected or a note is typed), or while the system's focus lock sends the controller
     * to the companion's screen, where the window must be the focused one to receive the keys and hand them to the host.
     */
    fun windowFocusable(textEntry: Boolean, lock: FocusLock): Boolean = textEntry || lock == FocusLock.BOTTOM

    /**
     * The display the companion goes on: the first presentation-category display that is not the one the activity is on, or null
     * for single-screen mode. [presentationDisplayIds] is DisplayManager.getDisplays(DISPLAY_CATEGORY_PRESENTATION), in order.
     */
    fun selectDisplay(presentationDisplayIds: List<Int>, activityDisplayId: Int): Int? =
        presentationDisplayIds.firstOrNull { it != activityDisplayId }
}

/**
 * The system's screen focus mode on Retroid dual-screen devices (measured on the Duo, 2026-12-22): `Settings.System screen_focus_lock`
 * and the property `persist.sys.input.dispaly` (the vendor's spelling) are 0 on Auto, 1 locked to the top screen, 2 locked to the
 * bottom screen. Locked to the bottom, the vendor's input routing sends controller keys to the focused window of the second display
 * whatever Android's own display focus says. Devices without the setting are AUTO.
 */
enum class FocusLock {
    AUTO, TOP, BOTTOM;

    companion object {
        const val SETTING = "screen_focus_lock"
        const val PROPERTY = "persist.sys.input.dispaly"

        /** [setting] is the Settings.System value or null when it could not be read; [property] is the fallback. */
        fun from(setting: Int?, property: String?): FocusLock = when (setting ?: property?.trim()?.toIntOrNull()) {
            1 -> TOP
            2 -> BOTTOM
            else -> AUTO
        }
    }
}

/** When the host activity takes the controller back from another display. */
object FocusPolicy {
    /**
     * Android sends keys to the input dispatcher's focused display, and every display keeps its own focused window, so our window
     * can still report focus while the keys go to the other screen. The sign that another display took over is that our resumed
     * activity is no longer the top resumed one. A paused or stopped activity never reclaims (Home, Recents, a picker or another
     * app in front), and neither does one that is still top resumed: there the focus went to the notification shade or a system
     * dialog, which must keep it. While the companion takes text ([textEntry]) the guard is suspended: the companion window and
     * the soft keyboard are meant to hold the focus then. With the system focus lock on the companion's screen ([FocusLock.BOTTOM]) the
     * guard is off too: the controller is meant to arrive at the companion, which hands it on.
     */
    fun shouldReclaim(resumed: Boolean, topResumed: Boolean, finishing: Boolean, textEntry: Boolean = false, lock: FocusLock = FocusLock.AUTO): Boolean =
        resumed && !finishing && !topResumed && !textEntry && lock != FocusLock.BOTTOM

    /**
     * Whether a reclaim also puts a new cover window up. It does when the focus got away on its own: something may have been started
     * over the cover. Not after text entry ([afterTextEntry]): the companion held the focus on purpose, nothing is above it, and a
     * new window would rebuild the port's companion view (Void Stranger's notebook fell out of its edit mode after every note).
     */
    fun reshowAfterReclaim(afterTextEntry: Boolean, coverShown: Boolean): Boolean = coverShown && !afterTextEntry
}

/**
 * Text entry on the companion (the one exception to ADR 0015's touch-only rule: the soft keyboard while a note is typed), as a
 * state machine over [Effects] so it runs in JVM tests; CompanionPresentation supplies the window.
 *
 * The companion **holds the focus** ([holdsFocus]) while it is [armed] or [typing]: its window is focusable and the host's focus
 * guard stands down (no reclaim, no reshow). The system only gives the keyboard to the focused window of the focused display, and
 * display focus moves to the companion's screen only when a touch lands on a window that is already focusable. So:
 * - [arm] when a text tool is selected, before the touch that starts a note: that touch then moves display focus.
 * - [begin] asks for the keyboard and keeps asking (at window focus, at the next touch, and on a few timed retries) until it is
 *   up. One request right after the flag change is ignored by the system, because the window has no focus yet (Void Stranger
 *   0.2.0-rc5: no keyboard at all).
 * - [end] hides the keyboard. The window stays focusable while armed, so two notes in a row cost no focus round trip.
 */
class TextEntry(private val fx: Effects, private val retryMs: LongArray = RETRY_MS) {
    interface Effects {
        /** The window's focusable flag follows [holdsFocus] (and the system focus lock). */
        fun applyFocusable()
        /** Gives the editor view focus, restarts its input connection and asks the system for the soft keyboard. */
        fun showKeyboard()
        fun hideKeyboard()
        /** The soft keyboard is up on the companion's window. */
        fun keyboardVisible(): Boolean
        /** One pending [onTick] after [delayMs]; a new call replaces the old one. */
        fun schedule(delayMs: Long)
        fun cancelSchedule()
        /** [holdsFocus] changed: the host's focus guard stands down (true) or takes the controller back once (false). */
        fun holdChanged(held: Boolean)
    }

    var armed = false; private set
    var typing = false; private set
    private var attempt = 0

    /** The window is focusable for text and the focus guard must leave it alone. */
    val holdsFocus: Boolean get() = armed || typing

    fun arm(on: Boolean) {
        if (armed == on) return
        val was = holdsFocus; armed = on; held(was)
    }

    fun begin() {
        if (typing) return
        val was = holdsFocus; typing = true; attempt = 0; held(was)
        ask()
    }

    fun end() {
        if (!typing) return
        val was = holdsFocus; typing = false
        fx.cancelSchedule(); fx.hideKeyboard(); held(was)
    }

    fun onWindowFocus(has: Boolean) { if (has) askIfDown() }
    /** A touch on the companion ended (after the views saw it). */
    fun onTouchUp() = askIfDown()
    fun onTick() = askIfDown()

    private fun askIfDown() {
        if (!typing) return
        if (fx.keyboardVisible()) { fx.cancelSchedule(); return }
        ask()
    }

    private fun ask() {
        fx.showKeyboard()
        if (attempt < retryMs.size) fx.schedule(retryMs[attempt++])
    }

    private fun held(was: Boolean) { if (was != holdsFocus) { fx.applyFocusable(); fx.holdChanged(holdsFocus) } }

    companion object {
        /** About two seconds in all: the flag change, the window's focus and the keyboard's own start each take a few frames. */
        val RETRY_MS = longArrayOf(60, 120, 250, 500, 1000)
    }
}

/** The keys that are down, per device, so each gets a key-up when focus is lost and nothing sticks in the game. */
class HeldKeys {
    data class Key(val deviceId: Int, val keyCode: Int, val source: Int)
    private val held = LinkedHashMap<Long, Key>()

    fun onKey(deviceId: Int, keyCode: Int, source: Int, down: Boolean) {
        val id = deviceId.toLong() shl 32 or (keyCode.toLong() and 0xFFFFFFFFL)
        if (down) held[id] = Key(deviceId, keyCode, source) else held.remove(id)
    }

    /** Every key still down, in the order pressed; the set is empty afterwards. */
    fun drain(): List<Key> = held.values.toList().also { held.clear() }
}

/**
 * When one activity's cover (its companion window on the second display) is up. The cover is shown only while the app is in
 * front: from onStart to onStop, never after the activity finishes. Between two of our own activities (launcher to game) the
 * incoming one owns the cover, and the outgoing one's stays underneath until the incoming window has drawn its first frame
 * (see [CoverOwners]): a window that was just shown has no pixels yet, so taking the old one down in the same call left the
 * system's home screen visible for a frame or two. Plain logic over a [Cover], so it is unit tested; CompanionHost supplies
 * the real window.
 */
class CoverLifecycle(private val cover: Cover, private val owners: CoverOwners = CoverOwners.process) : OutgoingCover {
    interface Cover {
        /** Puts the window up. False when there is no second display or the system refused. */
        fun show(): Boolean
        fun dismiss()
        /**
         * Lets go of the window that is up without taking it down, so the next [show] puts a second one above it. The returned
         * function takes the old window down; [CoverOwners] calls it once the new one has drawn.
         */
        fun retire(): () -> Unit
        /** The window was taken down because another of our activities took the cover over (not by this activity's own stop). */
        fun yielded() {}
    }

    var started = false; private set
    var resumed = false; private set
    var finished = false; private set
    var shown = false; private set
    /** The window that is up has drawn a frame. Only a drawn cover lets the outgoing activity's cover go. */
    var drawn = false; private set

    /** The focus guard acts only while resumed: never after onPause or onStop, so it never fights Home or Recents. */
    val guardActive: Boolean get() = resumed && !finished

    /** Still entitled to a cover: started and not finishing. */
    override val wantsCover: Boolean get() = started && !finished

    fun onStart() { started = true; ensure() }
    fun onResume() { started = true; resumed = true; ensure() }
    fun onPause() { resumed = false }
    fun onStop() { started = false; resumed = false; drop(now = false) }
    /**
     * finish() was called, or the activity is being destroyed. [destroyed]: the window cannot outlive the activity, so it goes
     * at once even in the middle of a handoff.
     */
    fun onFinish(destroyed: Boolean = false) { finished = true; started = false; resumed = false; drop(now = destroyed) }

    /** Shows the cover if it should be up and is not, and takes it over from another of our activities. True when it is up. */
    fun ensure(): Boolean {
        if (!started || finished) return false
        if (!shown) { drawn = false; shown = cover.show() }
        if (shown) owners.claim(this)
        return shown
    }

    /** The window that is up has drawn its first frame (CompanionHost: the frame-commit callback of the new window). */
    fun onFirstFrame() {
        if (!shown || drawn) return
        drawn = true
        owners.firstFrame(this)
    }

    /** The system took the window away (display removed or changed); [ensure] puts it back. */
    fun onCoverLost() { shown = false; drawn = false; owners.release(this) }

    /**
     * Puts a new window up above the one that is up, to come back above anything that was started over it. The old window stays
     * underneath until the new one has drawn (the same handoff as between two activities, see [CoverOwners]): taking it down
     * first showed the home screen for a frame at every focus reclaim.
     */
    fun reshow(): Boolean {
        if (!shown || !wantsCover) return ensure()
        if (owners.isReplacing(this)) return true // the window of the last reshow has not drawn yet: it is already on its way to the top
        val old = RetiredCover(cover.retire())
        drawn = false
        shown = cover.show()
        if (!shown) { old.yieldCover(); owners.release(this); return false } // the second display went in between
        owners.replace(this, old)
        return true
    }

    private fun drop(now: Boolean) {
        // Handing over to an incoming cover that has not drawn yet: ours stays until it has (CoverOwners takes it down, at the latest
        // after the timeout), or the second display would show the home screen in between.
        if (!now && owners.isOutgoing(this)) return
        if (shown) { cover.dismiss(); shown = false; drawn = false }
        owners.release(this)
    }

    override fun yieldCover() { if (shown) { shown = false; drawn = false; cover.dismiss(); cover.yielded() } }
}

/** A cover that waits underneath a new one during a handoff: another activity's, or the same activity's window before a reshow. */
internal interface OutgoingCover {
    /** Its activity is still started and not finishing, so it keeps the cover if the incoming one goes before it drew. */
    val wantsCover: Boolean
    fun yieldCover()
}

/** The window an activity replaced in [CoverLifecycle.reshow]. Its activity already has the new one, so it never takes the cover back. */
internal class RetiredCover(private val takeDown: () -> Unit) : OutgoingCover {
    private var down = false
    override val wantsCover: Boolean get() = false
    override fun yieldCover() { if (!down) { down = true; takeDown() } }
}

/** Runs [task] once after [delayMs] unless the returned function is called first. The main thread's handler in the app, a fake in tests. */
fun interface CoverTimer {
    fun schedule(delayMs: Long, task: () -> Unit): () -> Unit
}

/**
 * Which activity's cover is up, one per process, and the handoff between two of them. When an activity claims the cover while
 * another's is up, the other becomes the **outgoing** one and keeps its window (underneath the new one) until the incoming cover
 * reports its first frame plus [settleMs] (the frame is submitted, not yet on the glass), or until [timeoutMs] after the claim so
 * a window that never draws cannot leave two covers up. The outgoing activity's own onStop inside that time does not take its
 * window down. If the incoming cover goes away before it drew, the outgoing one keeps the cover if it is still started and loses
 * it otherwise. An incoming activity with no cover (single-screen) never claims, so nothing here runs for it.
 *
 * The same handoff serves one activity replacing its own window ([replace], the focus guard's reshow): the old window is the
 * outgoing cover, and it goes at the first frame of the new one plus [settleMs], at [timeoutMs], or with the new one.
 */
class CoverOwners(private val timer: CoverTimer, private val timeoutMs: Long = HANDOFF_TIMEOUT_MS, private val settleMs: Long = HANDOFF_SETTLE_MS) {
    private var owner: CoverLifecycle? = null
    private var outgoing: OutgoingCover? = null
    private var replacing: CoverLifecycle? = null // the owner, while [outgoing] is its own retired window
    private var cancel: (() -> Unit)? = null

    fun isOutgoing(c: CoverLifecycle): Boolean = outgoing === c

    fun claim(c: CoverLifecycle) {
        if (owner === c) return
        val old = owner; owner = c
        if (outgoing === c) endHandoff(dismiss = false) // it came back (launcher restarted) before its successor drew
        if (old == null || !old.shown) return
        if (c.drawn) { endHandoff(dismiss = true); old.yieldCover(); return }
        wait(old)
    }

    /** True while [c]'s own retired window still waits under its new one. */
    fun isReplacing(c: CoverLifecycle): Boolean = replacing === c

    /** [c] put a new window up above its own; [old] is the one underneath, which goes once the new one has drawn. */
    internal fun replace(c: CoverLifecycle, old: OutgoingCover) {
        claim(c) // nothing when it already owns the cover
        wait(old) // a cover still waiting from an earlier handoff goes now: the retired window is above it and has pixels
        replacing = c
    }

    private fun wait(old: OutgoingCover) {
        endHandoff(dismiss = true) // only one cover waits underneath
        outgoing = old
        cancel = timer.schedule(timeoutMs) { cancel = null; endHandoff(dismiss = true) }
    }

    /** [c]'s window has drawn: the outgoing cover under it can go. */
    fun firstFrame(c: CoverLifecycle) {
        if (owner !== c || outgoing == null) return
        cancel?.invoke(); cancel = null
        if (settleMs <= 0) endHandoff(dismiss = true)
        else cancel = timer.schedule(settleMs) { cancel = null; endHandoff(dismiss = true) }
    }

    /** [c]'s cover is down (stopped, finished or lost). */
    fun release(c: CoverLifecycle) {
        if (outgoing === c) endHandoff(dismiss = false)
        if (owner !== c) return
        owner = null
        val o = outgoing ?: return
        // The incoming cover went before the handoff completed: the outgoing activity keeps the cover if it is still in front.
        val keeps = o.wantsCover
        endHandoff(dismiss = !keeps)
        if (keeps && o is CoverLifecycle) owner = o
    }

    private fun endHandoff(dismiss: Boolean) {
        cancel?.invoke(); cancel = null
        val o = outgoing; outgoing = null; replacing = null
        if (dismiss) o?.yieldCover()
    }

    companion object {
        const val HANDOFF_TIMEOUT_MS = 500L
        const val HANDOFF_SETTLE_MS = 50L
        /** The process's owners, on the main thread's timer (first used from an activity's onStart). */
        val process: CoverOwners by lazy { CoverOwners(MainThreadCoverTimer) }
    }
}


/** At most [max] events in any [windowMs]: stops a Presentation the system keeps cancelling, or a focus retry, from looping. */
class RateLimit(val max: Int, private val windowMs: Long) {
    private val times = ArrayDeque<Long>()
    fun allow(nowMs: Long): Boolean {
        while (times.isNotEmpty() && nowMs - times.first() >= windowMs) times.removeFirst()
        if (times.size >= max) return false
        times.addLast(nowMs)
        return true
    }
}
