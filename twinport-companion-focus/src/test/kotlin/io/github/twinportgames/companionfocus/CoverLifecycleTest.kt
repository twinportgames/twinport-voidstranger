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
        override fun yielded() { log += "$name yielded" }
    }

    /** Virtual time: tasks run in order when [advance] passes their due time. */
    private class FakeTimer : CoverTimer {
        private class Task(val due: Long, val run: () -> Unit)
        private val tasks = ArrayList<Task>()
        var now = 0L; private set
        val pending: Int get() = tasks.size
        override fun schedule(delayMs: Long, task: () -> Unit): () -> Unit {
            val t = Task(now + delayMs, task); tasks += t
            return { tasks.remove(t) }
        }
        fun advance(ms: Long) {
            val end = now + ms
            while (true) {
                val t = tasks.filter { it.due <= end }.minByOrNull { it.due } ?: break
                tasks.remove(t); now = t.due; t.run()
            }
            now = end
        }
    }

    private val log = ArrayList<String>()
    private val timer = FakeTimer()
    private val owners = CoverOwners(timer, timeoutMs = 500, settleMs = 50)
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

    /**
     * Duo, 2026-12-24 RCs: two frames of the home grid on display 2 at PLAY. The game's window was shown (no frame yet) and the
     * launcher's dismissed in the same call. Now the launcher's stays underneath until the game's has drawn.
     */
    @Test fun launcherCoverStaysUntilTheGameCoverHasDrawn() {
        val (launcher, lc) = activity("launcher")
        val (game, gc) = activity("game")
        launcher.onStart(); launcher.onResume(); launcher.onFirstFrame()
        // Play: Android pauses the launcher, starts and resumes the game, then stops the launcher.
        launcher.onPause()
        game.onStart()
        assertTrue(gc.up); assertTrue("the game's window has no frame yet: the launcher still covers", lc.up)
        game.onResume()
        timer.advance(120)
        assertTrue(lc.up)
        game.onFirstFrame()
        assertTrue("the frame is submitted, not yet on the glass", lc.up)
        timer.advance(49); assertTrue(lc.up)
        timer.advance(1); assertFalse(lc.up); assertFalse(launcher.shown)
        assertTrue(gc.up)
        launcher.onStop()
        assertEquals(listOf("launcher shown", "game shown", "launcher dismissed", "launcher yielded"), log)
        assertEquals(0, timer.pending)
    }

    @Test fun theLaunchersOwnStopDuringTheHandoffDoesNotOpenAGap() {
        val (launcher, lc) = activity("launcher")
        val (game, gc) = activity("game")
        launcher.onStart(); launcher.onResume(); launcher.onFirstFrame()
        launcher.onPause(); game.onStart(); game.onResume()
        launcher.onStop() // before the game's first frame
        assertTrue("stopped, but the game's cover has not drawn", lc.up); assertTrue(gc.up)
        game.onFirstFrame(); timer.advance(50)
        assertFalse(lc.up); assertTrue(gc.up)
        launcher.onStart() // late: it has no cover to bring back without a show
        assertEquals(listOf("launcher shown", "game shown", "launcher dismissed", "launcher yielded", "launcher shown"), log)
    }

    @Test fun aCoverThatNeverDrawsLosesTheOutgoingOneAtTheTimeout() {
        val (launcher, lc) = activity("launcher")
        val (game, gc) = activity("game")
        launcher.onStart(); launcher.onResume(); launcher.onFirstFrame()
        launcher.onPause(); game.onStart(); game.onResume(); launcher.onStop()
        timer.advance(499); assertTrue(lc.up)
        timer.advance(1); assertFalse("never two covers for longer than the timeout", lc.up); assertTrue(gc.up)
        game.onFirstFrame(); timer.advance(1000) // a late frame changes nothing
        assertEquals(listOf("launcher shown", "game shown", "launcher dismissed", "launcher yielded"), log)
        assertEquals(0, timer.pending)
    }

    /** Single-screen game (no second display for it, or the system refused): it never claims, so the launcher's cover goes at its own onStop. */
    @Test fun aGameWithoutACoverLeavesTheLaunchersUntilTheLauncherStops() {
        val (launcher, lc) = activity("launcher")
        val (game, gc) = activity("game", available = false)
        launcher.onStart(); launcher.onResume(); launcher.onFirstFrame()
        launcher.onPause(); game.onStart(); game.onResume()
        assertTrue(lc.up); assertFalse(gc.up); assertEquals(0, timer.pending)
        launcher.onStop()
        assertFalse("no handoff is pending, so the stop takes it down at once", lc.up)
        timer.advance(1000)
        assertEquals(listOf("launcher shown", "launcher dismissed"), log)
    }

    @Test fun destroyDuringTheHandoffTakesTheOutgoingCoverDownAtOnce() {
        val (launcher, lc) = activity("launcher")
        val (game, gc) = activity("game")
        launcher.onStart(); launcher.onResume(); launcher.onFirstFrame()
        launcher.onPause(); game.onStart(); launcher.onStop()
        launcher.onFinish(destroyed = true)
        assertFalse("a window cannot outlive its activity", lc.up); assertTrue(gc.up)
        assertEquals(0, timer.pending)
        game.onFirstFrame(); timer.advance(1000)
        assertEquals(listOf("launcher shown", "game shown", "launcher dismissed"), log)
    }

    @Test fun anIncomingCoverThatGoesBeforeItDrewGivesTheCoverBack() {
        val (launcher, lc) = activity("launcher")
        val (game, gc) = activity("game")
        launcher.onStart(); launcher.onResume(); launcher.onFirstFrame()
        // The game starts, then finishes at once (bad data): the launcher is only paused and keeps its cover.
        launcher.onPause(); game.onStart()
        game.onFinish()
        assertFalse(gc.up); assertTrue(lc.up); assertEquals(0, timer.pending)
        launcher.onResume()
        assertEquals(listOf("launcher shown", "game shown", "game dismissed"), log)
        // The same, but the launcher had already stopped: nothing of ours stays up.
        launcher.onPause()
        val (game2, g2) = activity("game2")
        game2.onStart(); launcher.onStop(); assertTrue(lc.up)
        game2.onStop()
        assertFalse(g2.up); assertFalse(lc.up); assertFalse(launcher.shown)
    }

    @Test fun theLauncherComingBackBeforeTheGameDrewKeepsItsOwnCover() {
        val (launcher, lc) = activity("launcher")
        val (game, gc) = activity("game")
        launcher.onStart(); launcher.onResume(); launcher.onFirstFrame()
        launcher.onPause(); game.onStart(); game.onResume()
        game.onPause(); launcher.onResume() // back at once, the game's window still without a frame
        assertTrue(lc.up); assertFalse("the launcher's cover has pixels, so the game's goes at once", gc.up)
        assertEquals(0, timer.pending)
        game.onStop(); game.onFinish(destroyed = true)
        assertTrue(lc.up)
        assertEquals(listOf("launcher shown", "game shown", "game dismissed", "game yielded"), log)
    }

    @Test fun launcherToGameAndBackLeavesExactlyOneCoverAfterEachHandoff() {
        val (launcher, lc) = activity("launcher")
        val (game, gc) = activity("game")
        launcher.onStart(); launcher.onResume(); launcher.onFirstFrame()
        launcher.onPause(); game.onStart(); game.onResume(); game.onFirstFrame(); timer.advance(50); launcher.onStop()
        assertEquals(1, listOf(lc, gc).count { it.up })
        // Quit to launcher: the game finishes and pauses, the launcher restarts, the game stops and is destroyed.
        game.onPause()
        launcher.onStart(); launcher.onResume()
        assertTrue(lc.up); assertTrue("the game's cover waits for the launcher's first frame", gc.up)
        launcher.onFirstFrame(); timer.advance(50)
        assertTrue(lc.up); assertFalse(gc.up)
        game.onStop(); game.onFinish(destroyed = true)
        assertTrue("the outgoing activity's late stop must not take the launcher's cover down", lc.up)
        assertEquals(listOf("launcher shown", "game shown", "launcher dismissed", "launcher yielded", "launcher shown", "game dismissed", "game yielded"), log)
        assertEquals(0, timer.pending)
    }

    @Test fun reshowDrawsAgainBeforeItCanTakeACoverOver() {
        val (a, cover) = activity("game")
        a.onStart(); a.onResume(); a.onFirstFrame(); assertTrue(a.drawn)
        a.reshow(); assertFalse("a new window has no frame", a.drawn); assertTrue(cover.up)
        a.onFirstFrame(); assertTrue(a.drawn)
        a.onStop(); assertFalse(a.drawn); a.onFirstFrame(); assertFalse("a frame callback after the window went is ignored", a.drawn)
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
