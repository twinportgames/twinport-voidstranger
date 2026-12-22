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
     * Whether the companion window can take keys: only while a note is typed, or while the system's focus lock sends the controller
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
 * incoming one owns the cover: it shows its own first, then the outgoing one's is dismissed, so there is never a gap and never
 * two. Plain logic over a [Cover], so it is unit tested; CompanionHost supplies the real window.
 */
class CoverLifecycle(private val cover: Cover, private val owners: CoverOwners = CoverOwners.process) {
    interface Cover {
        /** Puts the window up. False when there is no second display or the system refused. */
        fun show(): Boolean
        fun dismiss()
    }

    var started = false; private set
    var resumed = false; private set
    var finished = false; private set
    var shown = false; private set

    /** The focus guard acts only while resumed: never after onPause or onStop, so it never fights Home or Recents. */
    val guardActive: Boolean get() = resumed && !finished

    fun onStart() { started = true; ensure() }
    fun onResume() { started = true; resumed = true; ensure() }
    fun onPause() { resumed = false }
    fun onStop() { started = false; resumed = false; drop() }
    /** finish() was called, or the activity is being destroyed. */
    fun onFinish() { finished = true; started = false; resumed = false; drop() }

    /** Shows the cover if it should be up and is not, and takes it over from another of our activities. True when it is up. */
    fun ensure(): Boolean {
        if (!started || finished) return false
        if (!shown) shown = cover.show()
        if (shown) owners.claim(this)
        return shown
    }

    /** The system took the window away (display removed or changed); [ensure] puts it back. */
    fun onCoverLost() { shown = false; owners.release(this) }

    /** Takes the window down and puts it up again, to come back above anything that was started over it. */
    fun reshow(): Boolean { if (shown) { cover.dismiss(); shown = false }; return ensure() }

    private fun drop() { if (shown) { cover.dismiss(); shown = false }; owners.release(this) }

    internal fun yieldCover() { if (shown) { cover.dismiss(); shown = false } }
}

/** Which activity's cover is up: one per process, so two of our activities never both cover the second display. */
class CoverOwners {
    private var owner: CoverLifecycle? = null
    fun claim(c: CoverLifecycle) { val old = owner; owner = c; if (old !== c) old?.yieldCover() }
    fun release(c: CoverLifecycle) { if (owner === c) owner = null }
    companion object { val process = CoverOwners() }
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
