package io.github.twinportgames.voidstranger

import io.github.twinportgames.core.NativeBitmap
import io.github.twinportgames.core.Shades
import io.github.twinportgames.core.VoidFont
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
}
