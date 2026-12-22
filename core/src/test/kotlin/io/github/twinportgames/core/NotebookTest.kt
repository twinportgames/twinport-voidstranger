package io.github.twinportgames.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NotebookTest {
    private fun book(): Notebook { var n = 0; return Notebook({ "p${n++}" }, { 1000L }) }
    private fun Notebook.ids() = pages.map { it.id }

    @Test fun addInsertsAfterCurrentAndSelectsIt() {
        val b = book()
        b.addPage("LEVEL 1"); b.addPage("LEVEL 2"); b.flip(-1)
        b.addPage(null)
        assertEquals(listOf("p0", "p2", "p1"), b.ids())
        assertEquals("p2", b.current!!.id)
        assertEquals("2 / 3", b.indicator)
    }

    @Test fun emptyNotebookHasNoCurrentPage() {
        val b = book()
        assertNull(b.current)
        assertEquals("0 / 0", b.indicator)
        assertNull(b.deleteCurrent())
        assertFalse(b.flip(1))
    }

    @Test fun flipStopsAtTheEnds() {
        val b = book(); repeat(3) { b.addPage(null) }
        assertEquals("3 / 3", b.indicator)
        assertFalse(b.flip(1))
        assertTrue(b.flip(-1)); assertTrue(b.flip(-1))
        assertEquals("1 / 3", b.indicator)
        assertFalse(b.flip(-1))
    }

    @Test fun deleteShowsTheNextPageOrTheLast() {
        val b = book(); repeat(3) { b.addPage(null) }
        b.select(1)
        assertEquals("p1", b.deleteCurrent()!!.id)
        assertEquals("p2", b.current!!.id)
        assertEquals(listOf("p0", "p2"), b.ids())
        b.deleteCurrent()
        assertEquals("p0", b.current!!.id)
        b.deleteCurrent()
        assertNull(b.current)
    }

    @Test fun moveReordersAndFollowsThePage() {
        val b = book(); repeat(4) { b.addPage(null) }
        b.select(0)
        assertFalse(b.moveCurrent(-1))
        assertTrue(b.moveCurrent(1)); assertTrue(b.moveCurrent(1))
        assertEquals(listOf("p1", "p2", "p0", "p3"), b.ids())
        assertEquals("p0", b.current!!.id)
        b.select(3)
        assertFalse(b.moveCurrent(1))
        assertTrue(b.moveCurrent(-1))
        assertEquals(listOf("p1", "p2", "p3", "p0"), b.ids())
    }

    @Test fun tagIsWhateverWasPassedAtCreation() {
        val b = book()
        assertNull(b.addPage(null).tag)
        assertEquals("LEVEL 4", b.addPage("LEVEL 4").tag)
    }

    @Test fun undoRedoStrokesAndNewStrokeClearsRedo() {
        val p = NotebookPage("a", null, 0)
        val s1 = Stroke(1, 0, false, listOf(0f, 0f, 1f, 1f))
        val s2 = Stroke(2, 1, true, listOf(0.5f, 0.5f))
        p.addStroke(s1); p.addStroke(s2)
        assertTrue(p.undo()); assertEquals(listOf(s1), p.strokes)
        assertTrue(p.canRedo)
        assertTrue(p.redo()); assertEquals(listOf(s1, s2), p.strokes)
        p.undo(); p.addStroke(s1)
        assertFalse(p.canRedo)
        assertFalse(p.redo())
        p.undo(); p.undo()
        assertFalse(p.undo())
    }

    @Test fun undoTakesBackTextNotesAndStrokesInOrder() {
        val p = NotebookPage("a", null, 0)
        val s1 = Stroke(1, 0, false, listOf(0f, 0f, 1f, 1f))
        val n1 = TextNote(0.1f, 0.1f, "HI", 3)
        val s2 = Stroke(2, 1, true, listOf(0.5f, 0.5f))
        p.addStroke(s1); p.addNote(n1); p.addStroke(s2)
        p.editNote(n1, "HELLO")
        assertTrue(p.undo()); assertEquals("HI", n1.text)
        assertTrue(p.undo()); assertEquals(listOf(s1), p.strokes)
        assertTrue(p.undo()); assertTrue(p.texts.isEmpty()); assertEquals(listOf(s1), p.strokes)
        assertTrue(p.redo()); assertEquals(listOf(n1), p.texts)
        assertTrue(p.undo()); assertTrue(p.undo()); assertFalse(p.canUndo)
        p.addNote(n1); p.removeNote(n1)
        assertTrue(p.texts.isEmpty())
        assertTrue(p.undo()); assertEquals(listOf(n1), p.texts)
    }

    @Test fun loadedNotesCanBeUndoneAfterLoadedStrokes() {
        val p = NotebookPage("a", null, 0)
        p.strokes.add(Stroke(1, 0, false, listOf(0f, 0f))); p.texts.add(TextNote(0f, 0f, "X", 1))
        assertTrue(p.canUndo)
        assertTrue(p.undo()); assertTrue(p.strokes.isEmpty()); assertEquals(1, p.texts.size)
        assertTrue(p.undo()); assertTrue(p.texts.isEmpty())
        assertFalse(p.undo())
    }

    @Test fun referencedFilesListOnlyLayersThatExist() {
        val b = book()
        b.addPage(null).hasSnapshot = true
        b.addPage(null).hasInkBase = true
        b.addPage(null)
        assertEquals(setOf("p0.snap.png", "p1.ink.png"), b.referencedFiles())
    }

    @Test fun jsonRoundTripKeepsEverythingButRedo() {
        val b = book()
        val p = b.addPage("LEVEL 7")
        p.hasSnapshot = true
        p.addStroke(Stroke(0xFFAABBCC.toInt(), 2, false, listOf(0.1f, 0.2f, 0.3f, 0.4f)))
        p.addStroke(Stroke(-1, 0, true, listOf(0.5f, 0.5f)))
        p.texts.add(TextNote(0.25f, 0.5f, "push \"left\" first\nthen up", 0xFF112233.toInt()))
        b.addPage(null)
        b.flip(-1)

        val r = Notebook.fromJson(b.toJson().toString())
        assertEquals(2, r.pages.size)
        assertEquals("1 / 2", r.indicator)
        val q = r.pages[0]
        assertEquals("p0", q.id); assertEquals("LEVEL 7", q.tag); assertEquals(1000L, q.createdAt)
        assertTrue(q.hasSnapshot); assertFalse(q.hasInkBase)
        assertEquals(p.strokes, q.strokes)
        assertEquals(1, q.texts.size)
        with(q.texts[0]) { assertEquals(0.25f, x, 1e-4f); assertEquals(0.5f, y, 1e-4f); assertEquals("push \"left\" first\nthen up", text); assertEquals(0xFF112233.toInt(), color) }
        assertNull(r.pages[1].tag)
    }

    @Test fun jsonSelectedPageIsClamped() {
        val r = Notebook.fromJson("""{"version":1,"current":9,"pages":[{"id":"a","created":1}]}""")
        assertEquals(0, r.index)
        assertEquals("a", r.current!!.id)
    }

    @Test(expected = Exception::class) fun malformedJsonThrows() { Notebook.fromJson("{not json") }
}

class NotebookStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun ids(): () -> String { var n = 0; return { "m${n++}" } }
    private fun File.png(name: String, text: String = "png") = File(this, name).also { it.writeText(text) }

    @Test fun migratesLevelFilesInLevelOrderWithTags() {
        val dir = tmp.newFolder()
        dir.png("level_10.png", "ten"); dir.png("level_2.png", "two"); dir.png("level_0.png", "zero"); dir.png("other.txt")
        val nb = NotebookStore.load(dir, ids())
        assertEquals(listOf(null, "LEVEL 2", "LEVEL 10"), nb.pages.map { it.tag })
        assertTrue(nb.pages.all { it.hasInkBase && !it.hasSnapshot })
        assertEquals("zero", File(dir, nb.pages[0].inkFile).readText())
        assertEquals("two", File(dir, nb.pages[1].inkFile).readText())
        assertEquals("ten", File(dir, nb.pages[2].inkFile).readText())
        assertFalse(File(dir, "level_2.png").exists())
        assertTrue(File(dir, "other.txt").exists())
        assertTrue(File(dir, NotebookStore.JSON_NAME).isFile)
    }

    @Test fun migrationRunsOnceAndSurvivesReload() {
        val dir = tmp.newFolder()
        dir.png("level_1.png")
        NotebookStore.load(dir, ids())
        val again = NotebookStore.load(dir, ids())
        assertEquals(1, again.pages.size)
        assertEquals("LEVEL 1", again.pages[0].tag)
    }

    @Test fun legacyFilesAppendAfterExistingPages() {
        val dir = tmp.newFolder()
        val nb = Notebook(ids()); nb.addPage("LEVEL 9")
        NotebookStore.write(dir, nb.toJson().toString(), nb.referencedFiles())
        dir.png("level_3.png")
        val r = NotebookStore.load(dir, ids())
        assertEquals(listOf("LEVEL 9", "LEVEL 3"), r.pages.map { it.tag })
    }

    @Test fun writeDeletesOrphanLayersOnly() {
        val dir = tmp.newFolder()
        val nb = Notebook(ids()); nb.addPage(null).hasSnapshot = true
        dir.png("m0.snap.png"); dir.png("gone.snap.png"); dir.png("gone.ink.png"); dir.png("keep.txt")
        NotebookStore.write(dir, nb.toJson().toString(), nb.referencedFiles())
        assertTrue(File(dir, "m0.snap.png").exists())
        assertFalse(File(dir, "gone.snap.png").exists()); assertFalse(File(dir, "gone.ink.png").exists())
        assertTrue(File(dir, "keep.txt").exists())
    }

    @Test fun corruptJsonIsKeptAsBadAndStartsEmpty() {
        val dir = tmp.newFolder()
        File(dir, NotebookStore.JSON_NAME).writeText("{oops")
        val nb = NotebookStore.load(dir, ids())
        assertTrue(nb.pages.isEmpty())
        assertTrue(File(dir, "notebook.json.bad").exists())
    }

    @Test fun savedNotebookReloadsInTheSameOrder() {
        val dir = tmp.newFolder()
        val nb = Notebook(ids())
        nb.addPage("A"); nb.addPage("B"); nb.addPage("C"); nb.moveCurrent(-2)
        NotebookStore.write(dir, nb.toJson().toString(), nb.referencedFiles())
        val r = NotebookStore.load(dir, ids())
        assertEquals(listOf("C", "A", "B"), r.pages.map { it.tag })
        assertEquals(0, r.index)
    }
}

