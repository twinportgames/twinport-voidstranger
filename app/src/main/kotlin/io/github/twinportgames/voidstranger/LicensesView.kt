package io.github.twinportgames.voidstranger

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import io.github.twinportgames.core.PixelFont
import io.github.twinportgames.core.PixelStyle

/**
 * The third-party licence text (assets/licenses.txt) in the pixel font, for a ScrollView. The text is long, so it is wrapped
 * once per width and only the lines inside the visible clip are drawn.
 */
class LicensesView(context: Context, private val text: String, private val scale: Int = 1) : View(context) {
    private var style = PixelStyle.monochrome(resources.displayMetrics.density)
    private val paint = Paint().apply { isAntiAlias = false }
    private var lines: List<String> = emptyList()
    private var wrappedFor = -1

    fun applyStyle(s: PixelStyle) { style = s; wrappedFor = -1; requestLayout(); invalidate() }

    private val px get() = style.unit * scale
    private val pitch get() = PixelFont.height(px) + px * 2

    /** The pixel font draws capitals and a small punctuation set; anything else would show as a box, so it becomes a space or a close match. */
    private fun printable(s: String) = buildString {
        for (c in s) append(
            when {
                c == '"' || c == '`' -> '\''
                c == ';' -> ','
                c == '\t' -> ' '
                c.code < 127 && PixelFont.glyph(c) !== PixelFont.glyph('\u0001') -> c
                else -> ' '
            }
        )
    }

    private fun wrap(width: Int): List<String> {
        val out = ArrayList<String>()
        for (para in text.split('\n')) {
            var line = ""
            for (word in printable(para).split(' ')) {
                val candidate = if (line.isEmpty()) word else "$line $word"
                if (line.isNotEmpty() && PixelFont.measure(candidate, px) > width) { out += line; line = word } else line = candidate
            }
            out += line
        }
        return out
    }

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        if (wrappedFor != width) { lines = wrap(width); wrappedFor = width }
        setMeasuredDimension(width, lines.size * pitch)
    }

    override fun onDraw(c: Canvas) {
        paint.color = style.fg
        val clip = c.clipBounds
        val first = (clip.top / pitch).coerceAtLeast(0)
        val last = ((clip.bottom / pitch) + 1).coerceAtMost(lines.size - 1)
        for (i in first..last) PixelFont.draw(c, lines[i], 0f, (i * pitch).toFloat(), px, paint)
    }
}
