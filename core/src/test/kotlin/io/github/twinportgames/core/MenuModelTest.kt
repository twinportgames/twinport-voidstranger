package io.github.twinportgames.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuModelTest {
    @Test fun movesWrapAround() {
        val m = MenuModel(4)
        assertEquals(0, m.selected)
        m.move(-1); assertEquals(3, m.selected)
        m.move(1); assertEquals(0, m.selected)
        m.move(5); assertEquals(1, m.selected)
        m.reset(); assertEquals(0, m.selected)
    }

    @Test fun selectClampsAndEmptyMenuIsSafe() {
        val m = MenuModel(3)
        m.select(9); assertEquals(2, m.selected)
        m.select(-4); assertEquals(0, m.selected)
        val empty = MenuModel(0)
        empty.move(1); assertEquals(0, empty.selected)
    }
}

class PixelFontTest {
    @Test fun everyGlyphIsFiveByseven() {
        for (c in "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789 :.,-_/!?<>()+%='[]#*") {
            val g = PixelFont.glyph(c)
            assertEquals("rows of '$c'", PixelFont.H, g.size)
            g.forEach { assertEquals("width of '$c'", PixelFont.W, it.length) }
        }
    }

    @Test fun lowerCaseUsesUpperCaseAndMeasureScales() {
        assertEquals(PixelFont.glyph('A'), PixelFont.glyph('a'))
        assertEquals(0, PixelFont.measure("", 3))
        assertEquals((2 * PixelFont.ADVANCE - 1) * 3, PixelFont.measure("AB", 3))
        assertTrue(PixelFont.glyph('☃').all { it == "#####" })
    }
}

class PaletteTest {
    @Test fun usesDarkestAsBackgroundAndLightestAsInk() {
        val p = doubleArrayOf(0.0, 0.0, 0.0, 0.2, 0.2, 0.2, 0.5, 0.5, 0.5, 1.0, 0.5, 0.0)
        val s = PixelStyle.fromPalette(p, 2f)!!
        assertEquals(0xFF000000.toInt(), s.bg)
        assertEquals(0xFFFF8000.toInt(), s.fg)
    }

    @Test fun incompleteOrMissingPaletteGivesNull() {
        assertTrue(PixelStyle.fromPalette(DoubleArray(12) { Double.NaN }, 2f) == null)
        assertTrue(PixelStyle.fromPalette(DoubleArray(3), 2f) == null)
    }
}
