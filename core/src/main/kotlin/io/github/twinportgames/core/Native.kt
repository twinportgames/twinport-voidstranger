package io.github.twinportgames.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View

/**
 * Native-style screens (ADR 0012): every screen is one small canvas in the game's own pixel size, drawn pixel by pixel, scaled by
 * one whole number with no smoothing and centred. Pure Kotlin below [NativeView], so it runs in JUnit.
 */

/** The four shades of the screen, darkest first (the game's palette, or black/white before the game says). */
class Shades(val c0: Int, val c1: Int, val c2: Int, val c3: Int) {
    operator fun get(i: Int) = when (i) { 0 -> c0; 1 -> c1; 2 -> c2; else -> c3 }
    val bg get() = c0
    val dim get() = c1
    val mid get() = c2
    val ink get() = c3

    /** Recolours a pixel the game drew in its four grey levels (0, 128, 192, 255) into the current shades. Alpha is kept. */
    fun map(argb: Int): Int {
        val a = argb ushr 24
        if (a == 0) return 0
        val lum = (((argb shr 16) and 0xFF) + ((argb shr 8) and 0xFF) + (argb and 0xFF)) / 3
        val idx = if (lum < 64) 0 else if (lum < 160) 1 else if (lum < 224) 2 else 3
        return (a shl 24) or (this[idx] and 0xFFFFFF)
    }

    /** The four colours as "AARRGGBB,..." hex, to carry the palette from the game to the launcher. */
    fun pack(): String = (0..3).joinToString(",") { "%08X".format(this[it]) }

    companion object {
        /** Reads [pack]'s text back; null when it is not four hex colours. */
        fun unpack(text: String?): Shades? {
            val p = text?.split(",") ?: return null
            if (p.size != 4) return null
            val c = p.map { it.trim().toLongOrNull(16)?.toInt() ?: return null }
            return Shades(c[0], c[1], c[2], c[3])
        }
        val MONO = Shades(0xFF000000.toInt(), 0xFF808080.toInt(), 0xFFC0C0C0.toInt(), 0xFFFFFFFF.toInt())
        /** [palette]: 4 colours x (r, g, b) in 0..1, darkest first; null until all twelve are valid. */
        fun fromPalette(palette: DoubleArray): Shades? {
            if (palette.size < 12 || palette.any { it.isNaN() }) return null
            fun rgb(i: Int): Int {
                fun ch(v: Double) = Math.round(v.coerceIn(0.0, 1.0) * 255).toInt()
                return (0xFF shl 24) or (ch(palette[i * 3]) shl 16) or (ch(palette[i * 3 + 1]) shl 8) or ch(palette[i * 3 + 2])
            }
            return Shades(rgb(0), rgb(1), rgb(2), rgb(3))
        }
    }
}

/** Straight ARGB pixels. [pixels] row-major. */
class NativeImage(val w: Int, val h: Int, val pixels: IntArray = IntArray(w * h)) {
    operator fun get(x: Int, y: Int) = if (x in 0 until w && y in 0 until h) pixels[y * w + x] else 0

    companion object {
        /** From the host call format: 8 bytes (width, height as little-endian int32) then RGBA bytes. */
        fun fromHostRgba(b: ByteArray): NativeImage? {
            if (b.size < 8) return null
            fun i32(o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)
            val w = i32(0); val h = i32(4)
            if (w <= 0 || h <= 0 || b.size < 8 + w * h * 4) return null
            val px = IntArray(w * h) { i ->
                val o = 8 + i * 4
                ((b[o + 3].toInt() and 0xFF) shl 24) or ((b[o].toInt() and 0xFF) shl 16) or ((b[o + 1].toInt() and 0xFF) shl 8) or (b[o + 2].toInt() and 0xFF)
            }
            return NativeImage(w, h, px)
        }
    }
}

/** A text face: the game's own font (from its data.win) or the original [VoidFont]. */
interface NativeFont {
    val lineHeight: Int
    fun width(s: String): Int
    /** Draws [s] with its top-left at [x], [y] in [color]; returns the x after the text. */
    fun draw(dst: NativeBitmap, x: Int, y: Int, s: String, color: Int): Int
}

fun NativeFont.drawCentered(dst: NativeBitmap, cx: Int, y: Int, s: String, color: Int) = draw(dst, cx - width(s) / 2, y, s, color)
fun NativeFont.drawRight(dst: NativeBitmap, rx: Int, y: Int, s: String, color: Int) = draw(dst, rx - width(s), y, s, color)

/** Greedy word wrap to [maxW] pixels; hard line breaks kept. */
fun NativeFont.wrap(text: String, maxW: Int): List<String> {
    val out = ArrayList<String>()
    for (para in text.split('\n')) {
        var line = ""
        for (word in para.split(' ')) {
            val cand = if (line.isEmpty()) word else "$line $word"
            if (line.isNotEmpty() && width(cand) > maxW) { out += line; line = word } else line = cand
        }
        out += line
    }
    return out
}

/** A drawing surface of [w] x [h] ARGB pixels. */
class NativeBitmap(val w: Int, val h: Int) {
    val pixels = IntArray(w * h)

