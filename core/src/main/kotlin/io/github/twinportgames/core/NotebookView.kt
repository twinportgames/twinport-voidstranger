package io.github.twinportgames.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The paged notebook, in two modes (ADR 0012 style: the game's palette and pixel look).
 *
 * Browse (default): a large preview of the current page, flip arrows, "+" and the page indicator.
 * Tap the preview to edit, swipe it to flip, long-press it for delete and move.
 * Edit: a full-screen layer over the companion screen with Write, Screenshot, Draw, Undo and Done.
 *
 * Gamepad L1/R1 flip pages in browse mode through [onKey], only while the notebook has focus
 * (touched, or the drawer is open), so the game keeps those buttons otherwise.
 * Autosaves to [NotebookHooks.dir].
 */
class NotebookView(
    context: Context,
    private val hooks: NotebookHooks,
    private val canvasHeightPx: Int? = null,
    /** The view the edit layer covers. Null means this view itself. */
    private val overlayHost: () -> ViewGroup? = { null },
) : FrameLayout(context) {
    enum class Tool { PEN, ERASE, TEXT }

    private val d = resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    val notebook: Notebook = NotebookStore.load(hooks.dir)

    private var style = PixelStyle(Color.BLACK, Color.WHITE, 4)
    private var palette = listOf(Color.WHITE)
    private var colorIdx = 0
    private var sizeIdx = 1
    private var tool = Tool.PEN
    private var snap: Bitmap? = null
    private var inkBase: Bitmap? = null
    private var padFocus = false
    private var drawerOpen = false
    private var status: String? = null
    private var deleteArmed = false
    private var closed = false

    private val buttons = mutableListOf<PixelButton>()
    private val pageLabel: TextView
    private val preview: PageCanvas
    private val pageMenu: LinearLayout
    private val swatches = mutableListOf<SwatchStrip>()
    private val drawTool: PixelButton
    private val writeTool: PixelButton
    private val sizeButtons = mutableListOf<PixelButton>()
    private val eraserButton: PixelButton

    // edit layer
    private var editorRoot: LinearLayout? = null
    private var editorCanvas: PageCanvas? = null
    private var editorFrame: FrameLayout? = null
    private var popover: LinearLayout? = null
    private var edit: EditText? = null
    private var editorOpen = false
    private var editActive = false
    private var editNote: TextNote? = null
    private var editX = 0f
    private var editY = 0f

    val isTextEditing get() = editActive
    val focused get() = padFocus || drawerOpen
    val isEditing get() = editorOpen

    private val saveRun = Runnable { save() }
    private val clearStatus = Runnable { status = null; refreshHeader() }
    private val disarm = Runnable { deleteArmed = false; buttons.forEach { it.invalidate() } }

    private fun button(label: () -> String, size: Float = 22f, filled: Boolean = false, tap: () -> Unit) =
        PixelButton(context, label, tap).also { it.filled = filled; it.textSizePx = size * d; it.applyStyle(style); buttons += it }

    private fun row(heightDp: Int, vararg v: View, weights: FloatArray? = null) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        val m = (4 * d).toInt()
        v.forEachIndexed { i, x -> addView(x, LinearLayout.LayoutParams(0, -1, weights?.get(i) ?: 1f).apply { setMargins(m, m, m, m) }) }
        layoutParams = LinearLayout.LayoutParams(-1, (heightDp * d).toInt())
    }

    init {
        // Browse layout: preview, then one row.
        val browse = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        preview = PageCanvas(context, editor = false)
        browse.addView(preview, if (canvasHeightPx != null) LinearLayout.LayoutParams(-1, canvasHeightPx) else LinearLayout.LayoutParams(-1, 0, 1f))
        val prev = button({ "\u25C0" }, 30f, true) { flip(-1) }
        val next = button({ "\u25B6" }, 30f, true) { flip(1) }
        val add = button({ "+" }, 34f, true) { addPageNow() }
        pageLabel = TextView(context).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = 17f; gravity = Gravity.CENTER
            paint.isAntiAlias = false
        }
        browse.addView(row(76, prev, pageLabel, next, add, weights = floatArrayOf(1.1f, 2.2f, 1.1f, 1.1f)))
        addView(browse, LayoutParams(-1, if (canvasHeightPx != null) -2 else -1))

        // Page menu (long-press on the preview): delete and move.
        val del = button({ if (deleteArmed) "SURE?" else "DELETE PAGE" }, 20f) { deletePage() }
        val left = button({ "MOVE EARLIER" }, 20f) { movePage(-1) }
        val right = button({ "MOVE LATER" }, 20f) { movePage(1) }
        val close = button({ "CLOSE" }, 20f, true) { hidePageMenu() }
        pageMenu = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; visibility = GONE
            val m = (6 * d).toInt()
            for (b in listOf(del, left, right, close)) addView(b, LinearLayout.LayoutParams(-1, (68 * d).toInt()).apply { setMargins(m, m, m, m) })
            isClickable = true
        }
        addView(pageMenu, LayoutParams((300 * d).toInt(), -2, Gravity.CENTER))

        // Editor toolbar buttons are created now so they can be restyled with the rest.
        writeTool = button({ "WRITE" }) { setTool(Tool.TEXT) }
        drawTool = button({ "DRAW" }) { if (tool != Tool.TEXT) togglePopover() else setTool(if (eraserOn) Tool.ERASE else Tool.PEN) }
        eraserButton = button({ "ERASER" }, 18f) { eraserOn = !eraserOn; setTool(if (eraserOn) Tool.ERASE else Tool.PEN) }
        for (i in 0..2) sizeButtons += button({ listOf("S", "M", "L")[i] }, 22f) { sizeIdx = i; refreshTools() }

        applyStyle(style, palette)
        loadLayers()
        refreshHeader()
        refreshTools()
    }

    private var eraserOn = false

    // --- style ---

    fun applyStyle(s: PixelStyle, colors: List<Int> = NotebookPalette.derive(s.bg, s.fg)) {
        style = s
        palette = colors.ifEmpty { listOf(s.fg) }
        colorIdx = colorIdx.coerceIn(0, palette.size - 1)
        buttons.forEach { it.applyStyle(s) }
        pageLabel.setTextColor(s.fg)
        pageMenu.setBackgroundColor(s.bg)
        edit?.let { styleEdit(it) }
        editorRoot?.setBackgroundColor(s.bg)
        popover?.setBackgroundColor(s.bg)
        swatches.forEach { it.invalidate() }
        preview.invalidate(); editorCanvas?.invalidate()
    }

    private fun styleEdit(e: EditText) {
        e.setTextColor(palette[colorIdx])
        e.background = GradientDrawable().apply { setColor(style.bg); setStroke(max(2, style.unit / 2), style.fg) }
        e.setPadding(style.unit, style.unit, style.unit, style.unit)
    }

    // --- focus and keys ---

    /** Gamepad L1/R1 flip pages in browse mode, but only while the notebook has focus. */
    fun onKey(e: KeyEvent): Boolean {
        val dir = when (e.keyCode) { KeyEvent.KEYCODE_BUTTON_L1 -> -1; KeyEvent.KEYCODE_BUTTON_R1 -> 1; else -> return false }
        if (!focused || editorOpen) return false
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) flip(dir)
        return true
    }

    /** Any other controller input hands focus back to the game. */
    fun onGameInput() { if (padFocus) { padFocus = false; refreshHeader() } }

    fun setDrawerOpen(open: Boolean) { drawerOpen = open; refreshHeader() }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN && !padFocus) { padFocus = true; refreshHeader() }
        return super.dispatchTouchEvent(ev)
    }

    // --- pages ---

    private fun canvases() = listOfNotNull(preview, editorCanvas)

    private fun rebuildAll() { canvases().forEach { it.rebuild() } }

    private fun ensurePage(): NotebookPage = notebook.current ?: notebook.addPage(hooks.pageTag()).also { loadLayers(); rebuildAll(); changed() }

    private fun addPageNow() {
        notebook.addPage(hooks.pageTag())
        loadLayers(); rebuildAll(); changed()
    }

    private fun deletePage() {
        if (notebook.current == null) return
        if (!deleteArmed) { deleteArmed = true; buttons.forEach { it.invalidate() }; handler.removeCallbacks(disarm); handler.postDelayed(disarm, 3000); return }
        handler.removeCallbacks(disarm); deleteArmed = false
        notebook.deleteCurrent()
        loadLayers(); rebuildAll(); changed()
        hidePageMenu()
    }

    private fun movePage(delta: Int) { if (notebook.moveCurrent(delta)) changed() }

    private fun showPageMenu() { if (notebook.current != null) pageMenu.visibility = VISIBLE }

    private fun hidePageMenu() { pageMenu.visibility = GONE; deleteArmed = false; buttons.forEach { it.invalidate() } }

    fun flip(delta: Int) {
        if (notebook.flip(delta)) { loadLayers(); rebuildAll(); changed() }
    }

    private fun loadLayers() {
        val p = notebook.current
        snap = if (p != null && p.hasSnapshot) BitmapFactory.decodeFile(File(hooks.dir, p.snapshotFile).path) else null
        inkBase = if (p != null && p.hasInkBase) BitmapFactory.decodeFile(File(hooks.dir, p.inkFile).path) else null
    }

    // --- snapshot ---

    private fun snapshot() {
        commitEdit()
        val page = ensurePage()
        hooks.captureTopScreen { raw ->
            if (closed) return@captureTopScreen
            if (raw == null) { flash("SNAP FAILED"); return@captureTopScreen }
            val w = (editorCanvas ?: preview).pageWidth().coerceIn(640, 1280)
            val h = w * 3 / 4
            val k = min(w.toFloat() / raw.width, h.toFloat() / raw.height)
            val scaled = Bitmap.createScaledBitmap(raw, max(1, (raw.width * k).toInt()), max(1, (raw.height * k).toInt()), false)
            if (scaled !== raw) raw.recycle()
            page.hasSnapshot = true
            io.execute { try { File(hooks.dir, page.snapshotFile).also { hooks.dir.mkdirs() }.outputStream().use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) } } catch (_: Exception) {} }
            if (notebook.current === page) snap = scaled
            flash("SNAPPED")
            changed()
        }
    }

    // --- edit mode ---

    private fun enterEdit() {
        if (editorOpen) return
        ensurePage()
        hidePageMenu()
        val host = overlayHost() ?: this
        val root = editorRoot ?: buildEditor().also { editorRoot = it }
        host.addView(root, ViewGroup.LayoutParams(-1, -1))
        editorOpen = true
        editorCanvas?.rebuild()
        refreshTools()
    }

    private fun exitEdit() {
        commitEdit()
        popover?.visibility = GONE
        (editorRoot?.parent as? ViewGroup)?.removeView(editorRoot)
        editorOpen = false
        preview.rebuild()
        changed()
    }

    private fun buildEditor(): LinearLayout {
        val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; isClickable = true; setBackgroundColor(style.bg) }
        val snapBtn = button({ "SHOT" }, filled = false) { snapshot() }
        val undo = button({ "UNDO" }) { notebook.current?.let { if (it.undo()) { rebuildAll(); changed() } } }
        val redo = button({ "REDO" }, 18f) { notebook.current?.let { if (it.redo()) { rebuildAll(); changed() } } }
        val done = button({ "DONE" }, filled = true) { exitEdit() }
        root.addView(row(76, writeTool, snapBtn, drawTool, undo, done, weights = floatArrayOf(1f, 1.2f, 1f, 1f, 1f)))

        val canvas = PageCanvas(context, editor = true).also { editorCanvas = it }
        val e = EditText(context).apply {
            visibility = GONE
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
            setSingleLine(true)
            minWidth = (160 * d).toInt()
            setOnEditorActionListener { _, id, _ -> if (id == EditorInfo.IME_ACTION_DONE) { commitEdit(); true } else false }
            setOnFocusChangeListener { _, has -> if (!has) commitEdit() }
        }.also { edit = it; styleEdit(it) }

        // Draw popover: pen size, eraser, redo, colours.
        val strip = SwatchStrip(context).also { swatches += it }
        val pop = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; visibility = GONE; isClickable = true
            setBackgroundColor(style.bg)
            setPadding(style.unit, style.unit, style.unit, style.unit)
            addView(row(64, sizeButtons[0], sizeButtons[1], sizeButtons[2], eraserButton, redo, weights = floatArrayOf(1f, 1f, 1f, 2f, 1.6f)))
            addView(strip, LinearLayout.LayoutParams(-1, (56 * d).toInt()).apply { setMargins((4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt()) })
        }.also { popover = it }

        val frame = FrameLayout(context).apply {
            addView(canvas, FrameLayout.LayoutParams(-1, -1))
            addView(pop, FrameLayout.LayoutParams((460 * d).toInt(), -2, Gravity.TOP or Gravity.START).apply { setMargins((12 * d).toInt(), (12 * d).toInt(), 0, 0) })
            addView(e, FrameLayout.LayoutParams(-2, -2))
        }.also { editorFrame = it }
        root.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))
        return root
    }

    private fun togglePopover() {
        val p = popover ?: return
        p.visibility = if (p.visibility == VISIBLE) GONE else VISIBLE
        refreshTools()
    }

    // --- tools ---

    private fun setTool(t: Tool) {
        commitEdit()
        tool = t
        if (t != Tool.TEXT) eraserOn = t == Tool.ERASE
        if (t == Tool.TEXT) popover?.visibility = GONE else if (t == Tool.PEN || t == Tool.ERASE) popover?.visibility = VISIBLE
        refreshTools()
    }

    private fun refreshTools() {
        writeTool.filled = tool == Tool.TEXT
        drawTool.filled = tool != Tool.TEXT
        eraserButton.filled = tool == Tool.ERASE
        sizeButtons.forEachIndexed { i, b -> b.filled = i == sizeIdx }
        buttons.forEach { it.invalidate() }
    }

    private fun flash(msg: String) { status = msg; refreshHeader(); handler.removeCallbacks(clearStatus); handler.postDelayed(clearStatus, 1500) }

    private fun refreshHeader() {
        val p = notebook.current
        val head = if (p == null) "NO PAGES" else notebook.indicator
        val line2 = status ?: if (p == null) "TAP +" else (p.tag ?: "")
        pageLabel.text = head + "\n" + line2 + (if (focused) "  L1 R1" else "")
    }

    private fun changed() {
        preview.invalidate(); editorCanvas?.invalidate(); refreshHeader()
        handler.removeCallbacks(saveRun); handler.postDelayed(saveRun, 600)
    }

    // --- text editing ---

    private fun beginEdit(note: TextNote?, nx: Float, ny: Float) {
        val e = edit ?: return
        val c = editorCanvas ?: return
        commitEdit()
        editActive = true; editNote = note; editX = note?.x ?: nx; editY = note?.y ?: ny
        val r = c.pageRect()
        e.setText(note?.text ?: "")
        e.setTextColor(note?.color ?: palette[colorIdx])
        e.textSize = c.textSizePx() / d * 0.9f
        val lp = e.layoutParams as FrameLayout.LayoutParams
        lp.gravity = Gravity.TOP or Gravity.START
        lp.leftMargin = (r.left + editX * r.width()).toInt().coerceAtLeast(0)
        lp.topMargin = (r.top + editY * r.height()).toInt().coerceAtLeast(0)
        e.layoutParams = lp
        e.visibility = VISIBLE
        e.requestFocus()
        e.setSelection(e.text.length)
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(e, InputMethodManager.SHOW_IMPLICIT)
        c.invalidate()
    }

    private fun commitEdit() {
        val e = edit ?: return
        if (!editActive) return
        editActive = false
        val txt = e.text.toString().trim()
        val note = editNote
        e.visibility = GONE
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(e.windowToken, 0)
        val page = notebook.current
        if (page != null) {
            if (note != null) { if (txt.isEmpty()) page.texts.remove(note) else note.text = txt }
            else if (txt.isNotEmpty()) page.texts.add(TextNote(editX, editY, txt, palette[colorIdx]))
            // keep the note inside the page: about 0.032 of the page width per character
            (note ?: page.texts.lastOrNull())?.let { it.x = it.x.coerceAtMost((1f - it.text.length * 0.032f - 0.02f).coerceAtLeast(0f)) }
        }
        editNote = null
        changed()
    }

    // --- persistence ---

    /** Writes `notebook.json` (and drops orphaned PNGs) off the main thread. PNG layers are written when captured. */
    fun save() {
        if (closed) return
        commitEdit()
        handler.removeCallbacks(saveRun)
        val json = notebook.toJson().toString()
        val ref = notebook.referencedFiles()
        io.execute { try { NotebookStore.write(hooks.dir, json, ref) } catch (_: Exception) {} }
    }

    /** Flushes pending writes and stops the writer. Call from onDestroy. */
    fun close() {
        if (closed) return
        save()
        closed = true
        handler.removeCallbacksAndMessages(null)
        (editorRoot?.parent as? ViewGroup)?.removeView(editorRoot)
        io.shutdown()
    }

    // --- views ---

    /** The page: snapshot, legacy ink, vector ink, then text notes, in a 4:3 box. */
    private inner class PageCanvas(context: Context, private val editor: Boolean) : View(context) {
        private var longPressed = false
        private val longPress = Runnable { longPressed = true; showPageMenu() }
        private val fill = Paint(0)
        private val inkPaint = Paint().apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; isAntiAlias = false }
        private val textPaint = Paint().apply { typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); isAntiAlias = false }
        private val bmpPaint = Paint().apply { isFilterBitmap = false }
        private var layer: Bitmap? = null
        private var layerCanvas: Canvas? = null
        private var cur: MutableList<Float>? = null
        private var curStroke: Stroke? = null
        private var dragNote: TextNote? = null
        private var grabDx = 0f
        private var grabDy = 0f
        private var downX = 0f
        private var downY = 0f
        private var moved = false

        fun pageRect(): RectF {
            val u = style.unit.toFloat()
            val f = PageGeometry.fit(max(1f, width - 2 * u), max(1f, height - 2 * u))
            return RectF(u + f[0], u + f[1], u + f[0] + f[2], u + f[1] + f[3])
        }

        fun pageWidth() = pageRect().width().toInt()
        fun textSizePx() = pageRect().height() * 0.07f

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { rebuild() }

        fun rebuild() {
            val r = pageRect()
            val w = r.width().toInt(); val h = r.height().toInt()
            if (w <= 0 || h <= 0) { layer = null; layerCanvas = null; return }
            if (layer?.width != w || layer?.height != h) { layer = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); layerCanvas = Canvas(layer!!) }
            layer!!.eraseColor(Color.TRANSPARENT)
            notebook.current?.strokes?.forEach { drawSegment(layerCanvas!!, it, 0) }
            invalidate()
        }

        private fun configure(s: Stroke, w: Float) {
            inkPaint.color = s.color
            inkPaint.strokeWidth = max(2f, w * SIZES[s.size.coerceIn(0, SIZES.size - 1)] * (if (s.erase) 3f else 1f))
            inkPaint.xfermode = if (s.erase) PorterDuffXfermode(PorterDuff.Mode.CLEAR) else null
        }

        /** Draws [s] from point index [from] (in pairs) onto a layer-sized canvas. */
        private fun drawSegment(c: Canvas, s: Stroke, from: Int) {
            val l = layer ?: return
            val w = l.width.toFloat(); val h = l.height.toFloat()
            configure(s, w)
            val p = s.points
            if (p.size == 2) { c.drawPoint(p[0] * w, p[1] * h, inkPaint); return }
            var i = max(1, from)
            while (i * 2 + 1 < p.size) { c.drawLine(p[i * 2 - 2] * w, p[i * 2 - 1] * h, p[i * 2] * w, p[i * 2 + 1] * h, inkPaint); i++ }
        }

        private fun textBounds(n: TextNote, r: RectF): RectF {
            textPaint.textSize = textSizePx()
            val u = style.unit.toFloat()
            val x = r.left + n.x * r.width(); val y = r.top + n.y * r.height()
            return RectF(x, y, x + textPaint.measureText(n.text) + 2 * u, y + textPaint.textSize * 1.2f + 2 * u)
        }

        override fun onDraw(c: Canvas) {
            val u = style.unit.toFloat()
            fill.color = style.fg; c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
            fill.color = style.bg; c.drawRect(u, u, width - u, height - u, fill)
            val r = pageRect()
            snap?.let { b ->
                val k = min(r.width() / b.width, r.height() / b.height)
                val w = b.width * k; val h = b.height * k
                val dst = RectF(r.centerX() - w / 2, r.centerY() - h / 2, r.centerX() + w / 2, r.centerY() + h / 2)
                c.drawBitmap(b, null, dst, bmpPaint)
            }
            inkBase?.let { c.drawBitmap(it, null, r, bmpPaint) }
            layer?.let { c.drawBitmap(it, r.left, r.top, null) }
            textPaint.textSize = textSizePx()
            notebook.current?.texts?.forEach { n ->
                if (editActive && n === editNote) return@forEach
                val b = textBounds(n, r)
                fill.color = if (n.color == style.bg) style.fg else style.bg
                c.drawRect(b, fill)
                textPaint.color = n.color
                c.drawText(n.text, b.left + u, b.top + u - textPaint.ascent(), textPaint)
            }
            // page outline last, so the 4:3 box is visible when letterboxed
            fill.color = NotebookPalette.mix(style.fg, style.bg, 1, 2)
            val t = max(1f, u / 2)
            c.drawRect(r.left - t, r.top - t, r.right + t, r.top, fill); c.drawRect(r.left - t, r.bottom, r.right + t, r.bottom + t, fill)
            c.drawRect(r.left - t, r.top, r.left, r.bottom, fill); c.drawRect(r.right, r.top, r.right + t, r.bottom, fill)
            if (notebook.current == null) {
                textPaint.color = style.fg; textPaint.textSize = 18f * d
                val s = if (editor) "" else "TAP + TO ADD A PAGE"
                c.drawText(s, r.centerX() - textPaint.measureText(s) / 2, r.centerY(), textPaint)
            }
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            parent?.requestDisallowInterceptTouchEvent(true)
            if (!editor) { browseTouch(e); return true }
            when (tool) {
                Tool.PEN, Tool.ERASE -> ink(e)
                Tool.TEXT -> text(e)
            }
            return true
        }

        /** Browse mode: tap opens the editor, a horizontal swipe flips, a long press opens the page menu. */
        private fun browseTouch(e: MotionEvent) {
            val slop = 12 * d
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; moved = false; longPressed = false; handler.postDelayed(longPress, 650) }
                MotionEvent.ACTION_MOVE -> if (abs(e.x - downX) > slop || abs(e.y - downY) > slop) { moved = true; handler.removeCallbacks(longPress) }
                MotionEvent.ACTION_CANCEL -> handler.removeCallbacks(longPress)
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(longPress)
                    if (longPressed) return
                    val dx = e.x - downX
                    if (abs(dx) > width * 0.15f && abs(dx) > abs(e.y - downY)) flip(if (dx < 0) 1 else -1)
                    else if (!moved) enterEdit()
                }
            }
        }

        private fun norm(x: Float, y: Float, r: RectF) = floatArrayOf(((x - r.left) / r.width()).coerceIn(0f, 1f), ((y - r.top) / r.height()).coerceIn(0f, 1f))

        private fun ink(e: MotionEvent) {
            val r = pageRect()
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    commitEdit()
                    ensurePage()
                    val s = Stroke(palette[colorIdx], sizeIdx, tool == Tool.ERASE, emptyList())
                    curStroke = s
                    val pts = mutableListOf<Float>(); cur = pts
                    val p = norm(e.x, e.y, r); pts.add(p[0]); pts.add(p[1])
                    layerCanvas?.let { drawSegment(it, s.copy(points = pts.toList()), 0) }
                }
                MotionEvent.ACTION_MOVE -> {
                    val pts = cur ?: return; val s = curStroke ?: return
                    val before = pts.size / 2
                    for (i in 0 until e.historySize) { val p = norm(e.getHistoricalX(i), e.getHistoricalY(i), r); pts.add(p[0]); pts.add(p[1]) }
                    val p = norm(e.x, e.y, r); pts.add(p[0]); pts.add(p[1])
                    layerCanvas?.let { drawSegment(it, s.copy(points = pts.toList()), before) }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val pts = cur; val s = curStroke
                    cur = null; curStroke = null
                    if (pts != null && s != null) { notebook.current?.addStroke(s.copy(points = pts.toList())); changed() }
                }
            }
            invalidate()
        }

        private fun text(e: MotionEvent) {
            val r = pageRect()
            val slop = 8 * d
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.x; downY = e.y; moved = false
                    dragNote = notebook.current?.texts?.lastOrNull { textBounds(it, r).contains(e.x, e.y) }
                    dragNote?.let { grabDx = e.x - (r.left + it.x * r.width()); grabDy = e.y - (r.top + it.y * r.height()) }
                }
                MotionEvent.ACTION_MOVE -> dragNote?.let {
                    if (moved || abs(e.x - downX) > slop || abs(e.y - downY) > slop) {
                        moved = true
                        val p = norm(e.x - grabDx, e.y - grabDy, r)
                        it.x = p[0].coerceAtMost(0.95f); it.y = p[1].coerceAtMost(0.93f)
                        invalidate()
                    }
                }
                MotionEvent.ACTION_UP -> {
                    val n = dragNote; dragNote = null
                    if (n != null) { if (moved) changed() else beginEdit(n, n.x, n.y) }
                    else if (abs(e.x - downX) <= slop && abs(e.y - downY) <= slop && r.contains(e.x, e.y)) {
                        ensurePage()
                        val p = norm(e.x, e.y, r)
                        beginEdit(null, p[0].coerceAtMost(0.8f), p[1].coerceAtMost(0.93f))
                    }
                }
                MotionEvent.ACTION_CANCEL -> dragNote = null
            }
        }
    }

    /** A row of colour squares from the game's palette. */
    private inner class SwatchStrip(context: Context) : View(context) {
        private val p = Paint(0)
        override fun onDraw(c: Canvas) {
            val n = palette.size
            val cell = width.toFloat() / n
            val u = style.unit.toFloat()
            for (i in 0 until n) {
                p.color = style.fg; c.drawRect(i * cell + u / 2, 0f, (i + 1) * cell - u / 2, height.toFloat(), p)
                val inset = if (i == colorIdx) u * 2 else u
                p.color = palette[i]; c.drawRect(i * cell + u / 2 + inset, inset, (i + 1) * cell - u / 2 - inset, height - inset, p)
                if (i == colorIdx) { p.color = style.bg; c.drawRect(i * cell + u / 2 + inset, inset, i * cell + u / 2 + inset + u, inset + u, p) }
            }
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_MOVE) {
                colorIdx = (e.x / width * palette.size).toInt().coerceIn(0, palette.size - 1)
                edit?.setTextColor(palette[colorIdx])
                invalidate()
            }
            return true
        }
    }

    companion object {
        /** Pen widths as a fraction of page width. The eraser is three times wider. */
        val SIZES = floatArrayOf(0.004f, 0.009f, 0.02f)
    }
}
