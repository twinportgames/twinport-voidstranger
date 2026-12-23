package io.github.twinportgames.voidstranger

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import io.github.twinportgames.core.NativeImage
import io.github.twinportgames.core.Notebook
import io.github.twinportgames.core.NotebookStore
import io.github.twinportgames.core.Stroke
import io.github.twinportgames.core.TextNote
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.file.Files

/**
 * DELETE PAGE with a confirm and UNDO, driven through the real companion by touch and rendered for real (as CompanionFirstFrameTest does).
 * Frames go to $VD2_OUT (or the temp folder) when the game's data.win is at $VD2_DATA_WIN, so the game's own font is drawn.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DeleteConfirmRenderTest {
    private val w = 1280; private val h = 960; private val k = 5
    private val rowY = 162

    private fun seeded(): File {
        val dir = Files.createTempDirectory("notes").toFile()
        var n = 0
        val nb = Notebook({ "p${n++}" }, { 1L })
        repeat(5) { i ->
            val p = nb.addPage("B00${i + 1}"); p.native = true
            if (i == 2) {
                p.addNote(TextNote(0.05f, 0.06f, "push the rock first", 0xFFFFFFFF.toInt()))
                p.addStroke(Stroke(0xFFFFFFFF.toInt(), 2, false, listOf(0.25f, 0.45f, 0.45f, 0.45f, 0.45f, 0.85f, 0.7f, 0.85f)))
                p.addNote(TextNote(0.55f, 0.4f, "then left", 0xFFC0C0C0.toInt()))
            } else {
                p.addNote(TextNote(0.05f, 0.06f, "count the steps", 0xFFFFFFFF.toInt()))
                p.addStroke(Stroke(0xFFFFFFFF.toInt(), 2, false, listOf(0.1f, 0.5f, 0.45f, 0.5f)))
            }
        }
        nb.select(2)
        NotebookStore.write(dir, nb.toJson().toString(), nb.referencedFiles())
        return dir
    }

    private fun companion(dir: File): VsCompanion {
        val data = System.getenv("VD2_DATA_WIN")?.takeIf { File(it).isFile }
        return VsCompanion(RuntimeEnvironment.getApplication(), object : CompanionHost {
            override val wide = true
            override fun notesDir(): File = dir
            override fun dataWinPath(): String? = data
            override fun fpsEnabled() = false
            override fun captureGame(onResult: (NativeImage?) -> Unit) = onResult(null)
            override fun setTextEntry(on: Boolean, editor: View?) = false
            override fun armTextEntry(on: Boolean) {}
        })
    }

    private fun frame(v: View): Bitmap {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
    }

    private fun tap(c: VsCompanion, x: Int, y: Int) {
        val nv = (c.view as ViewGroup).getChildAt(0)
        for (a in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val e = MotionEvent.obtain(0, 0, a, x * k + 2f, y * k + 2f, 0); nv.dispatchTouchEvent(e); e.recycle()
        }
    }

    private fun save(b: Bitmap, name: String) {
        val dir = File(System.getenv("VD2_OUT") ?: System.getProperty("java.io.tmpdir")).also { it.mkdirs() }
        File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun confirmDeleteUndoByTouch() {
        val dir = seeded(); val c = companion(dir)
        val browse = frame(c.view); save(browse, "0-browse")
        tap(c, 128, rowY + 9)                              // "page 3/5": the page menu
        save(frame(c.view), "1-menu")
        tap(c, 165, rowY + 9)                              // DELETE PAGE
        val confirm = frame(c.view); save(confirm, "2-confirm")
        assertFalse("the box is drawn", confirm.sameAs(browse))
        tap(c, 82, 100)                                    // YES inside the 0.3 s dead time: ignored
        val still = frame(c.view)
        assertTrue("dead time: the box is still up", still.sameAs(confirm))
        Thread.sleep(350)
        tap(c, 82, 100)                                    // YES
        val gone = frame(c.view); save(gone, "3-deleted")
        assertFalse(gone.sameAs(confirm))
        tap(c, 216, rowY + 9)                              // UNDO
        val back = frame(c.view); save(back, "4-restored")
        assertFalse(back.sameAs(gone))
        // NO by tapping outside: back to browse, nothing deleted
        tap(c, 128, rowY + 9); tap(c, 165, rowY + 9); Thread.sleep(350); tap(c, 2, 2)
        assertTrue("outside is NO: same as the restored page, no flash", frame(c.view).let { it.getPixel(10 * k, 150 * k) == back.getPixel(10 * k, 150 * k) })
    }
}
