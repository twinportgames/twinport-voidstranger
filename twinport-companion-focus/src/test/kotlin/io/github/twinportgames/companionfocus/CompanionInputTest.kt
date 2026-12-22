package io.github.twinportgames.companionfocus

import android.view.InputDevice
import android.view.KeyEvent
import android.view.WindowManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionInputTest {
    private val pad = InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_KEYBOARD
    private val keyboard = InputDevice.SOURCE_KEYBOARD

    /** A window that cannot take keys never moves display focus when touched: this is what keeps the pad on the game. */
    @Test fun companionWindowIsNeverFocusableAndLetsOutsideTouchesThrough() {
        val f = CompanionInput.WINDOW_FLAGS
        assertTrue(f and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0)
        assertTrue(f and WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL != 0)
    }

    // ---- forwarding ----

    @Test fun everyKeyTheCompanionReceivesGoesToTheHost() {
        assertTrue(CompanionInput.forwardsKey(false, pad, KeyEvent.KEYCODE_BUTTON_A))
        assertTrue(CompanionInput.forwardsKey(false, pad, KeyEvent.KEYCODE_DPAD_UP))
        assertTrue(CompanionInput.forwardsKey(false, keyboard, KeyEvent.KEYCODE_BACK))
        assertTrue("L1/R1 must never reach the launcher under us", CompanionInput.forwardsKey(false, pad, KeyEvent.KEYCODE_BUTTON_L1))
    }

    @Test fun whileTypingANoteOnlyTheControllerIsHandedOver() {
        assertTrue(CompanionInput.forwardsKey(true, pad, KeyEvent.KEYCODE_BUTTON_B))
        assertTrue("a pad filed as a keyboard still counts by its button", CompanionInput.forwardsKey(true, keyboard, KeyEvent.KEYCODE_BUTTON_START))
        assertFalse(CompanionInput.forwardsKey(true, keyboard, KeyEvent.KEYCODE_A))
        assertFalse(CompanionInput.forwardsKey(true, keyboard, KeyEvent.KEYCODE_BACK))
    }

    @Test fun joystickMotionGoesToTheHostTouchAndMouseStay() {
        assertTrue(CompanionInput.forwardsMotion(InputDevice.SOURCE_JOYSTICK))
        assertTrue(CompanionInput.forwardsMotion(InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_JOYSTICK))
        assertFalse(CompanionInput.forwardsMotion(InputDevice.SOURCE_TOUCHSCREEN))
        assertFalse(CompanionInput.forwardsMotion(InputDevice.SOURCE_MOUSE))
        assertFalse(CompanionInput.forwardsMotion(InputDevice.SOURCE_STYLUS))
    }

    /** A touch on the companion, then at once a pad press: the touch stays with the companion and moves no focus (the window cannot take
     *  keys), and the press goes to the game, whether Android delivers it to the game window or, on a lower-screen-locked device, to ours. */
    @Test fun aTouchOnTheCompanionThenAPadPressReachesTheGame() {
        assertFalse("the touch is the companion's", CompanionInput.forwardsMotion(InputDevice.SOURCE_TOUCHSCREEN))
        assertTrue("the touched window cannot take keys, so display focus stays on the game", CompanionInput.WINDOW_FLAGS and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0)
        assertTrue(CompanionInput.forwardsKey(textFocus = false, source = pad, keyCode = KeyEvent.KEYCODE_BUTTON_A))
        assertTrue("and if focus did move, the guard takes it back", FocusPolicy.shouldReclaim(resumed = true, topResumed = false, finishing = false))
    }

    // ---- display selection ----

    @Test fun theCompanionGoesOnTheFirstPresentationDisplayThatIsNotOurs() {
        assertEquals(2, CompanionInput.selectDisplay(listOf(2), activityDisplayId = 0)) // the Duo
        assertEquals(2, CompanionInput.selectDisplay(listOf(0, 2, 5), 0))
        assertEquals(5, CompanionInput.selectDisplay(listOf(2, 5), activityDisplayId = 2))
    }

    @Test fun noOtherDisplayMeansSingleScreenMode() {
        assertNull(CompanionInput.selectDisplay(emptyList(), 0))
        assertNull(CompanionInput.selectDisplay(listOf(0), 0))
    }

    // ---- taking the pad back from the other display ----

    @Test fun reclaimsOnlyWhileResumedAndNoLongerTopResumed() {
        assertTrue(FocusPolicy.shouldReclaim(resumed = true, topResumed = false, finishing = false))
        assertFalse("shade or system dialog: we are still top resumed", FocusPolicy.shouldReclaim(resumed = true, topResumed = true, finishing = false))
        assertFalse("Home, Recents, a picker or another app is in front", FocusPolicy.shouldReclaim(resumed = false, topResumed = false, finishing = false))
        assertFalse(FocusPolicy.shouldReclaim(resumed = true, topResumed = false, finishing = true))
        assertFalse("typing a note: the companion and the soft keyboard hold the focus", FocusPolicy.shouldReclaim(resumed = true, topResumed = false, finishing = false, textEntry = true))
    }

    @Test fun heldKeysAreReleasedOncePerDevice() {
        val h = HeldKeys()
        h.onKey(61, KeyEvent.KEYCODE_BUTTON_A, pad, true)
        h.onKey(61, KeyEvent.KEYCODE_BUTTON_A, pad, true) // key repeat
        h.onKey(61, KeyEvent.KEYCODE_BUTTON_L1, pad, true)
        h.onKey(70, KeyEvent.KEYCODE_BUTTON_A, pad, true) // a second pad
        h.onKey(61, KeyEvent.KEYCODE_BUTTON_L1, pad, false)
        assertEquals(
            listOf(HeldKeys.Key(61, KeyEvent.KEYCODE_BUTTON_A, pad), HeldKeys.Key(70, KeyEvent.KEYCODE_BUTTON_A, pad)),
            h.drain(),
        )
        assertTrue(h.drain().isEmpty())
    }

    // ---- the system focus lock (Retroid) ----

    @Test fun focusLockReadsTheSettingAndFallsBackToTheProperty() {
        assertEquals(FocusLock.AUTO, FocusLock.from(0, "0"))
        assertEquals(FocusLock.TOP, FocusLock.from(1, "1"))
        assertEquals(FocusLock.BOTTOM, FocusLock.from(2, "2"))
        assertEquals("the setting wins", FocusLock.AUTO, FocusLock.from(0, "2"))
        assertEquals(FocusLock.BOTTOM, FocusLock.from(null, "2"))
        assertEquals(FocusLock.BOTTOM, FocusLock.from(null, " 2\n"))
        assertEquals("other devices have neither", FocusLock.AUTO, FocusLock.from(null, null))
        assertEquals(FocusLock.AUTO, FocusLock.from(null, ""))
        assertEquals(FocusLock.AUTO, FocusLock.from(7, null))
    }

    /** User requirement: the game gets the pad whatever the focus mode. Locked to the bottom screen, the keys arrive at the companion. */
    @Test fun lockedToTheBottomScreenTheCompanionTakesTheKeysAndHandsEveryOneOn() {
        assertTrue(CompanionInput.windowFocusable(textEntry = false, lock = FocusLock.BOTTOM))
        assertTrue(CompanionInput.forwardsKey(false, pad, KeyEvent.KEYCODE_BUTTON_A))
        assertTrue(CompanionInput.forwardsKey(false, pad, KeyEvent.KEYCODE_BUTTON_L1))
        assertTrue(CompanionInput.forwardsMotion(InputDevice.SOURCE_JOYSTICK))
        assertFalse("the guard is off: focus belongs on the companion in this mode", FocusPolicy.shouldReclaim(resumed = true, topResumed = false, finishing = false, lock = FocusLock.BOTTOM))
    }

    @Test fun onAutoAndLockedToTheTopTheCompanionNeverTakesKeys() {
        assertFalse(CompanionInput.windowFocusable(false, FocusLock.AUTO))
        assertFalse(CompanionInput.windowFocusable(false, FocusLock.TOP))
        assertTrue("only while a note is typed", CompanionInput.windowFocusable(true, FocusLock.AUTO))
        assertTrue(FocusPolicy.shouldReclaim(resumed = true, topResumed = false, finishing = false, lock = FocusLock.TOP))
    }

    @Test fun rateLimitSlides() {
        val r = RateLimit(max = 3, windowMs = 1000)
        assertTrue(r.allow(0)); assertTrue(r.allow(10)); assertTrue(r.allow(20))
        assertFalse(r.allow(30))
        assertFalse(r.allow(999))
        assertTrue(r.allow(1001))
    }

    // ---- companion touch relay ----

    @Test fun hostCallbackSeesEveryTouchEventAndChainedOnTouchOnlyTheDown() {
        val seen = mutableListOf<String>()
        CompanionInput.relayTouch("down", true, { seen += "host:$it" }, { seen += "chain" })
        CompanionInput.relayTouch("move", false, { seen += "host:$it" }, { seen += "chain" })
        CompanionInput.relayTouch("up", false, { seen += "host:$it" }, { seen += "chain" })
        assertEquals(listOf("host:down", "chain", "host:move", "host:up"), seen)
    }

    @Test fun relayWorksWithEitherCallbackMissing() {
        val seen = mutableListOf<String>()
        CompanionInput.relayTouch("down", true, null, { seen += "chain" })
        CompanionInput.relayTouch("down", true, { seen += "host" }, null)
        CompanionInput.relayTouch<String>("down", true, null, null)
        assertEquals(listOf("chain", "host"), seen)
    }
}
