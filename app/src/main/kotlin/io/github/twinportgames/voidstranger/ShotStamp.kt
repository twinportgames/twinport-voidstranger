package io.github.twinportgames.voidstranger

import io.github.twinportgames.core.NativeImage

/**
 * The floor label on a notebook SHOT. It is cut out of the game's own HUD row, pixel for pixel, so it shows exactly what the game
 * shows: where the game hides or masks the floor, so does the label (ADR 0012). The floor number itself is never formatted here.
 */
internal object ShotStamp {
    /** Columns of bar colour kept on each side of the label. */
    const val PAD = 2
    /** Columns of plain bar that end the label: wider than the space between two glyphs, narrower than the space to the next HUD item. */
    private const val MAX_GAP = 6
    /** A wider "label" is not a floor label (a HUD row that is a picture, not a bar): nothing is stamped. */
    private const val MAX_W = 72
    const val FIELD_H = 128

    /** The rightmost group of drawn columns of [hudRow] (the game's floor label) on the bar's own colour, or null when there is none. */
    fun floorLabel(hudRow: NativeImage): NativeImage? {
        val w = hudRow.w; val h = hudRow.h
        if (w <= 0 || h <= 0) return null
        val bar = hudRow.pixels.asList().groupingBy { it }.eachCount().maxByOrNull { it.value }!!.key
        fun drawn(x: Int) = (0 until h).any { hudRow.pixels[it * w + x] != bar }
        val right = (w - 1 downTo 0).firstOrNull(::drawn) ?: return null
        var left = right; var gap = 0; var x = right - 1
        while (x >= 0 && gap <= MAX_GAP) { if (drawn(x)) { left = x; gap = 0 } else gap++; x-- }
        val lw = right - left + 1
        if (lw > MAX_W) return null
        val out = IntArray((lw + 2 * PAD) * h) { bar }
        for (y in 0 until h) for (i in 0 until lw) out[y * (lw + 2 * PAD) + PAD + i] = hudRow.pixels[y * w + left + i]
        return NativeImage(lw + 2 * PAD, h, out)
    }

    /** A copy of [shot] with [label] in its bottom right corner; [shot] itself when there is no label. */
    fun stamp(shot: NativeImage, label: NativeImage?): NativeImage {
        if (label == null || label.w > shot.w || label.h > shot.h) return shot
        val px = shot.pixels.copyOf()
        val x0 = shot.w - label.w; val y0 = shot.h - label.h
        for (y in 0 until label.h) for (x in 0 until label.w) px[(y0 + y) * shot.w + x0 + x] = label.pixels[y * label.w + x] or (0xFF shl 24)
        return NativeImage(shot.w, shot.h, px)
    }

    /** The game picture cut into the playfield (its top [FIELD_H] rows) and the HUD row below it; no HUD row when the picture is the playfield only. */
    fun split(picture: NativeImage): Pair<NativeImage, NativeImage?> {
        if (picture.h <= FIELD_H) return picture to null
        val w = picture.w
        return NativeImage(w, FIELD_H, picture.pixels.copyOfRange(0, w * FIELD_H)) to
            NativeImage(w, picture.h - FIELD_H, picture.pixels.copyOfRange(w * FIELD_H, w * picture.h))
    }
}
