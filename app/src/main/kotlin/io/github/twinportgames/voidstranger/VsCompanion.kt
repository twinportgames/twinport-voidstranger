package io.github.twinportgames.voidstranger

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import io.github.twinportgames.core.DeleteConfirm
import io.github.twinportgames.core.Hit
import io.github.twinportgames.core.NativeBitmap
import io.github.twinportgames.core.NativeImage
import io.github.twinportgames.core.NativeView
import io.github.twinportgames.core.Notebook
import io.github.twinportgames.core.NotebookPage
import io.github.twinportgames.core.NotebookPalette
import io.github.twinportgames.core.NotebookStore
import io.github.twinportgames.core.PageRender
import io.github.twinportgames.core.Shades
import io.github.twinportgames.core.Stroke
import io.github.twinportgames.core.TextNote
import io.github.twinportgames.core.drawCentered
import io.github.twinportgames.core.drawRight
import io.github.twinportgames.voidstranger.engine.RunnerSnapshot
import java.io.File
import java.util.concurrent.Executors

/** What the companion screen may ask of the game activity. */
interface CompanionHost {
    /** True on the roomy companion screen (the game's HUD row is moved here), false in the narrow single-screen drawer. */
    val wide: Boolean
    fun notesDir(): File
    fun dataWinPath(): String?
    fun fpsEnabled(): Boolean
    /**
     * The game picture as the player sees it, at its own pixel size: 224 x 144, the playfield with the HUD row below it (the row is
     * blank while the HUD is on the companion screen). A 224 x 128 picture is taken as the playfield alone. Null on failure.
     */
    fun captureGame(onResult: (NativeImage?) -> Unit)
    /**
     * Typing mode of the companion window (twinport-companion-focus): on while a note is typed, off on done, Back or a tap outside.
     * Returns false when there is no companion window (the single-screen drawer), so the caller shows the keyboard itself.
     */
    fun setTextEntry(on: Boolean, editor: View?): Boolean
    /**
     * The WRITE tool was selected (true) or left (false) on the companion window: armed, the window is focusable, so the tap on the
     * page that starts a note moves the system's display focus to the companion's screen and the keyboard comes up at that tap
     * (twinport-companion-focus, TextEntry). Does nothing in the single-screen drawer.
     */
    fun armTextEntry(on: Boolean)
}

/** When the typing mode of the companion window changes. Pure, so the lifecycle of the notebook's WRITE tool is tested on the JVM. */
object TextEntryRules {
    /** A touch that lands on anything but the page while the WRITE tool is on ends the note; a tap on the page starts or moves one. */
    fun touchCommits(editActive: Boolean, onPageWithWriteTool: Boolean): Boolean = editActive && !onPageWithWriteTool

    /** The typing mode to switch to, or null if it stays as it is (a tap on another note moves the editor without toggling the keyboard). */
    fun entryChange(wasOn: Boolean, nowOn: Boolean): Boolean? = if (wasOn == nowOn) null else nowOn

    /** The companion window is armed for text while the WRITE tool is selected in the notebook's edit mode, on the companion screen only. */
    fun armed(onCompanionWindow: Boolean, editMode: Boolean, writeTool: Boolean): Boolean = onCompanionWindow && editMode && writeTool
}

/** The note's edit view. Back while the keyboard is up goes to the keyboard first; this sees it before the keyboard does and ends the note instead. */
private class NoteEdit(context: Context) : EditText(context) {
    var onBack: (() -> Unit)? = null
    private val backPress = io.github.twinportgames.core.ConfirmPress() // only a Back press that started here ends the note
    override fun onKeyPreIme(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_DOWN) backPress.down(event.repeatCount)
        if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP && onBack != null) {
            if (backPress.up(event.isCanceled)) onBack?.invoke()
            return true
        }
        return super.onKeyPreIme(keyCode, event)
    }
}

