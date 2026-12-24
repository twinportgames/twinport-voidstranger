package io.github.twinportgames.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A button acts only on a key-up whose key-down it saw (shared-cause fix with Sisyphus eba037a and Ay Caramba, 24 Dec). */
class ConfirmPressTest {
    @Test fun aFullPressFires() {
        val p = ConfirmPress()
        p.down(repeat = 0)
        assertTrue(p.up(canceled = false))
    }
    @Test fun aKeyUpWithoutItsDownDoesNothing() {
        // A on the screen before opened this one on key-down: its key-up lands here and must not press the first row.
        assertFalse(ConfirmPress().up(canceled = false))
    }
    @Test fun losingFocusCancelsThePress() {
        val p = ConfirmPress()
        p.down(repeat = 0); p.cancel()
        assertFalse(p.up(canceled = false))
    }
    @Test fun aCanceledKeyUpDoesNothing() {
        // The companion's focus handoff releases held keys with FLAG_CANCELED.
        val p = ConfirmPress()
        p.down(repeat = 0)
        assertFalse(p.up(canceled = true))
        assertFalse(p.up(canceled = false))
    }
    @Test fun aRepeatDoesNotStartAPress() {
        val p = ConfirmPress()
        p.down(repeat = 3)
        assertFalse(p.up(canceled = false))
    }
    @Test fun onePressFiresOnce() {
        val p = ConfirmPress()
        p.down(repeat = 0)
        assertTrue(p.up(canceled = false))
        assertFalse(p.up(canceled = false))
    }
}
