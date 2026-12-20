package io.github.twinportgames.core

/**
 * A font of the game, read at run time from the user's own data.win: the glyph table and the glyph sheet come from the host
 * ([glyphs]: count, max height, then character, x, y, w, h, shift, offset per glyph; [sheet] is the font's image). Nothing is stored.
 */
class GameFont(glyphs: IntArray, private val sheet: NativeImage, private val space: Int = 4) : NativeFont {
    private class Glyph(val x: Int, val y: Int, val w: Int, val h: Int, val shift: Int, val off: Int)
    private val table = HashMap<Char, Glyph>()
    override val lineHeight: Int = glyphs.getOrElse(1) { 12 }

    init {
        val n = glyphs.getOrElse(0) { 0 }
        for (i in 0 until n) {
            val o = 2 + 7 * i
            if (o + 6 >= glyphs.size) break
            table[glyphs[o].toChar()] = Glyph(glyphs[o + 1], glyphs[o + 2], glyphs[o + 3], glyphs[o + 4], glyphs[o + 5], glyphs[o + 6])
        }
    }

    override fun width(s: String): Int = s.sumOf { c -> table[c]?.shift ?: space }

    override fun draw(dst: NativeBitmap, x: Int, y: Int, s: String, color: Int): Int {
        var px = x
        for (c in s) {
            val g = table[c]
            if (g == null) { px += space; continue }
            for (j in 0 until g.h) for (i in 0 until g.w) {
                if ((sheet[g.x + i, g.y + j] ushr 24) >= 128) dst.put(px + g.off + i, y + j, color)
            }
            px += g.shift
        }
        return px
    }
}
