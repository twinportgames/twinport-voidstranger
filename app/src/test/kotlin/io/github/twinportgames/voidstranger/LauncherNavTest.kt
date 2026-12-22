package io.github.twinportgames.voidstranger

import io.github.twinportgames.core.Hit
import io.github.twinportgames.core.NativeImage
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Spatial D-pad navigation (ADR 0014 amendment) and the logo fallback (ADR 0017 amendment). */
class LauncherNavTest {
    private fun rect(x: Int, y: Int) = Hit(x, y, 100, 14, "")
    /** Two columns of three and two, to prove the spatial rule for a future layout. */
    private val grid = listOf(rect(0, 0), rect(0, 20), rect(0, 40), rect(120, 0), rect(120, 25))

    @Test fun everyScreenOfThisPortIsOneColumnSoSidewaysStaysPut() {
        for (n in 1..7) for (hits in listOf(Screens.menuHits(n), Screens.buttonHits(n))) for (i in 0 until n) {
            assertEquals(i, LauncherNav.neighbour(hits, i, Nav.LEFT)); assertEquals(i, LauncherNav.neighbour(hits, i, Nav.RIGHT))
            assertEquals((i + 1) % n, LauncherNav.neighbour(hits, i, Nav.DOWN)); assertEquals((i + n - 1) % n, LauncherNav.neighbour(hits, i, Nav.UP))
        }
    }

    @Test fun upAndDownStayInTheColumnAndWrap() {
        assertEquals(listOf(1, 2, 0), (0..2).map { LauncherNav.neighbour(grid, it, Nav.DOWN) })
        assertEquals(listOf(2, 0, 1), (0..2).map { LauncherNav.neighbour(grid, it, Nav.UP) })
        assertEquals(listOf(4, 3), (3..4).map { LauncherNav.neighbour(grid, it, Nav.DOWN) })
    }

    @Test fun leftAndRightMoveBetweenColumnsToTheNearestHeightAndStopAtTheEdge() {
        assertEquals(3, LauncherNav.neighbour(grid, 0, Nav.RIGHT))
        assertEquals(4, LauncherNav.neighbour(grid, 1, Nav.RIGHT))
        assertEquals(4, LauncherNav.neighbour(grid, 2, Nav.RIGHT))
        assertEquals(0, LauncherNav.neighbour(grid, 3, Nav.LEFT))
        assertEquals(1, LauncherNav.neighbour(grid, 4, Nav.LEFT))
        assertEquals(0, LauncherNav.neighbour(grid, 0, Nav.LEFT))
        assertEquals(4, LauncherNav.neighbour(grid, 4, Nav.RIGHT))
    }

    @Test fun everyItemIsReachableFromTheFirst() {
        val seen = hashSetOf(0); val queue = ArrayDeque(listOf(0))
        while (queue.isNotEmpty()) { val i = queue.removeFirst(); for (d in Nav.values()) { val n = LauncherNav.neighbour(grid, i, d); if (seen.add(n)) queue.add(n) } }
        assertEquals(grid.indices.toSet(), seen)
    }

    @Test fun emptyAndOutOfRangeSelectionsAreSafe() {
        assertEquals(0, LauncherNav.neighbour(emptyList(), 0, Nav.DOWN))
        assertEquals(0, LauncherNav.neighbour(grid, 9, Nav.DOWN))
    }

    private val logo = NativeImage(2, 2, IntArray(4))

    @Test fun logoOnlyAfterImport() {
        assertNull(Look.logoFor(false, logo))
        assertSame(logo, Look.logoFor(true, logo))
        assertNull(Look.logoFor(true, null))
        assertNull(Look.logoFor(false, null))
    }

    /** Local fixture: skipped unless the user's own Void Stranger folder is on this machine. Reads only the sprite's name and size. */
    @Test fun logoSpriteNameIsInTheUsersDataWin() {
        val dir = System.getenv("TWINPORT_VS_DIR") ?: "../../recomp-building/game-files/void-stranger"
        val f = File(dir, "data.win")
        assumeTrue(f.isFile)
        assertTrue(String(f.readBytes(), Charsets.ISO_8859_1).contains(Look.LOGO_SPRITE))
    }
}
