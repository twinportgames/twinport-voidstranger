package io.github.twinportgames.voidstranger

import io.github.twinportgames.core.NativeBitmap
import io.github.twinportgames.core.Shades
import io.github.twinportgames.core.VoidFont
import io.github.twinportgames.core.NativeImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The pre-import screens use only original pixels, so they can be drawn on the JVM. Set TWINPORT_PREVIEW_DIR to also write PPMs for a look. */
class ScreensTest {
    private val look = Look(VoidFont, Shades.MONO, null)

    private fun png(bm: NativeBitmap, k: Int, name: String) {
        val dir = System.getenv("TWINPORT_PREVIEW_DIR") ?: return
        File(dir).mkdirs()
        val out = java.io.ByteArrayOutputStream()
        out.write("P6\n${bm.w * k} ${bm.h * k}\n255\n".toByteArray())
        for (y in 0 until bm.h * k) for (x in 0 until bm.w * k) { val p = bm.pixels[(y / k) * bm.w + x / k]; out.write(p shr 16); out.write(p shr 8); out.write(p) }
        File(dir, name.replace(".png", ".ppm")).writeBytes(out.toByteArray())
    }

    @Test fun preImportMainScreenDraws() {
        val bm = NativeBitmap(Screens.MAIN_W, Screens.MAIN_H)
        val items = listOf("IMPORT FOLDER", "IMPORT ZIP", "IMPORT SAVES", "LICENSES").map { Item(it) }
        Screens.buttons(bm, look, "VOID STRANGER", "TWINPORT 0.1 - FIRST RUN", items, 0, "COPY YOUR OWN VOID STRANGER FOLDER TO THIS DEVICE, THEN PICK IT.", null)
        assertTrue(bm.pixels.count { it == Shades.MONO.ink } > 500)
        for (h in Screens.buttonHits(4)) assertTrue(look.font.width(items[h.id.toInt()].label) + 12 <= h.w)
        png(bm, 5, "preimport_main.png")
    }

    @Test fun preImportCompanionTextFits() {
        val bm = NativeBitmap(Screens.COMP_W, Screens.COMP_H)
        Screens.importCompanion(bm, look, null)
        assertTrue(bm.pixels.count { it == Shades.MONO.mid } > 300)
        png(bm, 4, "preimport_companion.png")
    }

    @Test fun menuEntriesStayInsideTheCanvasWithMargin() {
        val labels = listOf("PLAY", "IMPORT", "VERIFY FILES", "EXPORT SAVES", "IMPORT SAVES", "SETTINGS", "LICENSES", "IMPORT FOLDER", "IMPORT ZIP",
            "FPS COUNTER: OFF", "STEPS COUNTER: OFF", "REMOVE GAME DATA", "TAP AGAIN: DELETE", "BACK", "CONTINUE", "CANCEL")
        val items = labels.map { Item(it) }
        // all at once (the widest sets the edge) and each page-sized list alone
        for (list in listOf(items) + items.map { listOf(it) }) {
            val bm = NativeBitmap(Screens.MAIN_W, Screens.MAIN_H)
            Screens.menu(bm, look, list, 0, null)
            val edge = Screens.menuRightEdge(look.font, list)
            for (it in list) assertTrue(it.label, edge - look.font.width(it.label) >= Screens.MENU_MARGIN)
            // nothing is drawn in the margin columns of the menu rows (the status line sits lower)
            for (y in 0 until 128) for (x in 0 until Screens.MENU_MARGIN) assertTrue("$x,$y", bm.pixels[y * bm.w + x] == Shades.MONO.bg)
        }
    }

    @Test fun plusIsASymmetricCross() {
        val bm = NativeBitmap(21, 21)
        Screens.plus(bm, 10, 10, 1)
        for (y in 0 until 21) for (x in 0 until 21) {
            assertTrue("mirror x $x,$y", bm.pixels[y * 21 + x] == bm.pixels[y * 21 + (20 - x)])
            assertTrue("mirror y $x,$y", bm.pixels[y * 21 + x] == bm.pixels[(20 - y) * 21 + x])
            assertTrue("diagonal $x,$y", bm.pixels[y * 21 + x] == bm.pixels[x * 21 + y])
        }
        assertTrue(bm.pixels.count { it == 1 } == 8 * 3 * 2 + 9)
    }

