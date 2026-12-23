package io.github.twinportgames.voidstranger

import io.github.twinportgames.core.NativeBitmap
import io.github.twinportgames.core.NativeFont
import io.github.twinportgames.core.NativeImage
import io.github.twinportgames.core.Shades
import io.github.twinportgames.core.VoidFont
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every row the launcher draws is where its touch rectangle says: the centre of its drawn text maps to its own entry, on every page and both looks. */
class LauncherHitsTest {
    /** Like the game's font on the device: wide enough that the SETTINGS labels push the menu's right edge past its column. */
    private val wide = object : NativeFont {
        override val lineHeight = 12
        override fun width(s: String) = s.length * 8
        override fun draw(dst: NativeBitmap, x: Int, y: Int, s: String, color: Int): Int { VoidFont.draw(dst, x, y, s, color); return x + width(s) }
    }
    private val title = NativeImage(108, 24, IntArray(108 * 24) { 0xFFFFFFFF.toInt() })

    private val pages = mapOf(
        "main" to listOf("PLAY", "IMPORT", "VERIFY FILES", "EXPORT SAVES", "IMPORT SAVES", "SETTINGS", "LICENSES"),
        "import" to listOf("IMPORT FOLDER", "IMPORT ZIP", "BACK"),
        "settings" to listOf("FPS COUNTER: OFF", "REMOVE GAME DATA", "BACK"),
        "settings confirm" to listOf("FPS COUNTER: ON", "TAP AGAIN: DELETE", "BACK"),
        "first run" to listOf("IMPORT FOLDER", "IMPORT ZIP", "IMPORT SAVES", "LICENSES"),
        "damaged" to listOf("IMPORT FOLDER", "IMPORT ZIP", "REMOVE GAME DATA", "LICENSES"),
        "warn" to listOf("CONTINUE", "CANCEL"),
        "pause" to listOf("CONTINUE", "OPTIONS", "QUIT"),
    )

    @Test fun everyDrawnRowCentreHitsItsOwnEntryOnEveryPage() {
        val looks = listOf(
            "original font, no art" to Look(VoidFont, Shades.MONO, null),
            "game-like font, with logo" to Look(wide, Shades.MONO, Look.Art(null, null, title, null, null)),
            "original font, with logo" to Look(VoidFont, Shades.MONO, Look.Art(null, null, title, null, null)),
        )
        for ((lookName, look) in looks) for ((page, labels) in pages) {
            val items = labels.map { Item(it) }
            val hits = Screens.hits(look, items)
            assertEquals("$lookName / $page", items.size, hits.size)
            val centres = rowCentres(look, items)
            for (i in items.indices) {
                val (cx, cy) = centres[i]
                assertEquals("$lookName / $page / ${labels[i]} at $cx,$cy", i, hits.filter { it.contains(cx, cy) }.map { it.id.toInt() }.singleOrNull())
            }
        }
    }

    @Test fun theWholeDrawnLabelIsTouchable() {
        val look = Look(wide, Shades.MONO, Look.Art(null, null, title, null, null))
        val items = pages.getValue("settings").map { Item(it) }
        val edge = Screens.menuRightEdge(wide, items)
        assertTrue("the labels must push the edge past the column for this test to mean anything", edge > 112)
        val hits = Screens.hits(look, items)
        val l = Screens.menuLayout(items.size, wide.lineHeight, title)
        items.forEachIndexed { i, it ->
            val y = l.rowTop + i * l.rowH + wide.lineHeight / 2
            for (x in intArrayOf(edge - wide.width(it.label), edge - 1)) assertEquals("${it.label} at $x", i, hits.single { h -> h.contains(x, y) }.id.toInt())
        }
    }

    @Test fun dPadAndTouchReadTheSameRects() {
        val look = Look(wide, Shades.MONO, Look.Art(null, null, title, null, null))
        val n = pages.getValue("settings").size
        val hits = Screens.hits(look, pages.getValue("settings").map { Item(it) })
        for (i in 0 until n) {
            assertEquals((i + 1) % n, LauncherNav.neighbour(hits, i, Nav.DOWN))
            assertEquals((i + n - 1) % n, LauncherNav.neighbour(hits, i, Nav.UP))
        }
    }

    /** The middle of each row's drawn text: the row's top y plus half a line, the middle of the text between the left end and the edge. */
    private fun rowCentres(look: Look, items: List<Item>): List<Pair<Int, Int>> {
        if (look.art == null) return Screens.buttonHits(items.size).map { it.x + it.w / 2 to it.y + it.h / 2 } // the buttons are drawn from these same constants
        val l = Screens.menuLayout(items.size, look.font.lineHeight, look.art.title)
        val edge = Screens.menuRightEdge(look.font, items)
        return items.mapIndexed { i, it -> (edge - look.font.width(it.label) / 2) to (l.rowTop + i * l.rowH + look.font.lineHeight / 2) }
    }

    @Test fun everyStatusFirstLineFitsTheMainScreen() {
        val worst = listOf(
            LauncherStatus.READING, LauncherStatus.IMPORT_CANCELLED, LauncherStatus.REMOVED, LauncherStatus.PROBLEMS, LauncherStatus.IMPORT_FAILED,
            LauncherStatus.copying("AUDIOGROUP2.DAT", 5, 5, 9999, 9999), LauncherStatus.checking("VOIDSTRANGER_DATA.CSV"),
            LauncherStatus.verified(5), LauncherStatus.verified(12), LauncherStatus.importDone(5, true), LauncherStatus.importDone(5, false),
            LauncherStatus.exported(99), LauncherStatus.imported(99), Screens.VERSION_TAG,
        )
        // VoidFont is the font these tests can measure; the game's own font, which the device shows, measures the same (196 vs 197 px on one line), hence the slack.
        val font = VoidFont
        for (text in worst) {
            val first = text.lineSequence().first()
            assertTrue("\"$first\" is ${font.width(first)} px", font.width(first) <= Screens.STATUS_W - 4)
            assertEquals(first, Screens.fitStatus(font, first))
        }
    }

    @Test fun fitStatusCutsATooLongLineToTheWidthAndNeverOverflows() {
        val cut = Screens.fitStatus(VoidFont, "A LINE THAT IS FAR TOO LONG TO FIT ON THE STATUS ROW OF THE MAIN SCREEN, EVER")
        assertTrue(cut.endsWith(".") && VoidFont.width(cut) <= Screens.STATUS_W)
    }
}
