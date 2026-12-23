package io.github.twinportgames.voidstranger

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import io.github.twinportgames.core.NativeImage
import io.github.twinportgames.core.PageRender
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.file.Files

/**
 * The companion's very first frame, rendered for real (Robolectric, native graphics) at the Duo's companion screen size.
 * The notebook page drew flush left on that frame and jumped into place on the next redraw: the constructor rendered the canvas
 * before the page's x offset was initialised (it was a property declared below the init block, so it still read 0).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CompanionFirstFrameTest {
    private val w = 1280; private val h = 960 // display 2 of the Retroid Pocket Duo: the 256 x 192 canvas fits five times, edge to edge
    private val k = 5

    private fun companion(): VsCompanion {
        val dir = Files.createTempDirectory("notes").toFile()
        return VsCompanion(RuntimeEnvironment.getApplication(), object : CompanionHost {
            override val wide = true
            override fun notesDir(): File = dir
            override fun dataWinPath(): String? = null
            override fun fpsEnabled() = false
            override fun captureGame(onResult: (NativeImage?) -> Unit) = onResult(null)
            override fun setTextEntry(on: Boolean, editor: View?) = false
            override fun armTextEntry(on: Boolean) {}
        })
    }

    /** One measure, layout and draw pass of a view that has never been drawn: what the window shows first. */
    private fun firstFrame(v: View): Bitmap {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
    }

    /** First and last screen column that is not background, on a screen row through the page (below its "no pages" text): the page frame's two sides. */
    private fun frameSides(b: Bitmap): Pair<Int, Int> {
        val y = (24 + 100) * k + k / 2
        val bg = b.getPixel(w / 2, y)
        val xs = (0 until w).filter { b.getPixel(it, y) != bg }
        return xs.first() to xs.last()
    }

    @Test fun theFirstFrameHasThePageCentred() {
        val (left, right) = frameSides(firstFrame(companion().view))
        // The page is 224 canvas pixels in a 256 canvas, with a one-pixel frame around it: columns 15 and 240, five screen pixels each.
        assertEquals("left side of the page frame", 15 * k, left)
        assertEquals("right side of the page frame", (16 + PageRender.W) * k + k - 1, right)
        assertEquals("same margin on both sides", left, w - 1 - right)
    }

    @Test fun theFirstFrameIsTheSameAsTheNextOne() {
        val c = companion()
        val first = firstFrame(c.view)
        // A tap on empty canvas (no button there) redraws the canvas without changing anything: the second frame.
        val nv = (c.view as android.view.ViewGroup).getChildAt(0)
        for (a in intArrayOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
            val e = android.view.MotionEvent.obtain(0, 0, a, 250f * k, 10f * k, 0); nv.dispatchTouchEvent(e); e.recycle()
        }
        val second = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { c.view.draw(Canvas(it)) }
        assertEquals(frameSides(second), frameSides(first))
        assert(first.sameAs(second)) { "the first frame differs from the frame after a redraw" }
    }
}
