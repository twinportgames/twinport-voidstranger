package io.github.twinportgames.core

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout

/** Colours and pixel size of a companion screen. [unit] is the size of one font pixel in screen pixels (ADR 0012). */
class PixelStyle(val bg: Int, val fg: Int, val unit: Int, val accent: Int = fg) {
    companion object {
        /** Black and white, with the pixel size picked from the screen density so text is about the same size on every display. */
        /**
         * The palette the game uses (ADR 0012): [palette] is 4 colours x (r, g, b) in 0..1, darkest first. The darkest is the
         * background and the lightest the ink. Returns null until all 12 numbers are valid.
         */
        fun fromPalette(palette: DoubleArray, density: Float): PixelStyle? {
            if (palette.size < 12 || palette.any { it.isNaN() }) return null
            fun rgb(i: Int): Int {
                fun ch(v: Double) = Math.round(v.coerceIn(0.0, 1.0) * 255).toInt()
                return (0xFF shl 24) or (ch(palette[i * 3]) shl 16) or (ch(palette[i * 3 + 1]) shl 8) or ch(palette[i * 3 + 2])
            }
            return PixelStyle(rgb(0), rgb(3), monochrome(density).unit, rgb(2))
        }

        fun monochrome(density: Float) = PixelStyle(Color.BLACK, Color.WHITE, Math.round(density * 1.5f).coerceAtLeast(2))
    }
}

private fun solid() = Paint(0)

/** A rectangle with its four corner pixels cut out. */
internal fun Canvas.notchedBox(l: Int, t: Int, r: Int, b: Int, u: Int, paint: Paint) {
    drawRect((l + u).toFloat(), t.toFloat(), (r - u).toFloat(), b.toFloat(), paint)
    drawRect(l.toFloat(), (t + u).toFloat(), r.toFloat(), (b - u).toFloat(), paint)
}

/** Text in [PixelFont], one or more lines, [scale] font pixels per [PixelStyle.unit] pixel. */
class PixelLabel(context: Context, private val text: () -> String, private val scale: Int = 1, private val centered: Boolean = false) : View(context) {
    private var style = PixelStyle.monochrome(resources.displayMetrics.density)
    private val paint = solid()

    fun applyStyle(s: PixelStyle) { style = s; requestLayout(); invalidate() }

    private var wrapWidth = Int.MAX_VALUE

    /** Hard line breaks are kept; each paragraph is wrapped at word boundaries to the width the view was given. */
    private fun lines(): List<String> {
        val px = style.unit * scale
        val out = ArrayList<String>()
        for (para in text().split('\n')) {
            var line = ""
            for (word in para.split(' ')) {
                val candidate = if (line.isEmpty()) word else "$line $word"
                if (line.isNotEmpty() && PixelFont.measure(candidate, px) > wrapWidth) { out += line; line = word } else line = candidate
            }
            out += line
        }
        return out
    }

    override fun onMeasure(w: Int, h: Int) {
        val px = style.unit * scale
        wrapWidth = if (MeasureSpec.getMode(w) == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE else MeasureSpec.getSize(w)
        val ls = lines()
        val width = ls.maxOfOrNull { PixelFont.measure(it, px) } ?: 0
        val height = ls.size * PixelFont.height(px) + (ls.size - 1).coerceAtLeast(0) * px * 2
        setMeasuredDimension(resolveSize(width, w), resolveSize(height, h))
    }

    override fun onDraw(c: Canvas) {
        val px = style.unit * scale
        paint.color = style.fg
        var y = 0f
        for (line in lines()) {
            val x = if (centered) (width - PixelFont.measure(line, px)) / 2f else 0f
            PixelFont.draw(c, line, x, y, px, paint)
            y += PixelFont.height(px) + px * 2
        }
    }

    /** Re-reads the text; call after the data behind [text] changed. */
    fun update() { requestLayout(); invalidate() }
}

/** A flat, hard-edged button with notched corners and pixel text. Pressing flips filled and outlined. */
class PixelButton(context: Context, private val label: () -> String, private val onTap: () -> Unit) : View(context) {
    private val rect = solid()
    private var style = PixelStyle.monochrome(resources.displayMetrics.density)
    var filled = true
    /** Text size in font pixels per style unit. */
    var textScale = 2
    /** Compatibility with callers that size text in pixels (the notebook): maps to the nearest whole font scale. */
    var textSizePx: Float
        get() = textScale * 7f * style.unit
        set(v) { textScale = Math.round(v / (7f * style.unit)).coerceIn(1, 4) }
    private var pressedNow = false

    init { isClickable = true; isFocusable = true }

    fun applyStyle(s: PixelStyle) { style = s; invalidate() }

    override fun onMeasure(w: Int, h: Int) {
        val u = style.unit
        val textW = PixelFont.measure(label(), u * textScale)
        setMeasuredDimension(resolveSize(textW + u * 8, w), resolveSize(PixelFont.height(u * textScale) + u * 8, h))
    }

    override fun onDraw(c: Canvas) {
        val u = style.unit
        // A focused button (D-pad navigation) flips like a pressed one and gets a '>' marker.
        val solidFill = (filled != pressedNow) != isFocused
        rect.color = style.accent
        c.notchedBox(0, 0, width, height, u, rect)
        if (!solidFill) {
            rect.color = style.bg
            c.notchedBox(u, u, width - u, height - u, u, rect)
        }
        val s = label()
        var scale = u * textScale
        while (scale > u && PixelFont.measure(s, scale) > width - 4 * u) scale -= u
        rect.color = if (solidFill) style.bg else style.fg
        PixelFont.draw(c, s, (width - PixelFont.measure(s, scale)) / 2f, (height - PixelFont.height(scale)) / 2f, scale, rect)
        if (isFocused) PixelFont.draw(c, ">", 3f * u, (height - PixelFont.height(scale)) / 2f, scale, rect)
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        if (!gainFocus) confirm.cancel() // losing focus cancels a press
        invalidate()
    }

