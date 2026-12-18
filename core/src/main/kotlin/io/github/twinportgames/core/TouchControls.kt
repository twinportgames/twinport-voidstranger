package io.github.twinportgames.core

/** The "Touch controls" setting. Auto hides the Undo and Restart buttons while a physical gamepad is in use. */
enum class TouchControlsMode(val label: String) {
    AUTO("Auto"), ON("On"), OFF("Off");

    fun next() = entries[(ordinal + 1) % entries.size]

    companion object {
        fun parse(s: String?) = entries.firstOrNull { it.name == s } ?: AUTO
    }
}

/**
 * Decides whether the on-screen and companion Undo and Restart buttons show. In Auto mode any
 * physical gamepad input hides them and any touch shows them again. The notepad is not governed by
 * this: it is touch by nature.
 */
class TouchControlsPolicy(var mode: TouchControlsMode = TouchControlsMode.AUTO) {
    private var gamepadLast = false

    val buttonsVisible: Boolean
        get() = when (mode) {
            TouchControlsMode.ON -> true
            TouchControlsMode.OFF -> false
            TouchControlsMode.AUTO -> !gamepadLast
        }

    fun onGamepadInput() { gamepadLast = true }
    fun onTouch() { gamepadLast = false }
}
