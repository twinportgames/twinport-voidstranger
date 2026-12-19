package io.github.twinportgames.core

import android.graphics.Bitmap
import java.io.File

/**
 * What the notebook needs from a game app. Sisyphus implements it through its [CompanionHost]; the
 * Void Stranger app implements it directly.
 */
interface NotebookHooks {
    /** App-private folder for this game's notebook. */
    val dir: File

    /**
     * The tag for a page created now: the level or floor, but only if the game currently shows it
     * (ADR 0012). Null when the game shows none, for example on a title screen.
     */
    fun pageTag(): String?

    /** Captures the top screen as the game shows it, then calls [onResult] on the main thread. Null on failure. */
    fun captureTopScreen(onResult: (Bitmap?) -> Unit)
}

/** Ink and text colours drawn from the game's own palette (ADR 0012). Pure integer maths, so it runs in JUnit. */
object NotebookPalette {
    /** [fg], two blends toward [bg], and [bg] itself (visible over a snapshot). Duplicates dropped. */
    fun derive(bg: Int, fg: Int, extra: List<Int> = emptyList()): List<Int> =
        (listOf(fg, mix(fg, bg, 1, 3), mix(fg, bg, 2, 3), bg) + extra).map { it or (0xFF shl 24) }.distinct()

    /** Blend of [a] toward [b]: [num]/[den] of the way. */
    fun mix(a: Int, b: Int, num: Int, den: Int): Int {
        fun ch(shift: Int): Int {
            val x = (a shr shift) and 0xFF
            val y = (b shr shift) and 0xFF
            return x + (y - x) * num / den
        }
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}

/** Layout of the page inside its view: a 4:3 box, so ink and text look the same on every screen. */
object PageGeometry {
    const val ASPECT = 4f / 3f

    /** Largest 4:3 box centred in a [w] x [h] area, as left, top, width, height. */
    fun fit(w: Float, h: Float): FloatArray {
        val pw = if (w / h > ASPECT) h * ASPECT else w
        val ph = pw / ASPECT
        return floatArrayOf((w - pw) / 2f, (h - ph) / 2f, pw, ph)
    }
}
