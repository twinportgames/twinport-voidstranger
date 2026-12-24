package io.github.twinportgames.voidstranger

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import io.github.twinportgames.core.NativeImage
import io.github.twinportgames.core.Notebook
import io.github.twinportgames.core.NotebookStore
import io.github.twinportgames.core.Stroke
import io.github.twinportgames.core.TextNote
import io.github.twinportgames.voidstranger.engine.RunnerSnapshot
import org.junit.Assert.assertEquals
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
 * Moving a page shows where it is now, and a SHOT carries the floor label of the game's HUD row. Both through the real companion, by
 * touch, rendered for real. Frames go to $VD2_OUT when set; the game's own font is drawn when its data.win is at $VD2_DATA_WIN.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PageMoveShotRenderTest {
    private val w = 1280; private val h = 960; private val k = 5
    private val rowY = 162
    private val white = 0xFFFFFFFF.toInt(); private val black = 0xFF000000.toInt()

    private fun seeded(pages: Int, at: Int): File {
        val dir = Files.createTempDirectory("notes").toFile()
        var n = 0
        val nb = Notebook({ "p${n++}" }, { 1L })
        repeat(pages) { i ->
            val p = nb.addPage(null); p.native = true
            p.addNote(TextNote(0.05f, 0.06f, if (i == at) "push the rock first" else "count the steps", white))
            p.addStroke(Stroke(white, 2, false, listOf(0.25f, 0.45f, 0.45f, 0.45f, 0.45f, 0.85f, 0.7f, 0.85f)))
        }
        nb.select(at)
        NotebookStore.write(dir, nb.toJson().toString(), nb.referencedFiles())
        return dir
    }

    private fun companion(dir: File, isWide: Boolean = true, picture: NativeImage? = null): VsCompanion {
        val data = System.getenv("VD2_DATA_WIN")?.takeIf { File(it).isFile }
        return VsCompanion(RuntimeEnvironment.getApplication(), object : CompanionHost {
            override val wide = isWide
            override fun notesDir(): File = dir
            override fun dataWinPath(): String? = data
            override fun fpsEnabled() = false
            override fun captureGame(onResult: (NativeImage?) -> Unit) = onResult(picture)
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

    // ---- moving a page ----

    @Test fun everyMoveShowsThePagesNewPosition() {
        val c = companion(seeded(7, 2))
        save(frame(c.view), "move-0-browse-page-3")          // laid out first: touches map through the view's size
        tap(c, 128, rowY + 9)                               // "page 3/7": the page menu
        val menu = frame(c.view); save(menu, "move-1-menu-page-3")
        tap(c, 89, rowY + 9)                                // MOVE >
        val four = frame(c.view); save(four, "move-2-page-4")
        assertFalse("the position changed on screen", four.sameAs(menu))
        tap(c, 31, rowY + 9)                                // MOVE <
        assertTrue("back at 3/7: the same picture as before", frame(c.view).sameAs(menu))
        repeat(4) { tap(c, 89, rowY + 9) }                  // to 7/7
        val last = frame(c.view); save(last, "move-3-page-7-last")
        assertFalse(last.sameAs(four))
        tap(c, 89, rowY + 9)                                // at the end: nothing moves
        assertTrue(frame(c.view).sameAs(last))
    }

    // ---- the floor label on a SHOT ----

    /** A HUD row as the game draws it: a flat bar with "HP07" on the left and the floor on the right ([floor] columns of marks). */
    private fun hudRow(mark: Int = black): NativeImage {
        val px = IntArray(224 * 16) { white }
        fun cols(x0: Int, n: Int) { for (x in x0 until x0 + n) if ((x - x0) % 8 < 6) for (y in 4 until 12) px[y * 224 + x] = mark }
        cols(16, 30); cols(192, 30)
        return NativeImage(224, 16, px)
    }

    /** The host's HUD capture: 8 byte header, RGBA, bottom row first. */
    private fun hostBytes(img: NativeImage): ByteArray {
        val b = ByteArray(8 + img.w * img.h * 4)
        fun i32(o: Int, v: Int) { for (i in 0 until 4) b[o + i] = (v shr (8 * i)).toByte() }
        i32(0, img.w); i32(4, img.h)
        for (y in 0 until img.h) for (x in 0 until img.w) {
            val p = img[x, img.h - 1 - y]; val o = 8 + (y * img.w + x) * 4
            b[o] = (p shr 16).toByte(); b[o + 1] = (p shr 8).toByte(); b[o + 2] = p.toByte(); b[o + 3] = (p ushr 24).toByte()
        }
        return b
    }

    private val field = 0xFF404040.toInt()
    private fun playfield() = NativeImage(224, 128, IntArray(224 * 128) { field })
    private fun fullPicture(row: NativeImage) = NativeImage(224, 144, IntArray(224 * 144) { i -> if (i / 224 < 128) field else row[i % 224, i / 224 - 128] })

    private fun shoot(c: VsCompanion, dir: File): NativeImage {
        frame(c.view)                                       // laid out first: touches map through the view's size
        tap(c, 128, 80)                                     // the page: edit mode
        tap(c, 77, rowY + 9)                                // SHOT
        val f = File(dir, "p0.snap.png")
        val until = System.currentTimeMillis() + 5000
        var b: Bitmap? = null
        while (b == null && System.currentTimeMillis() < until) { Thread.sleep(50); if (f.isFile) { Thread.sleep(150); b = BitmapFactory.decodeFile(f.path) } } // the PNG is written off the main thread
        val px = IntArray(b!!.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        return NativeImage(b.width, b.height, px)
    }

    private fun snapshot(hudOn: Boolean, hud: NativeImage?) = RunnerSnapshot(
        probeValues = doubleArrayOf(1.0, 0.0, 0.0), presence = intArrayOf(if (hudOn) 1 else 0, 0, 0, 0), hud = hud?.let(::hostBytes))

    @Test fun onTheCompanionScreenTheShotCarriesTheHudRowsFloorLabel() {
        val dir = seeded(1, 0); val c = companion(dir, isWide = true, picture = playfield())
        c.onSnapshot(snapshot(true, hudRow()))
        val shot = shoot(c, dir)
        save(frame(c.view), "shot-stamped")
        assertEquals(224, shot.w); assertEquals(128, shot.h)
        val label = ShotStamp.floorLabel(hudRow())!!
        for (y in 0 until 16) for (x in 0 until label.w) assertEquals("$x,$y", label[x, y], shot[224 - label.w + x, 112 + y])
        assertEquals(field, shot[0, 127]); assertEquals(field, shot[223, 0])
    }

    @Test fun aMaskedFloorIsStampedAsTheGameShowsItNotAsTheNumber() {
        val dir = seeded(1, 0); val c = companion(dir, isWide = true, picture = playfield())
        val masked = hudRow(mark = 0xFF808080.toInt())      // whatever the game draws in place of the number
        c.onSnapshot(snapshot(true, masked))
        val shot = shoot(c, dir)
        val label = ShotStamp.floorLabel(masked)!!
        for (y in 0 until 16) for (x in 0 until label.w) assertEquals("$x,$y", label[x, y], shot[224 - label.w + x, 112 + y])
    }

    @Test fun inTheDrawerTheLabelComesFromTheHudRowOfTheGamePicture() {
        val dir = seeded(1, 0); val c = companion(dir, isWide = false, picture = fullPicture(hudRow()))
        c.onSnapshot(snapshot(true, null))
        val shot = shoot(c, dir)
        assertEquals(128, shot.h)
        val label = ShotStamp.floorLabel(hudRow())!!
        for (y in 0 until 16) for (x in 0 until label.w) assertEquals("$x,$y", label[x, y], shot[224 - label.w + x, 112 + y])
    }

    @Test fun noStampWhileTheGameShowsNoHud() {
        for (isWide in listOf(true, false)) {
            val dir = seeded(1, 0); val c = companion(dir, isWide, picture = fullPicture(hudRow()))
            c.onSnapshot(snapshot(false, if (isWide) hudRow() else null))
            val shot = shoot(c, dir)
            assertEquals(128, shot.h)
            assertTrue("wide=$isWide: the playfield only", shot.pixels.all { it == field })
        }
    }
}
