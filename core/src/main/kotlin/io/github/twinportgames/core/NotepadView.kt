package io.github.twinportgames.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.view.MotionEvent
import android.view.View
import java.io.File

/**
 * Finger-drawing notepad, saved as one transparent PNG per level in [dir]. Strokes are kept as
 * normalised points so they can be undone one at a time until the page is saved and flattened.
 */
class NotepadView(context: Context, private val dir: File) : View(context) {
    private var style = PixelStyle(Color.BLACK, Color.WHITE, 4)
    private val strokes = mutableListOf<MutableList<PointF>>()
    private var base: Bitmap? = null
    private var key: String? = null
    private var dirty = false
    private val paper = Paint(0)
    private val ink = Paint().apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; isAntiAlias = false }

    fun applyStyle(s: PixelStyle) { style = s; invalidate() }

    private fun file(k: String) = File(dir, "$k.png")

    /** Saves the current page and opens the page for [newKey]. */
    fun switchTo(newKey: String) {
        if (newKey == key) return
        save()
        strokes.clear()
        base?.recycle()
        base = file(newKey).takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.path) }
        key = newKey
        dirty = false
        invalidate()
    }

    fun save() {
        val k = key ?: return
        if (!dirty) return
        dirty = false
        if (strokes.isEmpty() && base == null) { file(k).delete(); return }
        dir.mkdirs()
        val bmp = Bitmap.createBitmap(PAGE_W, PAGE_H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        base?.let { c.drawBitmap(it, null, android.graphics.Rect(0, 0, PAGE_W, PAGE_H), null) }
        drawStrokes(c, PAGE_W.toFloat(), PAGE_H.toFloat(), 0f, 0f, PAGE_W / 160f)
        file(k).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        base?.recycle()
        base = bmp
        strokes.clear()
    }

    fun undoStroke() { if (strokes.isNotEmpty()) { strokes.removeAt(strokes.size - 1); dirty = true; invalidate() } }

    fun clear() {
        strokes.clear(); base?.recycle(); base = null; dirty = true
        key?.let { file(it).delete() }
        invalidate()
    }

    private fun drawStrokes(c: Canvas, w: Float, h: Float, ox: Float, oy: Float, width: Float) {
        ink.color = style.fg
        ink.strokeWidth = width
        for (s in strokes) {
            if (s.size == 1) { c.drawPoint(ox + s[0].x * w, oy + s[0].y * h, ink); continue }
            for (i in 1 until s.size) c.drawLine(ox + s[i - 1].x * w, oy + s[i - 1].y * h, ox + s[i].x * w, oy + s[i].y * h, ink)
        }
    }

    override fun onDraw(c: Canvas) {
        val u = style.unit.toFloat()
        paper.color = style.fg
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paper)
        paper.color = style.bg
        c.drawRect(u, u, width - u, height - u, paper)
        base?.let { c.drawBitmap(it, null, android.graphics.RectF(u, u, width - u, height - u), null) }
        drawStrokes(c, width - 2 * u, height - 2 * u, u, u, style.unit * 0.8f)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val u = style.unit.toFloat()
        val w = width - 2 * u
        val h = height - 2 * u
        fun pt(x: Float, y: Float) = PointF(((x - u) / w).coerceIn(0f, 1f), ((y - u) / h).coerceIn(0f, 1f))
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                strokes.add(mutableListOf(pt(e.x, e.y)))
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until e.historySize) strokes.last().add(pt(e.getHistoricalX(i), e.getHistoricalY(i)))
                strokes.last().add(pt(e.x, e.y))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dirty = true
        }
        invalidate()
        return true
    }

    companion object {
        const val PAGE_W = 1024
        const val PAGE_H = 768
    }
}