/**
 * The companion screen in Void Stranger's own style (ADR 0012): one 256 x 192 canvas drawn in the game's pixels and font, scaled by
 * a whole number. On the second display it carries the game's HUD row (VOID, locusts, floor), moved off the main picture: the
 * pixels are the game's own, captured by the engine (patch 0012). It shows the paged notebook (a page is the 224 x 128 playfield, a
 * SHOT is one to one), PAUSE and the FPS counter. It shows nothing the game's HUD is not showing (title, menus and cutscenes
 * leave the HUD row blank and pages get no floor tag). Room names are never read.
 * Touch only (ADR 0015); the one exception is the soft keyboard while a note is typed.
 */
class VsCompanion(context: Context, private val host: CompanionHost) {
    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var shades = Shades.MONO
    private var paletteKey = ""
    private var look = Look.load(host.dataWinPath(), shades)
    private val notebook: Notebook = NotebookStore.load(host.notesDir())
    private var closed = false

    private var floor = -1
    private var hudShown = false
    /** The game's HUD exists right now, on either screen: only then does a SHOT get a floor label. */
    private var hudExists = false
    private var hudImage: NativeImage? = null
    private var fps = 0
    private var drawerOpen = false

    private enum class Mode { BROWSE, EDIT }
    private enum class Tool { PEN, ERASER, WRITE }
    private var mode = Mode.BROWSE
    private var tool = Tool.PEN
    private var colorIdx = 0
    private var pageMenu = false
    private val confirm = DeleteConfirm()
    private var flashText: String? = null
    private var pressed: String? = null

    private var snap: NativeImage? = null
    private var inkBase: NativeImage? = null
    private var live: MutableList<Float>? = null

    // text editing
    private val edit = NoteEdit(context)
    /** The companion window holds the keyboard (dual-screen); false in the drawer, where the activity's own window does. */
    private var entryViaWindow = false
    private var editActive = false
    /** The companion window is focusable for the WRITE tool (see [CompanionHost.armTextEntry]). */
    private var entryArmed = false
    private var editNote: TextNote? = null
    private var editAt = floatArrayOf(0f, 0f)

    /** Called when the palette of the game changed. */
    var onStyleChanged: ((Shades) -> Unit)? = null

    private val nativeView = NativeView(context, Screens.COMP_W, Screens.COMP_H) { bm -> draw(bm) }
    private val root = FrameLayout(context)
    val view: View get() = root

