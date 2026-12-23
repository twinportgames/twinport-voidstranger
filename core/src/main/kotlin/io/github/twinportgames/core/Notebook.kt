package io.github.twinportgames.core

import org.json.JSONArray
import org.json.JSONObject

/** One finger-drawn line on a page. Points are normalised page coordinates, flat x,y pairs. [size] indexes pen sizes. */
data class Stroke(val color: Int, val size: Int, val erase: Boolean, val points: List<Float>)

/** A text note placed on a page at normalised ([x], [y]), its top-left corner. */
class TextNote(var x: Float, var y: Float, var text: String, var color: Int)

/**
 * One notebook page: layers (snapshot PNG, legacy ink PNG, vector ink [strokes], [texts]) plus the
 * [tag] it was given when created. The tag is only ever set from what the game showed at that
 * moment (ADR 0012). The redo stack is not persisted.
 */
class NotebookPage(val id: String, val tag: String?, val createdAt: Long) {
    /** `<id>.snap.png` exists: the top-screen snapshot used as the background. */
    var hasSnapshot = false
    /** `<id>.ink.png` exists: ink from an old per-level notepad file, drawn under the strokes. */
    var hasInkBase = false
    /** Made by the native-style notebook: strokes and notes are normalised to the whole 224 x 128 page. Older pages were drawn on a 4:3 page and stay that way. */
    var native = false
    val strokes = mutableListOf<Stroke>()
    val texts = mutableListOf<TextNote>()
    /** One undoable step: strokes (pen, eraser) and text notes share this stack, so undo takes back whatever was done last. */
    private class Step(val undo: () -> Unit, val redo: () -> Unit)
    private val history = mutableListOf<Step>()
    private val redoStack = mutableListOf<Step>()

    val snapshotFile get() = "$id.snap.png"
    val inkFile get() = "$id.ink.png"

    /** Strokes and notes loaded from disk have no steps; they are taken back newest stroke first, then notes. */
    val canUndo get() = history.isNotEmpty() || strokes.isNotEmpty() || texts.isNotEmpty()
    val canRedo get() = redoStack.isNotEmpty()

    private fun record(step: Step) { history.add(step); redoStack.clear() }

    fun addStroke(s: Stroke) {
        strokes.add(s)
        record(Step({ strokes.remove(s) }, { strokes.add(s) }))
    }

    /** Puts a new text note on the page as one undoable step. */
    fun addNote(n: TextNote) {
        texts.add(n)
        record(Step({ texts.remove(n) }, { texts.add(n) }))
    }

    /** Changes the text of [n] as one undoable step. */
    fun editNote(n: TextNote, text: String) {
        val old = n.text
        if (old == text) return
        n.text = text
        record(Step({ n.text = old }, { n.text = text }))
    }

    /** Removes [n] as one undoable step; it comes back in its old place on undo. */
    fun removeNote(n: TextNote) {
        val at = texts.indexOf(n)
        if (at < 0) return
        texts.removeAt(at)
        record(Step({ texts.add(at.coerceAtMost(texts.size), n) }, { texts.remove(n) }))
    }

    fun undo(): Boolean {
        val step = history.removeLastOrNull() ?: loadedStep() ?: return false
        step.undo()
        redoStack.add(step)
        return true
    }

    /** A step for the newest stroke, else the newest note, that came from disk. */
    private fun loadedStep(): Step? {
        val s = strokes.lastOrNull()
        if (s != null) return Step({ strokes.remove(s) }, { strokes.add(s) })
        val n = texts.lastOrNull() ?: return null
        return Step({ texts.remove(n) }, { texts.add(n) })
    }

    fun redo(): Boolean {
        val step = redoStack.removeLastOrNull() ?: return false
        step.redo()
        history.add(step)
        return true
    }

    val isBlank get() = !hasSnapshot && !hasInkBase && strokes.isEmpty() && texts.isEmpty()
}

