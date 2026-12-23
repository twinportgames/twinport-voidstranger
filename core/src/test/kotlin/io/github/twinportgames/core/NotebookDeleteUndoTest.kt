package io.github.twinportgames.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NotebookDeleteUndoTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun book(n: Int = 5): Notebook {
        var i = 0
        return Notebook({ "p${i++}" }, { 1000L }).also { b -> repeat(n) { b.addPage("B00$it").hasSnapshot = true } }
    }

    @Test fun deleteShiftsSlotsAndTagGoesWithPage() {
        val b = book(); b.select(2)
        assertEquals("3 / 5", b.indicator)
        assertEquals("B002", b.deleteCurrent(true)!!.tag)
        assertEquals("3 / 4", b.indicator)
        assertEquals("B003", b.current!!.tag)
        assertEquals(listOf("B000", "B001", "B003", "B004"), b.pages.map { it.tag })
    }

    @Test fun deletingTheOnlyPageEmptiesAndUndoBringsItBack() {
        val b = book(1)
        b.deleteCurrent(true)
        assertNull(b.current); assertEquals("0 / 0", b.indicator)
        assertTrue(b.canUndoDelete)
        assertEquals("p0", b.undoDelete()!!.id); assertEquals("1 / 1", b.indicator)
    }

    @Test fun undoRestoresSlotAndContent() {
        val b = book(); b.select(2)
        val p = b.current!!
        p.addStroke(Stroke(1, 0, false, listOf(0f, 0f, 1f, 1f))); p.addNote(TextNote(0f, 0f, "hi", 1))
        b.deleteCurrent(true)
        val back = b.undoDelete()!!
        assertSame(p, back)
        assertEquals("3 / 5", b.indicator); assertSame(p, b.current)
        assertEquals(1, back.strokes.size); assertEquals("hi", back.texts[0].text); assertEquals("B002", back.tag)
        assertTrue(back.undo())                  // its own undo steps survive
        assertTrue(back.strokes.isEmpty() || back.texts.isEmpty())
        assertFalse(b.canUndoDelete)
    }

    @Test fun undoRestoresTheLastSlotWhenTheLastPageWasDeleted() {
        val b = book(); b.select(4)
        b.deleteCurrent(true); assertEquals("4 / 4", b.indicator)
        b.undoDelete(); assertEquals("5 / 5", b.indicator); assertEquals("B004", b.current!!.tag)
    }

    @Test fun undoExpiresOnTheNextChange() {
        val changes = mapOf<String, (Notebook) -> Unit>("new page" to { it.addPage(null) }, "move" to { it.moveCurrent(1) }, "expire" to { it.expireUndo() })
        for ((name, change) in changes) {
            val b = book(); b.select(1); b.deleteCurrent(true)
            change(b)
            assertFalse(name, b.canUndoDelete); assertNull(name, b.undoDelete())
        }
        val b = book(); b.deleteCurrent(true); val first = b.heldPage
        b.deleteCurrent(true)                                   // another delete replaces the held page
        assertTrue(b.heldPage !== first)
        b.undoDelete(); assertNull(b.undoDelete())
        val c = book(); c.deleteCurrent(true); c.flip(1)        // flipping is not a change
        assertTrue(c.canUndoDelete)
    }

    @Test fun heldLayersSurviveCleanUpUntilExpiry() {
        val dir = tmp.newFolder()
        val b = book(2)
        for (p in b.pages) File(dir, p.snapshotFile).writeText("x")
        val gone = b.deleteCurrent(true)!!
        NotebookStore.write(dir, b.toJson().toString(), b.referencedFiles())
        assertTrue(File(dir, gone.snapshotFile).exists())
        b.expireUndo()
        NotebookStore.write(dir, b.toJson().toString(), b.referencedFiles())
        assertFalse(File(dir, gone.snapshotFile).exists())
        assertTrue(File(dir, b.current!!.snapshotFile).exists())
    }

    @Test fun deleteWithoutHoldKeepsNothing() {
        val b = book(); b.deleteCurrent(); assertFalse(b.canUndoDelete)
    }

    // ---- confirm box ----
    private var now = 0L
    private fun confirm() = DeleteConfirm { now }.also { now = 10_000; it.open() }
    private val py = 24

    @Test fun tapsAreIgnoredDuringTheDeadTime() {
        val c = confirm(); val yes = DeleteConfirm.yes(py)
        now += 299
        assertEquals(DeleteConfirm.Answer.IGNORED, c.tap(yes.x + 5, yes.y + 5, py)); assertTrue(c.isOpen)
        assertEquals(DeleteConfirm.Answer.IGNORED, c.tap(0, 0, py)); assertTrue(c.isOpen)
        now += 1
        assertEquals(DeleteConfirm.Answer.YES, c.tap(yes.x + 5, yes.y + 5, py)); assertFalse(c.isOpen)
    }

    @Test fun noYesAndOutside() {
        val no = DeleteConfirm.no(py); val yes = DeleteConfirm.yes(py); val box = DeleteConfirm.box(py)
        fun ans(x: Int, y: Int) = confirm().let { now += 300; it.tap(x, y, py) }
        assertEquals(DeleteConfirm.Answer.NO, ans(no.x + 1, no.y + 1))
        assertEquals(DeleteConfirm.Answer.YES, ans(yes.x + 1, yes.y + 1))
        assertEquals(DeleteConfirm.Answer.NO, ans(2, 2))
        assertEquals(DeleteConfirm.Answer.NO, ans(box.x + box.w, box.y))          // just outside
        assertEquals(DeleteConfirm.Answer.IGNORED, ans(box.x + 2, box.y + 2))     // blank inside the box
    }

    @Test fun noSitsAboveTheDeletePageTap() {
        val no = DeleteConfirm.no(py)
        val deleteCenter = 4 + 2 * (54 + 4) + 90 / 2             // centre x of the DELETE PAGE menu box
        assertTrue(deleteCenter in no.x..no.x + no.w)
    }
}
