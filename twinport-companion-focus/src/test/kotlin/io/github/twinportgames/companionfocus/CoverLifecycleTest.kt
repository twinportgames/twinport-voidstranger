package io.github.twinportgames.companionfocus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverLifecycleTest {
    private class FakeCover(val name: String, val log: MutableList<String>, var available: Boolean = true) : CoverLifecycle.Cover {
        var up = false
        override fun show(): Boolean { if (available) { up = true; log += "$name shown" }; return available }
        override fun dismiss() { up = false; log += "$name dismissed" }
    }

    private val log = ArrayList<String>()
    private val owners = CoverOwners()
    private fun activity(name: String, available: Boolean = true): Pair<CoverLifecycle, FakeCover> {
        val c = FakeCover(name, log, available); return CoverLifecycle(c, owners) to c
    }

    /** User bug 2026-12-22: after Home the companion still covered the bottom screen. */
    @Test fun startStopStartShowsDismissesShows() {
        val (a, cover) = activity("game")
        a.onStart(); a.onResume()
        assertTrue(cover.up)
        a.onPause(); assertTrue("pause alone keeps the cover (no gap while another of our activities comes up)", cover.up)
        a.onStop(); assertFalse(cover.up)
        a.onStart(); a.onResume(); assertTrue(cover.up)
        assertEquals(listOf("game shown", "game dismissed", "game shown"), log)
    }

    @Test fun finishDismissesAndNothingBringsItBack() {
        val (a, cover) = activity("game")
        a.onStart(); a.onResume()
        a.onFinish()
        assertFalse(cover.up)
        assertFalse(a.ensure()); a.onResume(); assertFalse(a.reshow())
        assertFalse(cover.up)
        assertEquals(listOf("game shown", "game dismissed"), log)
    }

    @Test fun launcherToGameAndBackLeavesExactlyOneCoverAndNoGap() {
        val (launcher, lc) = activity("launcher")
        val (game, gc) = activity("game")
        launcher.onStart(); launcher.onResume()
        // Play: Android pauses the launcher, starts and resumes the game, then stops the launcher.
        launcher.onPause()
        assertTrue("no gap: the launcher still covers while the game starts", lc.up)
        game.onStart()
        assertTrue(gc.up); assertFalse("the incoming activity owns the cover", lc.up)
        game.onResume(); launcher.onStop()
        assertEquals(1, listOf(lc, gc).count { it.up })
        // Quit to launcher: the game pauses, the launcher restarts, the game stops and is destroyed.
        game.onFinish()
        launcher.onStart(); launcher.onResume()
        assertTrue(lc.up); assertFalse(gc.up)
        game.onStop()
        assertTrue("the outgoing activity's late stop must not take the launcher's cover down", lc.up)
        assertEquals(listOf("launcher shown", "game shown", "launcher dismissed", "game dismissed", "launcher shown"), log)
    }

    @Test fun guardIsInactiveWhenNotResumed() {
        val (a, _) = activity("game")
        assertFalse(a.guardActive)
        a.onStart(); assertFalse(a.guardActive)
        a.onResume(); assertTrue(a.guardActive)
        a.onPause(); assertFalse("Home and Recents pause us: never reclaim after that", a.guardActive)
        a.onStop(); assertFalse(a.guardActive)
        a.onStart(); a.onResume(); a.onFinish(); assertFalse(a.guardActive)
    }

    @Test fun noSecondDisplayMeansNoCoverUntilOneAppears() {
        val (a, cover) = activity("game", available = false)
        a.onStart(); a.onResume()
        assertFalse(a.shown)
        cover.available = true
        assertTrue(a.ensure()); assertTrue(cover.up)
    }

    @Test fun aCoverTheSystemCancelledComesBackAndReshowReplacesIt() {
        val (a, cover) = activity("game")
        a.onStart(); a.onResume()
        cover.up = false; a.onCoverLost()
        assertTrue(a.ensure()); assertTrue(cover.up)
        assertTrue(a.reshow())
        assertEquals(listOf("game shown", "game shown", "game dismissed", "game shown"), log)
    }
}
