package io.github.twinportgames.voidstranger

import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocustToyTest {
    private val saved = ArrayList<Int>()
    private fun toy(best: Int = 0, seed: Long = 1) = LocustToy(Random(seed), best) { saved += it }
    private fun LocustToy.run(ms: Int) { var left = ms; while (left > 0) { val s = minOf(left, 33); update(s); left -= s } }
    private fun LocustToy.centre(i: Int = 0) = locusts.first { it.live }.let { (it.cx.toInt()) to (it.cy.toInt()) }

    @Test fun startsIdleWithFiveRestingLocustsAndTheTapThatStartsCatchesNothing() {
        val t = toy()
        assertEquals(LocustToy.Phase.IDLE, t.phase)
        assertEquals(5, t.locusts.size)
        val (x, y) = t.centre()
        assertEquals(LocustToy.Tap.STARTED, t.down(x, y))
        assertEquals(LocustToy.Phase.ROUND, t.phase)
        assertEquals(0, t.count)
        assertEquals(5, t.locusts.count { it.live })
    }

    @Test fun idleLocustsStayStill() {
        val t = toy(); val xs = t.locusts.map { it.x }
        t.run(5000)
        assertEquals(xs, t.locusts.map { it.x })
    }

    @Test fun aTapOnALocustCatchesItAndCountsOne() {
        val t = toy(); t.down(0, 0)
        val (x, y) = t.centre()
        assertEquals(LocustToy.Tap.CAUGHT, t.down(x, y))
        assertEquals(1, t.count)
        assertEquals(4, t.locusts.count { it.live })
    }

    @Test fun aTapWithinTwelvePixelsCatchesAndBeyondDoesNot() {
        val t = toy(); t.down(0, 0)
        val l = t.locusts.first()
        assertEquals(LocustToy.Tap.CAUGHT, t.down((l.cx + 11).toInt(), l.cy.toInt()))
        val m = t.locusts.first { it.live }
        assertEquals(LocustToy.Tap.MISSED, t.down((m.cx + 20).toInt(), m.cy.toInt()))
        assertEquals(1, t.count)
    }

    @Test fun aNearMissMakesTheNearestLocustHopAwayOnce() {
        val t = toy(); t.down(0, 0)
        val l = t.locusts.first { it.live }
        val x0 = l.x
        assertEquals(LocustToy.Tap.MISSED, t.down((l.cx + 20).toInt(), l.cy.toInt()))
        assertEquals(LocustToy.Mode.MOVE, l.mode)
        t.run(1000)
        assertTrue(l.x != x0)
    }

    @Test fun aSwipeCatchesEveryLocustItPassesThrough() {
        val t = toy(); t.down(0, 0)
        t.up()
        t.down(0, 154); // starts in the floor row, far from any locust? (first rest x is 24)
        val n = t.move(255, 154)
        assertTrue("swipe along the rest row catches at least four: $n", n >= 4)
        assertEquals(n, t.count)
    }

    @Test fun aCaughtLocustFlashesThenShrinksThenIsGone() {
        val t = toy(); t.down(0, 0)
        val (x, y) = t.centre(); t.down(x, y)
        val c = t.locusts.first { !it.live }
        assertEquals(LocustToy.Mode.FLASH, c.mode)
        t.run(LocustToy.FLASH_MS + 10)
        assertEquals(LocustToy.Mode.SHRINK, c.mode)
        t.run(LocustToy.SHRINK_MS + 10)
        assertFalse(t.locusts.contains(c))
    }

    @Test fun neverMoreThanFiveLiveLocustsAndNewOnesHopInAboutEveryTwoSeconds() {
        val t = toy(); t.down(0, 0)
        for (i in 1..40) { t.update(33); assertTrue(t.locusts.count { it.live } <= 5) }
        // catch two, then wait: replacements arrive
        repeat(2) { val (x, y) = t.centre(); t.down(x, y) }
        assertEquals(3, t.locusts.count { it.live })
        t.run(2100)
        assertEquals(4, t.locusts.count { it.live })
        t.run(2100)
        assertEquals(5, t.locusts.count { it.live })
        t.run(6000)
        assertTrue(t.locusts.count { it.live } <= 5)
    }

    @Test fun theRoundLastsThirtySecondsAndShowsTheResult() {
        val t = toy(best = 10); t.down(0, 0)
        assertEquals(30, t.secondsLeft)
        t.run(29_900); assertEquals(LocustToy.Phase.ROUND, t.phase)
        assertEquals(1, t.secondsLeft)
        t.run(200)
        assertEquals(LocustToy.Phase.END, t.phase)
        assertEquals(0, t.count)
        assertFalse(t.newBest)
        assertEquals(10, t.best)
        assertTrue(saved.isEmpty())
    }

    @Test fun beatingTheBestSavesItAndFlagsNewBest() {
        val t = toy(best = 2); t.down(0, 0)
        repeat(3) { val (x, y) = t.centre(); t.down(x, y) }
        t.run(30_100)
        assertEquals(LocustToy.Phase.END, t.phase)
        assertTrue(t.newBest); assertEquals(3, t.best); assertEquals(listOf(3), saved)
    }

    @Test fun equalToTheBestIsNotANewBest() {
        val t = toy(best = 2); t.down(0, 0)
        repeat(2) { val (x, y) = t.centre(); t.down(x, y) }
        t.run(30_100)
        assertFalse(t.newBest); assertTrue(saved.isEmpty())
    }

    @Test fun thePlayAgainTapIsIgnoredForABrieftimeThenStartsANewRound() {
        val t = toy(); t.down(0, 0); t.run(30_100)
        assertEquals(LocustToy.Tap.NONE, t.down(100, 100))
        assertEquals(LocustToy.Phase.END, t.phase)
        t.run(LocustToy.RESTART_GUARD_MS + 50)
        assertEquals(LocustToy.Tap.STARTED, t.down(100, 100))
        assertEquals(LocustToy.Phase.ROUND, t.phase)
        assertEquals(0, t.count); assertEquals(30, t.secondsLeft)
        assertEquals(5, t.locusts.size)
    }

    @Test fun locustsSettleOnTheFloorAtTheEnd() {
        val t = toy(); t.down(0, 0); t.run(15_000); t.run(15_100)
        t.run(500)
        for (l in t.locusts) assertEquals(LocustToy.REST_Y, l.y, 0.01f)
    }

    @Test fun abortEndsARoundWithNoResultAndKeepsTheBest() {
        val t = toy(best = 5); t.down(0, 0)
        repeat(3) { val (x, y) = t.centre(); t.down(x, y) }
        t.abort()
        assertEquals(LocustToy.Phase.IDLE, t.phase)
        assertEquals(0, t.count); assertEquals(5, t.best); assertFalse(t.newBest); assertTrue(saved.isEmpty())
        assertEquals(5, t.locusts.count { it.live })
        // and a round that has ended is also cleared back to idle
        t.down(0, 0); t.run(30_100); t.abort()
        assertEquals(LocustToy.Phase.IDLE, t.phase)
    }

    @Test fun updateIsClampedSoALongPauseCannotEndTheRoundInOneStep() {
        val t = toy(); t.down(0, 0)
        t.update(60_000)
        assertEquals(LocustToy.Phase.ROUND, t.phase)
    }

    @Test fun segmentDistance() {
        assertEquals(0f, LocustToy.segDist(5f, 0f, 0f, 0f, 10f, 0f), 0.01f)
        assertEquals(5f, LocustToy.segDist(5f, 5f, 0f, 0f, 10f, 0f), 0.01f)
        assertEquals(5f, LocustToy.segDist(-5f, 0f, 0f, 0f, 10f, 0f), 0.01f)
    }
}
