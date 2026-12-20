package io.github.twinportgames.core

/**
 * Draws one notebook page at the game's own pixel size: [W] x [H] is the playfield of Void Stranger, so a SHOT sits on the page one
 * to one. Pages made before the native style (4:3, normalised strokes) are drawn inside the new page at their own aspect, never changed.
 */
object PageRender {
    const val W = 224
    const val H = 128
    /** Pen and eraser sizes in page pixels, stored in [Stroke.size]. */
    const val PEN = 2
    const val ERASER = 7

    /** The box on the page that [page]'s normalised coordinates map to: x, y, w, h. */
    fun box(page: NotebookPage): IntArray =
        if (page.native) intArrayOf(0, 0, W, H) else { val w = Math.round(H * PageGeometry.ASPECT); intArrayOf((W - w) / 2, 0, w, H) }

    fun toPage(page: NotebookPage, nx: Float, ny: Float): IntArray {
        val b = box(page)
        return intArrayOf(b[0] + Math.round(nx * (b[2] - 1)), b[1] + Math.round(ny * (b[3] - 1)))
    }

    fun toNorm(page: NotebookPage, x: Int, y: Int): FloatArray {
        val b = box(page)
        return floatArrayOf(((x - b[0]).toFloat() / (b[2] - 1)).coerceIn(0f, 1f), ((y - b[1]).toFloat() / (b[3] - 1)).coerceIn(0f, 1f))
    }

    fun scaleNearest(src: NativeImage, w: Int, h: Int): NativeImage {
        val out = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) out[y * w + x] = src[x * src.w / w, y * src.h / h]
        return NativeImage(w, h, out)
    }

    /**
     * [live] is the stroke being drawn right now (normalised points) or null; [editing] is the note being typed: its text replaces
     * the stored text of [editNote] (or is a new note at [editAt]).
     */
    fun render(
        page: NotebookPage?, snapshot: NativeImage?, inkBase: NativeImage?, font: NativeFont, shades: Shades,
        live: Stroke? = null, editNote: TextNote? = null, editAt: FloatArray? = null, editText: String? = null, editColor: Int = shades.ink,
    ): NativeBitmap {
        val out = NativeBitmap(W, H)
        out.clear(shades.bg)
        if (page == null) return out
        val b = box(page)
        snapshot?.let { out.blit(if (it.w == b[2] && it.h == b[3]) it else scaleNearest(it, b[2], b[3]), b[0], b[1]) }
        val ink = NativeBitmap(W, H)
        inkBase?.let { ink.blit(if (it.w == b[2] && it.h == b[3]) it else scaleNearest(it, b[2], b[3]), b[0], b[1]) }
        for (s in page.strokes + listOfNotNull(live)) {
            val col = if (s.erase) 0 else s.color
            val pts = s.points
            if (pts.size < 2) continue
            var p = toPage(page, pts[0], pts[1])
            ink.line(p[0], p[1], p[0], p[1], s.size.coerceAtLeast(1), col)
            var i = 2
            while (i + 1 < pts.size) { val q = toPage(page, pts[i], pts[i + 1]); ink.line(p[0], p[1], q[0], q[1], s.size.coerceAtLeast(1), col); p = q; i += 2 }
        }
        // erasing writes transparent pixels: blit skips them, so composite by hand
        out.blit(ink, 0, 0)
        for (n in page.texts) {
            if (n === editNote) continue
            note(out, font, shades, toPage(page, n.x, n.y), n.text, n.color)
        }
        if (editText != null) {
            val at = if (editNote != null) toPage(page, editNote.x, editNote.y) else toPage(page, editAt?.get(0) ?: 0f, editAt?.get(1) ?: 0f)
            note(out, font, shades, at, editText + "_", editColor)
        }
        return out
    }

    /** One text note: a box in the background shade so the text stays readable over a snapshot, then the text. Kept inside the page. */
    fun note(out: NativeBitmap, font: NativeFont, shades: Shades, at: IntArray, text: String, color: Int) {
        val w = font.width(text)
        val x = at[0].coerceIn(0, maxOf(0, W - w - 4))
        val lines = text.split('\n')
        for ((i, l) in lines.withIndex()) {
            val y = (at[1] + i * (font.lineHeight + 1)).coerceIn(0, H - font.lineHeight - 1)
            out.rect(x - 1, y, font.width(l) + 3, font.lineHeight + 1, shades.bg)
            font.draw(out, x, y, l, color)
        }
    }
}