    init {
        edit.apply {
            setSingleLine(false); imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
            alpha = 0.02f; visibility = View.GONE
            onBack = { commitEdit(); nativeView.redraw() }
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) { nativeView.redraw() }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }
        root.addView(nativeView, FrameLayout.LayoutParams(-1, -1))
        root.addView(edit, FrameLayout.LayoutParams(4, 4))
        nativeView.onTouch = ::touch
        // The first render is in the init block at the end of the class, after every property below has its value.
    }

    // ---- snapshot from the runner (about every 150 ms) ----

    fun onSnapshot(s: RunnerSnapshot) {
        val sh = Shades.fromPalette(s.palette)
        val key = s.palette.joinToString(",")
        var dirty = false
        if (key != paletteKey && sh != null) { paletteKey = key; shades = sh; look = Look.load(host.dataWinPath(), shades); onStyleChanged?.invoke(sh); dirty = true }
        // Nothing is shown unless the game's own HUD exists right now (ADR 0012): not at the title, in menus or in cutscenes.
        val hud = VsProbes.hudVisible(s.presence)
        val raw = if (hud) s.probeValues.getOrNull(VsProbes.FLOOR) ?: Double.NaN else Double.NaN
        val newFloor = if (raw.isNaN() || raw < 0) -1 else raw.toInt()
        // The host reads the surface back bottom row first: the HUD row (the picture's last 16 rows) is rows 0..15, upside down.
        val img = if (hud && host.wide) s.hud?.let(NativeImage::fromHostRgba)?.let { if (it.h >= 16) NativeImage(it.w, 16, IntArray(it.w * 16) { i -> it.pixels[(15 - i / it.w) * it.w + i % it.w] }) else null } else null
        val hudKey = hud && host.wide
        if (newFloor != floor || hudKey != hudShown || fps != s.fps || img?.pixels?.contentHashCode() != hudImage?.pixels?.contentHashCode()) dirty = true
        floor = newFloor; hudShown = hudKey; hudExists = hud; hudImage = img; fps = s.fps
        if (dirty && !closed) nativeView.redraw()
    }

    /** True while a note is being typed: soft-keyboard keys must not reach the game. */
    val isTextEditing: Boolean get() = editActive

    fun setDrawerOpen(open: Boolean) { drawerOpen = open }

    private fun floorTag(): String? = if (floor >= 0) "B%03d".format(floor) else null

    // ---- notebook ----

    private fun page(): NotebookPage? = notebook.current

    private fun ensurePage(): NotebookPage = notebook.current ?: addPage()

    private fun addPage(): NotebookPage {
        commitEdit()
        val p = notebook.addPage(floorTag()); p.native = true
        loadLayers(); changed(); return p
    }

    private fun loadLayers() {
        val p = page()
        snap = if (p != null && p.hasSnapshot) readImage(File(host.notesDir(), p.snapshotFile)) else null
        inkBase = if (p != null && p.hasInkBase) readImage(File(host.notesDir(), p.inkFile)) else null
    }

    private fun readImage(f: File): NativeImage? {
        val b = BitmapFactory.decodeFile(f.path) ?: return null
        val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        val out = NativeImage(b.width, b.height, px); b.recycle(); return out
    }

    private fun flip(d: Int) { commitEdit(); pageMenu = false; if (notebook.flip(d)) { loadLayers(); changed() } }

    private fun deletePage() {
        notebook.deleteCurrent(keepForUndo = true) ?: return
        pageMenu = false
        loadLayers(); changed(); flash("PAGE DELETED")
    }

    private fun undoDelete() {
        notebook.undoDelete() ?: return
        loadLayers(); changed(); flash("PAGE RESTORED")
    }

    /** Ink, a note, a SHOT or an undo step is a notebook change: the held page is let go and the next save cleans up its layers. */
    private fun edited() { notebook.expireUndo() }

    private fun flash(msg: String) { flashText = msg; nativeView.redraw(); handler.postDelayed({ flashText = null; if (!closed) nativeView.redraw() }, 1500) }

    /** The debounced save writes the notebook as it stands and leaves the open note alone: ending it here closed a note the user had just opened. */
    private val saveRun = Runnable { persist() }
    private fun changed() { nativeView.redraw(); handler.removeCallbacks(saveRun); handler.postDelayed(saveRun, 600) }

    fun save() {
        if (closed) return
        commitEdit()
        persist()
    }

    private fun persist() {
        if (closed) return
        handler.removeCallbacks(saveRun)
        val json = notebook.toJson().toString(); val ref = notebook.referencedFiles()
        io.execute { try { NotebookStore.write(host.notesDir(), json, ref) } catch (_: Exception) {} }
    }

    fun close() {
        if (closed) return
        notebook.expireUndo(); save(); closed = true
        syncArmed()
        handler.removeCallbacksAndMessages(null)
        io.shutdown()
    }

    // ---- SHOT ----

    /**
     * The floor label goes onto the picture as it is taken, so older shots stay as they are. It is the game's own HUD row pixels, not
     * the probed number: a floor the game masks is masked here too, and with no HUD there is no label (see [ShotStamp]).
     */
    private fun shot() {
        commitEdit()
        val p = ensurePage()
        val hudNow = hudExists
        val rowOnCompanion = if (hudShown) hudImage?.let { NativeImage(it.w, it.h, IntArray(it.pixels.size) { i -> shades.map(it.pixels[i]) }) } else null
        host.captureGame { picture ->
            val img = picture?.let { pic ->
                val (field, rowInPicture) = ShotStamp.split(pic)
                val row = if (!hudNow) null else rowOnCompanion ?: if (!host.wide) rowInPicture else null
                ShotStamp.stamp(field, row?.let(ShotStamp::floorLabel))
            }
            if (closed) return@captureGame
            if (img == null) { flash("SHOT FAILED"); return@captureGame }
            p.hasSnapshot = true; edited()
            val bmp = Bitmap.createBitmap(img.pixels, img.w, img.h, Bitmap.Config.ARGB_8888)
            io.execute { try { File(host.notesDir(), p.snapshotFile).also { host.notesDir().mkdirs() }.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } } catch (_: Exception) {} }
            if (page() === p) snap = img
            flash("SHOT"); changed()
        }
    }

    // ---- text ----

    private fun beginEdit(note: TextNote?, nx: Float, ny: Float) {
        val wasActive = editActive
        commitEdit(keepEntry = true) // moving to another note keeps the keyboard up: no off and on
        editActive = true; editNote = note; editAt = floatArrayOf(nx, ny)
        edit.setText(note?.text ?: ""); edit.visibility = View.VISIBLE // visible first: the typing mode posts requestFocus on it
        edit.requestFocus(); edit.setSelection(edit.text.length)
        if (TextEntryRules.entryChange(wasActive, true) == true) entryOn()
        nativeView.redraw()
    }

    /** Keeps the companion window armed exactly while the WRITE tool is selected; called after every tap and when the companion closes. */
    private fun syncArmed() {
        val want = !closed && TextEntryRules.armed(host.wide, mode == Mode.EDIT, tool == Tool.WRITE)
        if (want != entryArmed) { entryArmed = want; host.armTextEntry(want) }
    }

    private fun entryOn() {
        entryViaWindow = host.wide && host.setTextEntry(true, edit)
        if (!entryViaWindow) (edit.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun entryOff() {
        if (entryViaWindow) { entryViaWindow = false; host.setTextEntry(false, null) }
        else (edit.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(edit.windowToken, 0)
    }

    private fun commitEdit(keepEntry: Boolean = false) {
        if (!editActive) return
        editActive = false
        val txt = edit.text.toString().trim()
        val note = editNote
        edit.visibility = View.GONE
        if (!keepEntry) entryOff()
        val p = page()
        if (p != null) {
            if (note != null || txt.isNotEmpty()) edited()
            if (note != null) { if (txt.isEmpty()) p.removeNote(note) else p.editNote(note, txt) }
            else if (txt.isNotEmpty()) p.addNote(TextNote(editAt[0], editAt[1], txt, inkColors()[colorIdx.coerceAtMost(inkColors().size - 1)]))
        }
        editNote = null; changed()
    }

    private fun noteAt(p: NotebookPage, x: Int, y: Int): TextNote? = p.texts.lastOrNull { n ->
        val at = PageRender.toPage(p, n.x, n.y)
        x in at[0] - 1..at[0] + look.font.width(n.text) + 2 && y in at[1]..at[1] + look.font.lineHeight * (n.text.count { it == '\n' } + 1) + 1
    }

    private fun inkColors(): List<Int> = NotebookPalette.derive(shades.bg, shades.ink)

    // ---- layout (canvas pixels) ----

    /**
     * A getter, like [pageY] and [rowY], so it has no field to initialise. As a stored property declared below the first render it
     * still read 0 on that render: the page drew flush left on the companion's first frame and jumped into place on the next redraw.
     */
    private val pageX get() = PAGE_X
    /** With the FPS bar off the page and the buttons move down a little, so the screen keeps an even margin. */
    private val pageY get() = if (host.fpsEnabled()) 20 else 24
    private val rowY get() = if (host.fpsEnabled()) 153 else 162
    private fun pageRect() = Hit(pageX, pageY, PageRender.W, PageRender.H, "page")

    private fun hits(): List<Hit> = buildList {
        add(pageRect())
        if (mode == Mode.BROWSE) {
            add(Hit(0, 64, 16, 40, "left")); add(Hit(240, 64, 16, 40, "right"))
            if (pageMenu) { for (i in 0 until 4) add(Hit(MENU_X[i], rowY - 1, MENU_W[i], PageMenuRules.MENU_HIT_H, "pm$i")) }
            else if (!confirm.isOpen) {
                add(Hit(16, rowY, 40, 18, "add")); add(Hit(72, rowY, 112, 18, "label"))
                if (notebook.canUndoDelete) add(Hit(192, rowY, 48, 18, "undo"))
            }
        } else {
            for (i in 0 until 5) add(Hit(2 + i * 51, rowY, 48, 18, "tb$i"))
            add(Hit(0, 28, 16, 20, "pen")); add(Hit(0, 52, 16, 16, "eraser"))
            for (i in 0 until 4) add(Hit(241, 28 + i * 14, 15, 14, "sw$i"))
        }
    }

    private fun idAt(x: Int, y: Int): String? = hits().lastOrNull { it.contains(x, y) }?.id

    // ---- drawing ----

    private fun draw(bm: NativeBitmap) {
        val s = shades; val f = look.font
        bm.clear(s.bg)
        if (hudShown) {
            bm.rect(0, 0, Screens.COMP_W, 16, s.ink)
            hudImage?.let { bm.blit(it, 16, 0, s) }
        }
        val p = page()
        val editing = editActive
        val pg = PageRender.render(
            p, snap, inkBase, f, s,
            live = live?.let { Stroke(strokeColor(), strokeSize(), tool == Tool.ERASER, it.toList()) },
            editNote = if (editing) editNote else null, editAt = if (editing && editNote == null) editAt else null,
            editText = if (editing) edit.text.toString() else null, editColor = inkColors()[colorIdx.coerceAtMost(inkColors().size - 1)],
        )
        bm.blit(pg, pageX, pageY)
        bm.frame(pageX - 1, pageY - 1, PageRender.W + 2, PageRender.H + 2, s.dim)
        if (p == null) f.drawCentered(bm, pageX + PageRender.W / 2, pageY + 52, if (mode == Mode.BROWSE) "no pages: tap +" else "tap DRAW or WRITE", s.dim)
        if (mode == Mode.BROWSE) drawBrowse(bm, p) else drawEdit(bm, p)
        // The FPS counter, only when switched on in the launcher: a bar in the style of the HUD row, closing the screen at the bottom.
        if (host.fpsEnabled()) { bm.rect(0, 176, Screens.COMP_W, 16, s.ink); f.drawCentered(bm, 128, 176, "$fps fps", s.bg) }
        if (confirm.isOpen) drawConfirm(bm)
        flashText?.let { bm.rect(pageX, pageY + PageRender.H - 18, f.width(it) + 8, 18, s.ink); f.draw(bm, pageX + 4, pageY + PageRender.H - 17, it, s.bg) }
    }

    private fun strokeColor() = inkColors()[colorIdx.coerceAtMost(inkColors().size - 1)]
    private fun strokeSize() = if (tool == Tool.ERASER) PageRender.ERASER else PageRender.PEN

    private fun button(bm: NativeBitmap, box: Hit, label: String, on: Boolean = false, enabled: Boolean = true) {
        val s = shades; val f = look.font
        val down = pressed == box.id
        val fg: Int
        if (on || down) { bm.rect(box.x, box.y, box.w, box.h, s.ink); fg = s.bg }
        else { bm.brackets(box.x, box.y, box.w, box.h, s.dim, 5); fg = if (enabled) s.ink else s.dim }
        if (label == "+") Screens.plus(bm, box.x + box.w / 2, box.y + box.h / 2, fg)
        else f.drawCentered(bm, box.x + box.w / 2, box.y + 2, label, fg)
    }

    private fun drawBrowse(bm: NativeBitmap, p: NotebookPage?) {
        val s = shades; val f = look.font
        look.art?.arrowLeft?.let { bm.blit(it, 0, 76, s) }; look.art?.arrowRight?.let { bm.blit(it, 240, 76, s) }
        if (pageMenu) {
            val labels = listOf("MOVE <", "MOVE >", "DELETE PAGE", "BACK")
            val n = notebook.pages.size
            for (i in 0 until 4) button(bm, Hit(MENU_X[i], rowY, MENU_W[i], 18, "pm$i"), labels[i], enabled = i > 1 || PageMenuRules.canMove(notebook.index, n, if (i == 0) -1 else 1))
            // The menu takes the whole row, so the page counter moves onto the page's bottom edge and follows every MOVE press.
            val at = PageMenuRules.positionText(notebook.index, n); val bw = f.width(at) + 8
            bm.rect(pageX + (PageRender.W - bw) / 2, pageY + PageRender.H - 18, bw, 18, s.ink); f.drawCentered(bm, pageX + PageRender.W / 2, pageY + PageRender.H - 17, at, s.bg)
            return
        }
        if (confirm.isOpen) { f.drawCentered(bm, 128, rowY + 2, PageMenuRules.positionText(notebook.index, notebook.pages.size), s.dim); return }
        button(bm, Hit(16, rowY, 40, 18, "add"), "+")
        // "page N/M" opens the page menu, so it is a button like the others
        if (p == null) f.drawCentered(bm, 128, rowY + 2, "no pages", s.ink)
        else button(bm, Hit(72, rowY, 112, 18, "label"), PageMenuRules.positionText(notebook.index, notebook.pages.size))
        if (notebook.canUndoDelete) button(bm, Hit(192, rowY, 48, 18, "undo"), "UNDO")
        else p?.tag?.let { f.drawRight(bm, 240, rowY + 2, it, s.dim) }
    }

    /** "DELETE THIS PAGE?" on the page: NO filled (the default), YES in plain brackets. Geometry is [DeleteConfirm]'s. */
    private fun drawConfirm(bm: NativeBitmap) {
        val s = shades; val f = look.font; val b = DeleteConfirm.box(pageY)
        bm.rect(b.x, b.y, b.w, b.h, s.bg); bm.frame(b.x, b.y, b.w, b.h, s.mid)
        f.drawCentered(bm, 128, b.y + 9, "DELETE THIS PAGE?", s.ink)
        button(bm, DeleteConfirm.yes(pageY), "YES")
        button(bm, DeleteConfirm.no(pageY), "NO", on = true)
    }

    private fun drawEdit(bm: NativeBitmap, p: NotebookPage?) {
        val s = shades
        val labels = listOf("WRITE", "SHOT", "DRAW", "UNDO", "DONE")
        for (i in 0 until 5) {
            val on = (i == 0 && tool == Tool.WRITE) || (i == 2 && tool != Tool.WRITE)
            button(bm, Hit(2 + i * 51, rowY, 48, 18, "tb$i"), labels[i], on = on, enabled = i != 3 || p?.canUndo == true)
        }
        // pen and eraser: our own pixels in the margin, in the game's shades
        val penOn = tool == Tool.PEN; val erOn = tool == Tool.ERASER
        for (k in 0 until 7) { bm.put(3 + k, 45 - k, s.ink); bm.put(4 + k, 45 - k, s.ink) }
        bm.put(2, 46, s.mid); bm.put(3, 46, s.mid); bm.put(2, 47, s.mid)
        if (penOn) bm.brackets(0, 30, 15, 18, s.ink, 4)
        bm.rect(3, 56, 9, 7, s.mid); bm.rect(3, 59, 9, 1, s.dim); bm.frame(3, 56, 9, 7, s.mid)
        if (erOn) bm.brackets(0, 52, 15, 16, s.ink, 4)
        val cols = inkColors()
        for (i in 0 until 4) {
            val c = cols.getOrNull(i) ?: continue
            bm.rect(243, 30 + i * 14, 10, 10, c); bm.frame(243, 30 + i * 14, 10, 10, if (c == s.bg) s.dim else s.mid)
            if (i == colorIdx) bm.brackets(241, 28 + i * 14, 14, 14, s.ink, 3)
        }
    }

    // ---- touch ----

    private fun touch(action: Int, x: Int, y: Int): Boolean {
        if (confirm.isOpen) {
            if (action == MotionEvent.ACTION_UP) {
                when (confirm.tap(x, y, pageY)) {
                    DeleteConfirm.Answer.YES -> deletePage()
                    else -> {}
                }
                nativeView.redraw()
            }
            return true
        }
        val id = idAt(x, y)
        // ink and notes on the page
        if (mode == Mode.EDIT && (tool == Tool.PEN || tool == Tool.ERASER)) {
            val p = page()
            if (action == MotionEvent.ACTION_DOWN && id == "page" && p != null) {
                live = mutableListOf<Float>().also { val n = PageRender.toNorm(p, x - pageX, y - pageY); it += n[0]; it += n[1] }; nativeView.redraw(); return true
            }
            if (live != null && p != null) {
                if (action == MotionEvent.ACTION_MOVE) { val n = PageRender.toNorm(p, x - pageX, y - pageY); live!!.add(n[0]); live!!.add(n[1]); nativeView.redraw(); return true }
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    val pts = live!!.toList(); live = null
                    p.addStroke(Stroke(strokeColor(), strokeSize(), tool == Tool.ERASER, pts)); edited(); changed(); return true
                }
            }
        }
        when (action) {
            MotionEvent.ACTION_DOWN -> { pressed = id; nativeView.redraw() }
            MotionEvent.ACTION_UP -> {
                val was = pressed; pressed = null
                // A tap that hits no button, or a button other than the page in WRITE, ends the note (the keyboard goes with it).
                if (TextEntryRules.touchCommits(editActive, id == "page" && mode == Mode.EDIT && tool == Tool.WRITE)) commitEdit()
                if (PageMenuRules.tapClosesMenu(pageMenu, id)) { pageMenu = false; nativeView.redraw() } // outside the menu: close it, do nothing else
                else if (id != null && id == was) tap(id, x, y) else nativeView.redraw()
            }
            MotionEvent.ACTION_CANCEL -> { pressed = null; nativeView.redraw() }
        }
        return true
    }

    private fun tap(id: String, x: Int, y: Int) {
        when (id) {
            "left" -> flip(-1)
            "right" -> flip(1)
            "add" -> addPage()
            "label" -> if (page() != null) pageMenu = true
            "undo" -> undoDelete()
            "pm0" -> { if (notebook.moveCurrent(-1)) changed() }
            "pm1" -> { if (notebook.moveCurrent(1)) changed() }
            "pm2" -> { pageMenu = false; confirm.open() }
            "pm3" -> pageMenu = false
            "page" -> if (mode == Mode.BROWSE) { ensurePage(); mode = Mode.EDIT; pageMenu = false; tool = Tool.PEN }
                else if (tool == Tool.WRITE) { val p = ensurePage(); val q = PageRender.toNorm(p, x - pageX, y - pageY); val n = noteAt(p, x - pageX, y - pageY); beginEdit(n, q[0], q[1]) }
            "tb0" -> { commitEdit(); tool = Tool.WRITE }
            "tb1" -> shot()
            "tb2" -> { commitEdit(); tool = Tool.PEN }
            "tb3" -> { commitEdit(); page()?.let { if (it.undo()) { edited(); changed() } } }
            "tb4" -> { commitEdit(); mode = Mode.BROWSE; changed() }
            "pen" -> { commitEdit(); tool = Tool.PEN }
            "eraser" -> { commitEdit(); tool = Tool.ERASER }
            else -> if (id.startsWith("sw")) colorIdx = id.substring(2).toInt()
        }
        syncArmed()
        nativeView.redraw()
    }

    // Last in the class on purpose: Kotlin runs initialisers in the order they are written, so everything draw() reads is set by now.
    init {
        loadLayers()
        nativeView.redraw()
    }

    private companion object {
        const val PAGE_X = 16
        /** The page menu: four boxes across the row (the sheet's cut, so DELETE PAGE fits). */
        val MENU_X = intArrayOf(4, 62, 120, 214)
        val MENU_W = intArrayOf(54, 54, 90, 38)
    }
}