class NotebookPaletteTest {
    @Test fun paletteStartsWithForegroundEndsWithBackgroundAndIsOpaque() {
        val p = NotebookPalette.derive(0x000000, 0xFFCC00)
        assertEquals(0xFFFFCC00.toInt(), p.first())
        assertEquals(0xFF000000.toInt(), p.last())
        assertEquals(4, p.size)
    }

    @Test fun duplicatesAreDropped() {
        assertEquals(1, NotebookPalette.derive(0x123456, 0x123456).size)
    }

    @Test fun mixBlendsLinearly() {
        assertEquals(0xFF7F7F7F.toInt(), NotebookPalette.mix(0x000000, 0xFFFFFF, 1, 2))
        assertEquals(0xFF000000.toInt(), NotebookPalette.mix(0x000000, 0xFFFFFF, 0, 2))
        assertEquals(0xFFFFFFFF.toInt(), NotebookPalette.mix(0x000000, 0xFFFFFF, 2, 2))
    }

    @Test fun pageGeometryFitsFourByThree() {
        val wide = PageGeometry.fit(1000f, 300f)
        assertEquals(400f, wide[2], 0.01f); assertEquals(300f, wide[3], 0.01f); assertEquals(300f, wide[0], 0.01f); assertEquals(0f, wide[1], 0.01f)
        val tall = PageGeometry.fit(400f, 1000f)
        assertEquals(400f, tall[2], 0.01f); assertEquals(300f, tall[3], 0.01f); assertEquals(350f, tall[1], 0.01f)
    }
}
