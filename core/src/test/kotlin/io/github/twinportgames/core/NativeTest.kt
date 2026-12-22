package io.github.twinportgames.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeTest {
    @Test fun scaleIsWholeAndCentred() {
        val g = NativeScale.fit(224, 144, 1920, 1080)
        assertEquals(7, g[0]); assertEquals((1920 - 224 * 7) / 2, g[1]); assertEquals((1080 - 144 * 7) / 2, g[2])
        assertEquals(5, NativeScale.fit(256, 192, 1280, 960)[0])
        assertEquals(1, NativeScale.fit(256, 192, 100, 100)[0]) // never below one
    }

    @Test fun nothingIsDrawnBeforeTheViewHasASize() {
        assertTrue(!NativeScale.sized(0, 0)); assertTrue(!NativeScale.sized(1280, 0)); assertTrue(!NativeScale.sized(0, 960))
        assertTrue(NativeScale.sized(1280, 960))
    }

    @Test fun shadesRecolourTheFourGreyLevels() {
        val s = Shades(0xFF101010.toInt(), 0xFF202020.toInt(), 0xFF303030.toInt(), 0xFF404040.toInt())
        assertEquals(0xFF101010.toInt(), s.map(0xFF000000.toInt()))
        assertEquals(0xFF202020.toInt(), s.map(0xFF808080.toInt()))
        assertEquals(0xFF303030.toInt(), s.map(0xFFC0C0C0.toInt()))
        assertEquals(0xFF404040.toInt(), s.map(0xFFFFFFFF.toInt()))
        assertEquals(0, s.map(0x00FFFFFF))
    }

    @Test fun paletteNeedsAllTwelveNumbers() {
        assertEquals(null, Shades.fromPalette(DoubleArray(12) { Double.NaN }))
        val s = Shades.fromPalette(DoubleArray(12) { if (it < 3) 0.0 else 1.0 })!!
        assertEquals(0xFF000000.toInt(), s.bg); assertEquals(0xFFFFFFFF.toInt(), s.ink)
    }

    @Test fun packedShadesRoundTrip() {
        val a = Shades(0xFF140000.toInt(), 0xFFC20D0D.toInt(), 0xFFF87B57.toInt(), 0xFFFFF9F4.toInt())
        val b = Shades.unpack(a.pack())!!
        for (k in 0..3) assertEquals(a[k], b[k])
        assertEquals(null, Shades.unpack(null)); assertEquals(null, Shades.unpack("1,2")); assertEquals(null, Shades.unpack("x,y,z,w"))
    }

    @Test fun lineDrawsBothEndsWithTheBrush() {
        val b = NativeBitmap(20, 10)
        b.line(2, 2, 12, 6, 1, 0xFFFFFFFF.toInt())
        assertEquals(0xFFFFFFFF.toInt(), b.pixels[2 * 20 + 2]); assertEquals(0xFFFFFFFF.toInt(), b.pixels[6 * 20 + 12])
        val c = NativeBitmap(20, 10); c.line(5, 5, 5, 5, 3, 1)
        assertEquals(9, c.pixels.count { it == 1 })
    }

    @Test fun hostImageDecodes() {
        val bytes = byteArrayOf(2, 0, 0, 0, 1, 0, 0, 0, 1, 2, 3, 4, 5, 6, 7, 8.toByte())
        val img = NativeImage.fromHostRgba(bytes)!!
        assertEquals(2, img.w); assertEquals(1, img.h)
        assertEquals(0x04010203, img.pixels[0]); assertEquals(0x08050607, img.pixels[1])
        assertEquals(null, NativeImage.fromHostRgba(byteArrayOf(1, 0, 0, 0, 1, 0, 0, 0)))
    }

    @Test fun voidFontIsComplete() {
        for (c in "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789.,:-_+/!?'()%<> ") assertTrue("missing $c", VoidFont.has(c))
        for ((c, rows) in VoidFont.bodies) {
            assertEquals("rows of $c", 8, rows.size)
            assertTrue("width of $c", rows.all { it.length == rows[0].length })
            assertTrue("blank $c", rows.any { '#' in it })
        }
        assertEquals(VoidFont.width("AB"), VoidFont.width("ab"))
    }

    @Test fun voidFontDrawsInsideItsBox() {
        val b = NativeBitmap(100, 12)
        val end = VoidFont.draw(b, 0, 0, "VOID STRANGER", 1)
        assertEquals(end - 1, VoidFont.width("VOID STRANGER") + 0)
        assertTrue(b.pixels.any { it == 1 })
    }

    @Test fun wrapKeepsLinesWithinWidth() {
        val lines = VoidFont.wrap("COPY YOUR OWN VOID STRANGER FOLDER TO THIS DEVICE", 100)
        assertTrue(lines.size > 1); assertTrue(lines.all { VoidFont.width(it) <= 100 })
    }
}

class PageRenderTest {
    @Test fun nativePageUsesTheWholePageAndOldPagesKeepFourThirds() {
        val n = NotebookPage("a", null, 0).also { it.native = true }
        val o = NotebookPage("b", null, 0)
        assertEquals(listOf(0, 0, 224, 128), PageRender.box(n).toList())
        val b = PageRender.box(o)
        assertEquals(128, b[3]); assertEquals(Math.round(128 * 4 / 3f), b[2]); assertEquals((224 - b[2]) / 2, b[0])
    }

    @Test fun pointsRoundTrip() {
        val p = NotebookPage("a", null, 0).also { it.native = true }
        val q = PageRender.toPage(p, 0.5f, 1f)
        assertEquals(128 - 1, q[1])
        val n = PageRender.toNorm(p, q[0], q[1])
        assertEquals(0.5f, n[0], 0.01f); assertEquals(1f, n[1], 0.001f)
    }

    @Test fun strokesDrawAndErasersClear() {
        val p = NotebookPage("a", null, 0).also { it.native = true }
        val ink = 0xFFFFFFFF.toInt()
        p.addStroke(Stroke(ink, 2, false, listOf(0.1f, 0.5f, 0.9f, 0.5f)))
        val s = Shades.MONO
        var bm = PageRender.render(p, null, null, VoidFont, s)
        assertTrue(bm.pixels.count { it == ink } > 100)
        p.addStroke(Stroke(ink, 7, true, listOf(0.1f, 0.5f, 0.9f, 0.5f)))
        bm = PageRender.render(p, null, null, VoidFont, s)
        assertEquals(0, bm.pixels.count { it == ink })
    }

    @Test fun nativeFlagSurvivesJson() {
        val nb = Notebook(); nb.addPage("B008").native = true; nb.addPage(null)
        val back = Notebook.fromJson(nb.toJson().toString())
        assertTrue(back.pages[0].native); assertTrue(!back.pages[1].native)
    }
}