    override fun onDetachedFromWindow() { confirm.cancel(); super.onDetachedFromWindow() }

    private fun isConfirmKey(keyCode: Int) = keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER || keyCode == android.view.KeyEvent.KEYCODE_ENTER || keyCode == android.view.KeyEvent.KEYCODE_BUTTON_A
    private val confirm = ConfirmPress()

    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean {
        if (isConfirmKey(keyCode)) { confirm.down(event.repeatCount); return true }
        return super.onKeyDown(keyCode, event)
    }

    /** Only a full press taps: the release of a press that started in another window (the game's Quit) must not trigger a button here. */
    override fun onKeyUp(keyCode: Int, event: android.view.KeyEvent): Boolean {
        if (isConfirmKey(keyCode)) { if (confirm.up(event.isCanceled)) onTap(); return true }
        return super.onKeyUp(keyCode, event)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressedNow = true; invalidate(); return true }
            MotionEvent.ACTION_UP -> {
                pressedNow = false; invalidate()
                if (e.x in 0f..width.toFloat() && e.y in 0f..height.toFloat()) onTap()
                return true
            }
            MotionEvent.ACTION_CANCEL -> { pressedNow = false; invalidate(); return true }
        }
        return super.onTouchEvent(e)
    }

    /** Redraws after the label text changed. */
    fun update() { requestLayout(); invalidate() }

    override fun performClick(): Boolean = super.performClick()
}

/**
 * Key-press ownership for a button (pure, tested): it acts only on a key-up whose key-down it saw, never on a canceled key-up,
 * and a press is dropped when the button loses focus. Same root cause as Sisyphus eba037a and Ay Caramba's PixelButton (24 Dec):
 * the key-up of a press that opened this screen, or went to another view, must not press the focused button.
 */
class ConfirmPress {
    private var down = false
    fun down(repeat: Int) { if (repeat == 0) down = true }
    /** True when this key-up completes a press this button saw start. */
    fun up(canceled: Boolean): Boolean { val mine = down && !canceled; down = false; return mine }
    fun cancel() { down = false }
}

/** A strip of 2x2-pixel checker dither, the one decoration the companion screen uses. */
class DitherBar(context: Context) : View(context) {
    private var style = PixelStyle.monochrome(resources.displayMetrics.density)
    private val paint = solid()

    fun applyStyle(s: PixelStyle) { style = s; invalidate() }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(resolveSize(0, w), resolveSize(style.unit * 2, h))

    override fun onDraw(c: Canvas) {
        paint.color = style.accent
        val u = style.unit
        var x = 0
        var col = 0
        while (x < width) {
            if (col % 2 == 0) c.drawRect(x.toFloat(), 0f, (x + u).toFloat(), u.toFloat(), paint) else c.drawRect(x.toFloat(), u.toFloat(), (x + u).toFloat(), (u * 2).toFloat(), paint)
            x += u; col++
        }
    }
}

/** Selection state of a vertical menu: moves wrap around. */
class MenuModel(var count: Int) {
    var selected = 0
        private set

    fun reset() { selected = 0 }
    fun move(delta: Int) { if (count > 0) selected = ((selected + delta) % count + count) % count }
    fun select(index: Int) { selected = index.coerceIn(0, (count - 1).coerceAtLeast(0)) }
}

/**
 * A modal menu in the game's pixel style: the selected entry is the filled button. Keys are routed in by the activity through
 * [model]; touches choose directly. Entries and title can change between [show] calls (settings pages reuse the view).
 */
class PixelMenuView(context: Context, private val model: MenuModel, private val onChoose: (Int) -> Unit) : FrameLayout(context) {
    private val density = resources.displayMetrics.density
    private var style = PixelStyle.monochrome(density)
    private var labels: List<() -> String> = emptyList()
    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val title = PixelLabel(context, { titleText }, 3, centered = true)
    private var titleText = ""
    private val buttons = mutableListOf<PixelButton>()

    init {
        isClickable = true // swallow touches meant for the game underneath
        addView(column, LayoutParams((460 * density).toInt(), LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }

    fun applyStyle(s: PixelStyle) {
        style = s
        setBackgroundColor((style.bg and 0x00FFFFFF) or (0xF0 shl 24))
        title.applyStyle(s)
        buttons.forEach { it.applyStyle(s) }
    }

    /** Rebuilds the entries. */
    fun show(heading: String, entries: List<() -> String>) {
        titleText = heading
        labels = entries
        model.count = entries.size
        column.removeAllViews()
        buttons.clear()
        column.addView(title, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = (16 * density).toInt() })
        entries.forEachIndexed { i, label ->
            val b = PixelButton(context, label) { model.select(i); onChoose(i) }.also { it.textScale = 2; it.applyStyle(style) }
            buttons += b
            column.addView(b, LinearLayout.LayoutParams(-1, (64 * density).toInt()).apply { topMargin = (10 * density).toInt() })
        }
        title.update()
        refresh()
    }

    /** Redraws the highlight and the labels (an entry may show a changing value). */
    fun refresh() {
        buttons.forEachIndexed { i, b -> b.filled = i == model.selected; b.update() }
    }
}
