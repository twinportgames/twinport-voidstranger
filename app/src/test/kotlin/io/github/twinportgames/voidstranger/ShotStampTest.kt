package io.github.twinportgames.voidstranger

import io.github.twinportgames.core.NativeImage
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** The floor label on a SHOT is cut out of the game's own HUD row: it shows what the game shows, masked floors included (ADR 0012). */
class ShotStampTest {
    private val bar = 0xFFFFFFFF.toInt(); private val ink = 0xFF000000.toInt()

    /** A 224 x 16 HUD row: a left group ("HP07"), an optional middle group (locusts) and a right group (the floor) of [floorW] columns. */
    private fun hudRow(floorW: Int, middle: Boolean = true, mark: Int = ink): NativeImage {
        val px = IntArray(224 * 16) { bar }
        fun cols(x0: Int, w: Int, c: Int) { for (x in x0 until x0 + w) if ((x - x0) % 8 < 6) for (y in 4 until 12) px[y * 224 + x] = c } // 6 px glyphs, 2 px gaps
        cols(16, 30, ink)
        if (middle) cols(150, 14, ink)
        if (floorW > 0) cols(222 - floorW, floorW, mark)
        return NativeImage(224, 16, px)
    }

    @Test fun theLabelIsTheRightmostGroupOfTheHudRowPixelForPixel() {
        val row = hudRow(30)
        val label = ShotStamp.floorLabel(row)!!
        assertEquals(16, label.h)
        assertEquals(30 + 2 * ShotStamp.PAD, label.w)
        for (y in 0 until 16) for (x in 0 until 30) assertEquals("$x,$y", row[192 + x, y], label[ShotStamp.PAD + x, y])
        assertEquals(bar, label[0, 8])
    }

    @Test fun aMaskedFloorIsCopiedAsTheGameDrawsIt() {
        val masked = hudRow(30, mark = 0xFF808080.toInt())
        val label = ShotStamp.floorLabel(masked)!!
        assertEquals(0xFF808080.toInt(), label[ShotStamp.PAD, 4])
    }

    @Test fun noLabelWhenTheHudRowShowsNothingOrIsNotAFlatBar() {
        assertNull(ShotStamp.floorLabel(NativeImage(224, 16, IntArray(224 * 16) { bar })))
        assertNull("a picture, not a bar: nothing is guessed", ShotStamp.floorLabel(NativeImage(224, 16, IntArray(224 * 16) { if (it % 3 == 0) bar else ink + it % 7 })))
    }

    @Test fun theLocustCountNextToTheFloorIsNotPartOfTheLabel() {
        val label = ShotStamp.floorLabel(hudRow(30))!!
        assertEquals(30 + 2 * ShotStamp.PAD, label.w)
    }

    @Test fun theStampSitsInTheBottomRightCornerAndTheRestOfTheShotIsUntouched() {
        val shot = NativeImage(224, 128, IntArray(224 * 128) { 0xFF102030.toInt() })
        val label = ShotStamp.floorLabel(hudRow(30))!!
        val out = ShotStamp.stamp(shot, label)
        assertEquals(224, out.w); assertEquals(128, out.h)
        for (y in 0 until label.h) for (x in 0 until label.w) assertEquals(label[x, y], out[224 - label.w + x, 128 - label.h + y])
        assertEquals(0xFF102030.toInt(), out[0, 0]); assertEquals(0xFF102030.toInt(), out[224 - label.w - 1, 127]); assertEquals(0xFF102030.toInt(), out[223, 128 - label.h - 1])
        assertArrayEquals("no label: the shot as it is", shot.pixels, ShotStamp.stamp(shot, null).pixels)
    }

    @Test fun aFullPictureSplitsIntoThePlayfieldAndItsHudRow() {
        val full = NativeImage(224, 144, IntArray(224 * 144) { if (it / 224 >= 128) bar else ink })
        val (field, row) = ShotStamp.split(full)
        assertEquals(128, field.h); assertEquals(ink, field[5, 127])
        assertNotNull(row); assertEquals(16, row!!.h); assertEquals(bar, row[5, 0])
        val (same, none) = ShotStamp.split(NativeImage(224, 128))
        assertEquals(128, same.h); assertNull(none)
    }
}
