package io.github.twinportgames.companionfocus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The typing state of the companion window. The bug it locks down (Void Stranger 0.2.0-rc5, 2026-12-23): the keyboard was asked
 * for once, before the window could have focus, and never again, so it never came up.
 */
class TextEntryTest {
    private class Fx : TextEntry.Effects {
        val log = ArrayList<String>()
        var visible = false
        var pending: Long? = null
        override fun applyFocusable() { log += "focusable" }
        override fun showKeyboard() { log += "show" }
        override fun hideKeyboard() { log += "hide" }
        override fun keyboardVisible() = visible
        override fun schedule(delayMs: Long) { pending = delayMs }
        override fun cancelSchedule() { pending = null }
        override fun holdChanged(held: Boolean) { log += "hold=$held" }
        fun shows() = log.count { it == "show" }
    }

    private fun entry(fx: Fx, retries: LongArray = longArrayOf(50, 100, 200)) = TextEntry(fx, retries)

    @Test fun idleHoldsNothing() {
        val fx = Fx(); val e = entry(fx)
        assertFalse(e.holdsFocus); assertFalse(e.typing); assertFalse(e.armed)
        e.onWindowFocus(true); e.onTouchUp(); e.onTick(); e.end(); e.arm(false)
        assertTrue("nothing happens outside typing", fx.log.isEmpty())
    }

    @Test fun armingMakesTheWindowFocusableAndStandsTheGuardDownWithoutAKeyboard() {
        val fx = Fx(); val e = entry(fx)
        e.arm(true)
        assertTrue(e.holdsFocus); assertFalse(e.typing)
        assertEquals(listOf("focusable", "hold=true"), fx.log)
        e.arm(true)
        assertEquals("arming twice changes nothing", 2, fx.log.size)
        e.arm(false)
        assertFalse(e.holdsFocus)
        assertEquals(listOf("focusable", "hold=true", "focusable", "hold=false"), fx.log)
    }

    @Test fun typingAsksForTheKeyboardAtOnceAndKeepsAskingUntilItIsUp() {
        val fx = Fx(); val e = entry(fx)
        e.begin()
        assertEquals(listOf("focusable", "hold=true", "show"), fx.log)
        assertEquals(50L, fx.pending)
        e.onTick(); assertEquals(2, fx.shows()); assertEquals(100L, fx.pending)
        e.onTick(); assertEquals(3, fx.shows()); assertEquals(200L, fx.pending)
        fx.pending = null
        e.onTick(); assertEquals(4, fx.shows())
        assertEquals("the retries end", null, fx.pending)
    }

    /** The rc5 failure: the first request comes before the window has focus and is ignored by the system. */
    @Test fun theKeyboardIsAskedForAgainWhenTheWindowGainsFocus() {
        val fx = Fx(); val e = entry(fx)
        e.begin()
        e.onWindowFocus(false); assertEquals(1, fx.shows())
        e.onWindowFocus(true); assertEquals(2, fx.shows())
    }

    /** A touch on the now focusable window is what moves the system's display focus to the companion's screen. */
    @Test fun theKeyboardIsAskedForAgainAtTheNextTouchWhileItIsNotUp() {
        val fx = Fx(); val e = entry(fx)
        e.begin()
        e.onTouchUp(); assertEquals(2, fx.shows())
        fx.visible = true
        e.onTouchUp(); e.onWindowFocus(true)
        assertEquals("up already: left alone, so composing text is not reset", 2, fx.shows())
    }

    @Test fun onceTheKeyboardIsUpTheRetriesStop() {
        val fx = Fx(); val e = entry(fx)
        e.begin()
        fx.visible = true
        e.onTick()
        assertEquals(1, fx.shows()); assertEquals(null, fx.pending)
    }

    @Test fun endingHidesTheKeyboardReleasesTheWindowAndResumesTheGuard() {
        val fx = Fx(); val e = entry(fx)
        e.begin(); fx.log.clear()
        e.end()
        assertEquals(listOf("hide", "focusable", "hold=false"), fx.log)
        assertEquals(null, fx.pending)
        assertFalse(e.holdsFocus)
        e.onTick(); e.onWindowFocus(true); e.onTouchUp(); e.end()
        assertEquals("nothing after the end", 3, fx.log.size)
    }

    @Test fun anArmedWindowStaysFocusableBetweenNotesAndTheGuardStaysDown() {
        val fx = Fx(); val e = entry(fx)
        e.arm(true); fx.log.clear()
        e.begin()
        assertEquals("already focusable: only the keyboard", listOf("show"), fx.log)
        e.end()
        assertEquals(listOf("show", "hide"), fx.log)
        assertTrue("still armed: no reclaim between two notes", e.holdsFocus)
        e.arm(false)
        assertEquals(listOf("show", "hide", "focusable", "hold=false"), fx.log)
    }

    @Test fun disarmingWhileTypingKeepsTheWindowUntilTheNoteEnds() {
        val fx = Fx(); val e = entry(fx)
        e.arm(true); e.begin(); fx.log.clear()
        e.arm(false)
        assertTrue(e.holdsFocus); assertTrue(fx.log.isEmpty())
        e.end()
        assertEquals(listOf("hide", "focusable", "hold=false"), fx.log)
    }

    @Test fun beginningTwiceDoesNotRestart() {
        val fx = Fx(); val e = entry(fx)
        e.begin(); e.begin()
        assertEquals(1, fx.shows())
    }

    // ---- the guard around text entry ----

    @Test fun theGuardStandsDownWhileTheCompanionHoldsTheFocusForText() {
        assertFalse(FocusPolicy.shouldReclaim(resumed = true, topResumed = false, finishing = false, textEntry = true))
        assertTrue(FocusPolicy.shouldReclaim(resumed = true, topResumed = false, finishing = false, textEntry = false))
    }

    /** rc5: every finished note replaced the companion window, and with it the port's whole companion view. */
    @Test fun takingTheControllerBackAfterTextDoesNotReplaceTheCover() {
        assertFalse(FocusPolicy.reshowAfterReclaim(afterTextEntry = true, coverShown = true))
        assertTrue("something was started over the cover: come back above it", FocusPolicy.reshowAfterReclaim(afterTextEntry = false, coverShown = true))
        assertFalse(FocusPolicy.reshowAfterReclaim(afterTextEntry = false, coverShown = false))
    }
}
