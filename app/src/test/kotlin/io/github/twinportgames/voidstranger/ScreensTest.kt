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
}