    // ---- the real logo on the seven-item main page ----

    private val lineH = 12
    private fun logoImage() = NativeImage(108, 24, IntArray(108 * 24) { 0xFFFFFFFF.toInt() })

    @Test fun logoScaleIsOneForTheMainPage() {
        assertEquals(1, Screens.logoScale(108, 24, 7, lineH))
        for (n in 6..7) assertEquals(1, Screens.logoScale(108, 24, n, lineH))
    }

    @Test fun logoScaleIsTheLargestWholeNumberThatFits() {
        // a small logo in a short list grows until the column or the height stops it
        assertEquals(3, Screens.logoScale(36, 8, 3, lineH))
        assertEquals(0, Screens.logoScale(200, 24, 7, lineH)) // wider than the column
        assertEquals(0, Screens.logoScale(108, 24, 20, lineH)) // no room above that many rows
        assertEquals(0, Screens.logoScale(0, 0, 7, lineH))
    }

    @Test fun mainPageWithLogoKeepsRowsApartAndOffTheDiamond() {
        val l = Screens.menuLayout(7, lineH, logoImage())
        assertEquals(1, l.logoScale)
        assertTrue(l.rowH >= lineH + 1)
        val ly = l.logoY!!
        assertTrue("logo bottom ${ly + 24} above first row ${l.rowTop}", ly + 24 <= l.rowTop)
        assertTrue(l.rowTop + 6 * l.rowH + lineH <= 134) // above the page diamond
        val hits = Screens.menuHits(7, lineH, logoImage())
        for (i in 1 until 7) assertTrue(hits[i - 1].y + hits[i - 1].h <= hits[i].y)
        assertTrue(hits[0].y >= ly + 24 - 2 && hits[6].y + hits[6].h <= Screens.MAIN_H)
    }

    @Test fun shortListsAndMissingLogoKeepTheOriginalLayout() {
        val plain = Screens.menuLayout(7, lineH, null)
        assertEquals(Screens.ROW_H, plain.rowH); assertEquals(null, plain.logoY)
        assertEquals(null, Screens.menuLayout(5, lineH, logoImage()).logoY)
    }

    @Test fun scaledLogoIsNearestNeighbour() {
        val img = NativeImage(2, 1, intArrayOf(0xFF000001.toInt(), 0xFF000002.toInt()))
        val big = Screens.scaled(img, 3)
        assertEquals(6, big.w); assertEquals(3, big.h)
        for (y in 0 until 3) for (x in 0 until 6) assertEquals(img.pixels[x / 3], big.pixels[y * 6 + x])
        assertTrue(Screens.scaled(img, 1) === img)
    }

    @Test fun mainPageDrawsLogoAboveTheRowsWithoutTouchingThem() {
        val art = Look.Art(null, null, logoImage(), null, null)
        val withLogo = Look(VoidFont, Shades.MONO, art)
        val items = listOf("PLAY", "IMPORT", "VERIFY FILES", "EXPORT SAVES", "IMPORT SAVES", "SETTINGS", "LICENSES").map { Item(it) }
        val bm = NativeBitmap(Screens.MAIN_W, Screens.MAIN_H)
        Screens.menu(bm, withLogo, items, 0, null)
        val l = Screens.menuLayout(7, VoidFont.lineHeight, art.title)
        val edge = Screens.menuRightEdge(VoidFont, items)
        val x0 = maxOf(Screens.MENU_MARGIN, edge - 108)
        val ly = l.logoY!!
        // every logo pixel is painted (the white sprite goes through the shades); between the logo and the first row's text nothing is drawn
        val logoPixels = (ly until ly + 24).sumOf { y -> (x0 until x0 + 108).count { x -> bm.pixels[y * bm.w + x] != Shades.MONO.bg } }
        assertEquals(108 * 24, logoPixels)
        assertTrue((0 until l.rowTop).all { y -> y < ly + 24 || (0 until 112).all { x -> bm.pixels[y * bm.w + x] == Shades.MONO.bg } })
    }
}