/** One notebook per game: an ordered list of pages and the page being shown. */
class Notebook(private val idSource: () -> String = { java.util.UUID.randomUUID().toString().take(8) },
               private val clock: () -> Long = { System.currentTimeMillis() }) {
    val pages = mutableListOf<NotebookPage>()
    var index = 0
        private set

    /** A fresh page ID for code that builds pages itself (migration). */
    fun newPageId(): String = idSource()

    val current: NotebookPage? get() = pages.getOrNull(index)

    /** "3 / 12", or "0 / 0" for an empty notebook. */
    val indicator: String get() = if (pages.isEmpty()) "0 / 0" else "${index + 1} / ${pages.size}"

    /** Adds a page after the current one and shows it. [tag] must be null unless the game shows it now. */
    fun addPage(tag: String?): NotebookPage {
        val p = NotebookPage(newPageId(), tag, clock())
        val at = if (pages.isEmpty()) 0 else index + 1
        held = null
        pages.add(at, p)
        index = at
        return p
    }

    /** The page deleted last and the slot it left, held for [undoDelete] until the next notebook change. Not persisted. */
    private var held: NotebookPage? = null
    private var heldSlot = 0
    val canUndoDelete get() = held != null
    /** The held page, so the file clean-up can keep its layers. */
    val heldPage: NotebookPage? get() = held

    /** Drops the held page; its layer files are then orphans again. Call on every notebook change and when the game closes. */
    fun expireUndo() { held = null }

    /**
     * Deletes the current page. The page that takes its place (or the new last page) becomes current.
     * With [keepForUndo] the page and its slot are held for [undoDelete] (a held page from before is dropped).
     */
    fun deleteCurrent(keepForUndo: Boolean = false): NotebookPage? {
        if (pages.isEmpty()) return null
        val slot = index
        val gone = pages.removeAt(index)
        held = if (keepForUndo) gone else null
        heldSlot = slot
        index = index.coerceAtMost(pages.size - 1).coerceAtLeast(0)
        return gone
    }

    /** Puts the held page back in its old slot, with its ink, notes and undo steps, and shows it. Null if nothing is held. */
    fun undoDelete(): NotebookPage? {
        val p = held ?: return null
        held = null
        val at = heldSlot.coerceIn(0, pages.size)
        pages.add(at, p)
        index = at
        return p
    }

    /** Moves the current page one place by [delta] (-1 earlier, +1 later). False at either end. */
    fun moveCurrent(delta: Int): Boolean {
        val to = index + delta
        if (pages.isEmpty() || to !in pages.indices) return false
        held = null
        pages.add(to, pages.removeAt(index))
        index = to
        return true
    }

    /** Flips to the previous (-1) or next (+1) page. Stops at the ends. */
    fun flip(delta: Int): Boolean {
        val to = index + delta
        if (to !in pages.indices) return false
        index = to
        return true
    }

    fun select(i: Int) { if (i in pages.indices) index = i }

    /** PNG layer file names that pages use. Anything else of that kind in the folder is an orphan. */
    fun referencedFiles(): Set<String> = buildSet {
        for (p in pages + listOfNotNull(held)) { if (p.hasSnapshot) add(p.snapshotFile); if (p.hasInkBase) add(p.inkFile) }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("version", VERSION)
        put("current", index)
        put("pages", JSONArray().also { arr ->
            for (p in pages) arr.put(JSONObject().apply {
                put("id", p.id)
                if (p.tag != null) put("tag", p.tag)
                put("created", p.createdAt)
                put("snapshot", p.hasSnapshot)
                put("inkBase", p.hasInkBase)
                if (p.native) put("native", true)
                put("strokes", JSONArray().also { sa ->
                    for (s in p.strokes) sa.put(JSONObject().apply {
                        put("c", s.color); put("s", s.size); put("e", s.erase)
                        put("p", JSONArray().also { pa -> s.points.forEach { f -> pa.put(Math.round(f * 10000) / 10000.0) } })
                    })
                })
                put("texts", JSONArray().also { ta ->
                    for (t in p.texts) ta.put(JSONObject().apply { put("x", t.x.toDouble()); put("y", t.y.toDouble()); put("t", t.text); put("c", t.color) })
                })
            })
        })
    }

    companion object {
        const val VERSION = 1

        /** Reads a notebook. Throws on malformed JSON; the caller decides what to do with the file. */
        fun fromJson(json: String, newId: () -> String = { java.util.UUID.randomUUID().toString().take(8) },
                     clock: () -> Long = { System.currentTimeMillis() }): Notebook {
            val o = JSONObject(json)
            val nb = Notebook(newId, clock)
            val arr = o.optJSONArray("pages") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val po = arr.getJSONObject(i)
                val p = NotebookPage(po.getString("id"), if (po.has("tag")) po.getString("tag") else null, po.optLong("created"))
                p.hasSnapshot = po.optBoolean("snapshot")
                p.hasInkBase = po.optBoolean("inkBase")
                p.native = po.optBoolean("native")
                val sa = po.optJSONArray("strokes") ?: JSONArray()
                for (j in 0 until sa.length()) {
                    val so = sa.getJSONObject(j)
                    val pa = so.getJSONArray("p")
                    p.strokes.add(Stroke(so.getInt("c"), so.optInt("s"), so.optBoolean("e"), List(pa.length() / 2 * 2) { pa.getDouble(it).toFloat() }))
                }
                val ta = po.optJSONArray("texts") ?: JSONArray()
                for (j in 0 until ta.length()) {
                    val to = ta.getJSONObject(j)
                    p.texts.add(TextNote(to.getDouble("x").toFloat(), to.getDouble("y").toFloat(), to.getString("t"), to.getInt("c")))
                }
                nb.pages.add(p)
            }
            nb.select(o.optInt("current"))
            return nb
        }
    }
}