    fun clear(color: Int) = pixels.fill(color)
    fun put(x: Int, y: Int, color: Int) { if (x in 0 until w && y in 0 until h) pixels[y * w + x] = color }
    fun rect(x: Int, y: Int, rw: Int, rh: Int, color: Int) {
        for (yy in maxOf(0, y) until minOf(h, y + rh)) for (xx in maxOf(0, x) until minOf(w, x + rw)) pixels[yy * w + xx] = color
    }
    fun frame(x: Int, y: Int, rw: Int, rh: Int, color: Int) {
        rect(x, y, rw, 1, color); rect(x, y + rh - 1, rw, 1, color); rect(x, y, 1, rh, color); rect(x + rw - 1, y, 1, rh, color)
    }
    /** Four corner brackets (the game's text-box corners, drawn new), [arm] pixels long. */
    fun brackets(x: Int, y: Int, rw: Int, rh: Int, color: Int, arm: Int = 5) {
        for (i in 0 until arm) {
            put(x + i, y, color); put(x, y + i, color)
            put(x + rw - 1 - i, y, color); put(x + rw - 1, y + i, color)
            put(x + i, y + rh - 1, color); put(x, y + rh - 1 - i, color)
            put(x + rw - 1 - i, y + rh - 1, color); put(x + rw - 1, y + rh - 1 - i, color)
        }
    }
    /** Square brush of [size] pixels along a Bresenham line. A transparent [color] with [erase] clears instead of blending. */
    fun line(x0: Int, y0: Int, x1: Int, y1: Int, size: Int, color: Int) {
        var x = x0; var y = y0
        val dx = Math.abs(x1 - x0); val dy = -Math.abs(y1 - y0)
        val sx = if (x0 < x1) 1 else -1; val sy = if (y0 < y1) 1 else -1
        var err = dx + dy
        val lo = -(size - 1) / 2; val hi = size / 2
        while (true) {
            for (j in lo..hi) for (i in lo..hi) put(x + i, y + j, color)
            if (x == x1 && y == y1) break
            val e2 = 2 * err
            if (e2 >= dy) { err += dy; x += sx }
            if (e2 <= dx) { err += dx; y += sy }
        }
    }
    /** Draws [img] at [x], [y], alpha-tested (the game's art has hard edges), each pixel recoloured through [shades] when given. */
    fun blit(img: NativeImage, x: Int, y: Int, shades: Shades? = null) {
        for (j in 0 until img.h) {
            val yy = y + j; if (yy !in 0 until h) continue
            for (i in 0 until img.w) {
                val xx = x + i; if (xx !in 0 until w) continue
                val p = img.pixels[j * img.w + i]
                if ((p ushr 24) < 128) continue
                pixels[yy * w + xx] = if (shades != null) shades.map(p) else p
            }
        }
    }
    /** Fills the opaque pixels of [img] with one [color] (a tinted copy of a sprite). */
    fun blitTinted(img: NativeImage, x: Int, y: Int, color: Int) {
        for (j in 0 until img.h) for (i in 0 until img.w) if ((img.pixels[j * img.w + i] ushr 24) >= 128) put(x + i, y + j, color)
    }
    /** Copies [src] over this bitmap at [x], [y] (transparent source pixels are skipped). */
    fun blit(src: NativeBitmap, x: Int, y: Int) = blit(NativeImage(src.w, src.h, src.pixels), x, y)

    fun toBitmap(): Bitmap = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
}

/** Whole-number scale and centring of a [w] x [h] canvas in a [vw] x [vh] view. */
object NativeScale {
    /** (scale, left, top), scale at least 1. */
    /** True once a view has a real size: until then nothing may be drawn, or the canvas lands at the default scale flush left. */
    fun sized(vw: Int, vh: Int) = vw > 0 && vh > 0

    fun fit(w: Int, h: Int, vw: Int, vh: Int): IntArray {
        val k = maxOf(1, minOf(vw / w, vh / h))
        return intArrayOf(k, (vw - w * k) / 2, (vh - h * k) / 2)
    }
}

/** A rectangular touch target in canvas pixels. */
class Hit(val x: Int, val y: Int, val w: Int, val h: Int, val id: String) {
    fun contains(px: Int, py: Int) = px in x until x + w && py in y until y + h
}

/**
 * Shows one native canvas. [render] fills it (called on [redraw]); touches come back in canvas pixels through [onTouch]
 * (action is a [MotionEvent] action; x and y are canvas pixels, which may be outside the canvas by a little while dragging).
 * Never takes focus: the controller keeps driving the game (ADR 0015).
 */
class NativeView(context: Context, val cw: Int, val ch: Int, private val render: (NativeBitmap) -> Unit) : View(context) {
    private val canvasBits = NativeBitmap(cw, ch)
    private val paint = Paint().apply { isFilterBitmap = false; isAntiAlias = false }
    private var bmp: Bitmap? = null
    private var geo = intArrayOf(1, 0, 0)
    var onTouch: ((action: Int, x: Int, y: Int) -> Boolean)? = null
    /** The canvas pixel scale in use (screen pixels per canvas pixel). */
    val scale get() = geo[0]

    init { isFocusable = false; isFocusableInTouchMode = false; setBackgroundColor(0xFF000000.toInt()) }

    private var sized = false

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { sized = NativeScale.sized(w, h); if (sized) geo = NativeScale.fit(cw, ch, w, h) }

    fun redraw() {
        render(canvasBits)
        bmp?.recycle()
        bmp = canvasBits.toBitmap()
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        if (!sized) return // the first frame waits until the view knows its size (the companion's notepad drew flush left for a moment)
        val b = bmp ?: run { redraw(); bmp } ?: return
        val k = geo[0]
        c.drawBitmap(b, null, Rect(geo[1], geo[2], geo[1] + cw * k, geo[2] + ch * k), paint)
    }

    fun toCanvasX(sx: Float) = Math.floor(((sx - geo[1]) / geo[0]).toDouble()).toInt()
    fun toCanvasY(sy: Float) = Math.floor(((sy - geo[2]) / geo[0]).toDouble()).toInt()

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val cb = onTouch ?: return false
        return cb(e.actionMasked, toCanvasX(e.x), toCanvasY(e.y))
    }
}
