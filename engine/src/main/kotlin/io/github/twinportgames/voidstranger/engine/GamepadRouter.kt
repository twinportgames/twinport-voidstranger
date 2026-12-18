package io.github.twinportgames.voidstranger.engine

import android.hardware.input.InputManager
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent

// Derived from the Butterscotch Android frontend (GamepadRouter.kt, AGPL-3.0). See NOTICE.
//
// Translates Android physical-controller input into the runner's canonical gamepad feed, so the game sees a real gamepad
// through gamepad_* and shows controller prompts (ADR 0014). Keys carry face buttons and shoulders; joystick motion carries
// the sticks, the D-pad as hat axes (the Duo's only D-pad signal) and analog triggers. Events go through [sink], which
// must be thread-safe (the render thread applies them between beginFrame and stepAndDraw).
//
// Android device ids are arbitrary, so each controller gets the lowest free slot. All methods run on the main thread.
class GamepadRouter(private val sink: GamepadSink) {
    private val deviceToSlot = HashMap<Int, Int>()
    private val slotInUse = BooleanArray(MAX_GAMEPADS)
    private val padStates = arrayOfNulls<PadState>(MAX_GAMEPADS)

    val listener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = onDeviceAdded(deviceId)
        override fun onInputDeviceRemoved(deviceId: Int) = onDeviceRemoved(deviceId)
        override fun onInputDeviceChanged(deviceId: Int) = onDeviceAdded(deviceId)
    }

    private class PadState {
        val lastAxis = FloatArray(AXIS_COUNT) { Float.NaN }
        var lastHatX = 0
        var lastHatY = 0
        var leftTriggerDown = false
        var rightTriggerDown = false
    }

    /** The lowest slot with a physical controller, or -1. */
    val primarySlot: Int get() = deviceToSlot.values.minOrNull() ?: -1

    fun refresh() {
        for (id in InputDevice.getDeviceIds()) {
            val device = InputDevice.getDevice(id) ?: continue
            if (isGameController(device)) ensureSlot(id, device)
        }
    }

    fun onDeviceAdded(deviceId: Int) {
        val device = InputDevice.getDevice(deviceId) ?: return
        if (isGameController(device)) ensureSlot(deviceId, device)
    }

    fun onDeviceRemoved(deviceId: Int) {
        val slot = deviceToSlot.remove(deviceId) ?: return
        slotInUse[slot] = false
        padStates[slot] = null
        sink.gamepadDisconnected(slot)
    }

    /** Drops every controller so no button is left stuck down (activity paused). */
    fun releaseAll() {
        for (slot in deviceToSlot.values) sink.gamepadDisconnected(slot)
        deviceToSlot.clear()
        slotInUse.fill(false)
        padStates.fill(null)
    }

    /** True when the key belongs to a physical controller and was forwarded to the game. Unmapped keys (BACK) return false. */
    fun handleKeyEvent(event: KeyEvent): Boolean {
        val slot = ensureSlot(event.deviceId, event.device)
        if (slot < 0) return false
        val button = keyCodeToButton(event.keyCode)
        if (button < 0) return false
        when (event.action) {
            KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) sink.gamepadButton(slot, button, true)
            KeyEvent.ACTION_UP -> sink.gamepadButton(slot, button, false)
            else -> return false
        }
        return true
    }

    fun handleMotionEvent(event: MotionEvent): Boolean {
        if (event.source and InputDevice.SOURCE_JOYSTICK != InputDevice.SOURCE_JOYSTICK) return false
        if (event.action != MotionEvent.ACTION_MOVE) return false
        val slot = ensureSlot(event.deviceId, event.device)
        if (slot < 0) return false
        val state = padStates[slot] ?: return false
        sendAxis(slot, state, AXIS_LH, event.getAxisValue(MotionEvent.AXIS_X))
        sendAxis(slot, state, AXIS_LV, event.getAxisValue(MotionEvent.AXIS_Y))
        sendAxis(slot, state, AXIS_RH, event.getAxisValue(MotionEvent.AXIS_Z))
        sendAxis(slot, state, AXIS_RV, event.getAxisValue(MotionEvent.AXIS_RZ))
        updateHat(slot, state, event.getAxisValue(MotionEvent.AXIS_HAT_X), event.getAxisValue(MotionEvent.AXIS_HAT_Y))
        val left = maxOf(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE))
        val right = maxOf(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS))
        updateTrigger(slot, state, true, left)
        updateTrigger(slot, state, false, right)
        return true
    }

    private fun ensureSlot(deviceId: Int, device: InputDevice?): Int {
        deviceToSlot[deviceId]?.let { return it }
        if (device == null || !isGameController(device)) return -1
        val slot = slotInUse.indexOfFirst { !it }
        if (slot < 0) return -1
        slotInUse[slot] = true
        padStates[slot] = PadState()
        deviceToSlot[deviceId] = slot
        sink.gamepadConnected(slot, device.name)
        return slot
    }

    private fun sendAxis(slot: Int, state: PadState, axis: Int, value: Float) {
        if (state.lastAxis[axis] == value) return
        state.lastAxis[axis] = value
        sink.gamepadAxis(slot, axis, value)
    }

    private fun updateHat(slot: Int, state: PadState, hatX: Float, hatY: Float) {
        val newX = signOf(hatX)
        if (newX != state.lastHatX) {
            state.lastHatX = newX
            sink.gamepadButton(slot, Pad.DPAD_LEFT, newX < 0)
            sink.gamepadButton(slot, Pad.DPAD_RIGHT, newX > 0)
        }
        val newY = signOf(hatY)
        if (newY != state.lastHatY) {
            state.lastHatY = newY
            sink.gamepadButton(slot, Pad.DPAD_UP, newY < 0)
            sink.gamepadButton(slot, Pad.DPAD_DOWN, newY > 0)
        }
    }

    private fun updateTrigger(slot: Int, state: PadState, isLeft: Boolean, value: Float) {
        val pressed = value >= TRIGGER_THRESHOLD
        val last = if (isLeft) state.leftTriggerDown else state.rightTriggerDown
        if (pressed == last) return
        if (isLeft) state.leftTriggerDown = pressed else state.rightTriggerDown = pressed
        sink.gamepadButton(slot, if (isLeft) Pad.TRIGGER_L else Pad.TRIGGER_R, pressed)
    }

    companion object {
        private const val MAX_GAMEPADS = 16 // mirrors MAX_GAMEPADS in Butterscotch's runner_gamepad.h
        private const val AXIS_COUNT = 4
        private const val HAT_THRESHOLD = 0.5f
        private const val TRIGGER_THRESHOLD = 0.5f
        private const val AXIS_LH = 0
        private const val AXIS_LV = 1
        private const val AXIS_RH = 2
        private const val AXIS_RV = 3

        fun isGameController(device: InputDevice): Boolean {
            val sources = device.sources
            return (sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD) ||
                (sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK)
        }

        private fun signOf(value: Float): Int = when {
            value > HAT_THRESHOLD -> 1
            value < -HAT_THRESHOLD -> -1
            else -> 0
        }

        /** Android keycode to canonical button index, or -1 to leave the event alone. */
        fun keyCodeToButton(keyCode: Int): Int = when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_A -> Pad.FACE1
            KeyEvent.KEYCODE_BUTTON_B -> Pad.FACE2
            KeyEvent.KEYCODE_BUTTON_X -> Pad.FACE3
            KeyEvent.KEYCODE_BUTTON_Y -> Pad.FACE4
            KeyEvent.KEYCODE_BUTTON_L1 -> Pad.SHOULDER_L
            KeyEvent.KEYCODE_BUTTON_R1 -> Pad.SHOULDER_R
            KeyEvent.KEYCODE_BUTTON_L2 -> Pad.TRIGGER_L
            KeyEvent.KEYCODE_BUTTON_R2 -> Pad.TRIGGER_R
            KeyEvent.KEYCODE_BUTTON_SELECT -> Pad.SELECT
            KeyEvent.KEYCODE_BUTTON_START -> Pad.START
            KeyEvent.KEYCODE_BUTTON_THUMBL -> Pad.STICK_L
            KeyEvent.KEYCODE_BUTTON_THUMBR -> Pad.STICK_R
            KeyEvent.KEYCODE_DPAD_UP -> Pad.DPAD_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> Pad.DPAD_DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> Pad.DPAD_LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> Pad.DPAD_RIGHT
            KeyEvent.KEYCODE_BUTTON_MODE -> Pad.HOME
            else -> -1
        }
    }
}

/** Canonical button slots of the runner's gamepad feed (runner_gamepad.h). */
object Pad {
    const val FACE1 = 0
    const val FACE2 = 1
    const val FACE3 = 2
    const val FACE4 = 3
    const val SHOULDER_L = 4
    const val SHOULDER_R = 5
    const val TRIGGER_L = 6
    const val TRIGGER_R = 7
    const val SELECT = 8
    const val START = 9
    const val STICK_L = 10
    const val STICK_R = 11
    const val DPAD_UP = 12
    const val DPAD_DOWN = 13
    const val DPAD_LEFT = 14
    const val DPAD_RIGHT = 15
    const val HOME = 16
}

/** Where gamepad events go. Implementations must be safe to call from the main thread and apply on the render thread. */
interface GamepadSink {
    fun gamepadConnected(slot: Int, name: String?)
    fun gamepadDisconnected(slot: Int)
    fun gamepadButton(slot: Int, button: Int, isDown: Boolean)
    fun gamepadAxis(slot: Int, axis: Int, value: Float)
}
