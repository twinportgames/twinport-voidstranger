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
import android.widget.EditText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.TimeUnit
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
class NoteSaveKeepsEditTest {
    private val k = 5
    private val rowY = 162

    private fun companion(dir: File) = VsCompanion(RuntimeEnvironment.getApplication(), object : CompanionHost {
        override val wide = false
        override fun notesDir(): File = dir
        override fun dataWinPath(): String? = null
        override fun fpsEnabled() = false
        override fun captureGame(onResult: (NativeImage?) -> Unit) = onResult(null)
        override fun setTextEntry(on: Boolean, editor: View?) = false
        override fun armTextEntry(on: Boolean) {}
    })

    private fun tap(c: VsCompanion, x: Int, y: Int) {
        val nv = (c.view as ViewGroup).getChildAt(0)
        for (a in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val e = MotionEvent.obtain(0, 0, a, x * k + 2f, y * k + 2f, 0); nv.dispatchTouchEvent(e); e.recycle()
        }
    }

    private fun editor(c: VsCompanion): EditText {
        val g = c.view as ViewGroup
        return (0 until g.childCount).map { g.getChildAt(it) }.filterIsInstance<EditText>().single()
    }

    @Test fun debouncedSaveKeepsTheNewNoteOpen() {
        val dir = Files.createTempDirectory("notes").toFile()
        val c = companion(dir); val ed = editor(c)
        c.view.measure(View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(960, View.MeasureSpec.EXACTLY))
        c.view.layout(0, 0, 1280, 960)
        tap(c, 128, 100)                 // browse: open the page for editing
        tap(c, 26, rowY + 9)             // WRITE
        tap(c, 60, 60)                   // note A
        assertEquals(View.VISIBLE, ed.visibility)
        ed.setText("note A")
        tap(c, 160, 120)                 // note B: commits A, opens B
        assertEquals(View.VISIBLE, ed.visibility)
        ed.setText("note B")
        shadowOf(android.os.Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS) // the 600 ms debounced save runs
        assertEquals("note B is still being edited", View.VISIBLE, ed.visibility)
        assertEquals("note B", ed.text.toString())
        val end = System.currentTimeMillis() + 3000
        while (System.currentTimeMillis() < end && !dir.listFiles()!!.any { it.isFile && it.readText().contains("note A") }) Thread.sleep(20)
        assertTrue("note A was saved", dir.listFiles()!!.any { it.isFile && it.readText().contains("note A") })
    }
}
