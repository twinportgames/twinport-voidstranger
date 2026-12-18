package io.github.twinportgames.voidstranger

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import io.github.twinportgames.core.DitherBar
import io.github.twinportgames.core.NotepadView
import io.github.twinportgames.core.PixelButton
import io.github.twinportgames.core.PixelLabel
import io.github.twinportgames.core.PixelStyle
import io.github.twinportgames.voidstranger.engine.RunnerSnapshot
import java.io.File

/** What the companion screen may ask of the game activity. */
interface CompanionHost {
    /** True on the roomy companion screen, false in the narrow single-screen drawer. */
    val wide: Boolean
    fun pressPause()
    fun notesDir(): File
    fun fpsEnabled(): Boolean
    fun setFpsEnabled(enabled: Boolean)
}

/**
 * The companion screen in Void Stranger's style (ADR 0012): black and white, hard pixels, no system chrome.
 * v0.1 content: the notepad (saved per floor), the floor tracker, an FPS counter and a touch PAUSE button.
 *
 * Floor tracker: shows only the floor counter the game itself draws in its HUD (ds_player_info cell 1,2 of obj_inventory,
 * read through the runner). When the game has no floor (title, menus) it shows nothing. Nothing else about the floor
 * (names, totals, what lies ahead) is read or shown (ADR 0012). Room names are never exposed.
 */
class VsCompanion(context: Context, private val host: CompanionHost) {
    private val density = context.resources.displayMetrics.density
    private val style = PixelStyle.monochrome(density)
    private val restyle = mutableListOf<(PixelStyle) -> Unit>()

    private val notepad = NotepadView(context, host.notesDir())
    private val floorLabel = PixelLabel(context, { if (floor >= 0) "FLOOR $floor" else "" }, 3)
    private val fpsLabel = PixelLabel(context, { if (host.fpsEnabled()) "$fps FPS" else "" }, 2)
    private val pauseButton = PixelButton(context, { "PAUSE" }) { host.pressPause() }.also { it.textScale = 3 }
    private val fpsButton: PixelButton
    private var floor = -1
    private var fps = 0
    private var lastKey = ""

    val view: View

    init {
        fun button(label: () -> String, scale: Int = 2, filled: Boolean = false, tap: () -> Unit) =
            PixelButton(context, label, tap).also { it.filled = filled; it.textScale = scale }
        val undo = button({ "UNDO STROKE" }) { notepad.undoStroke() }
        val clear = button({ "CLEAR" }) { notepad.clear() }
        fpsButton = button({ if (host.fpsEnabled()) "FPS: ON" else "FPS: OFF" }) { host.setFpsEnabled(!host.fpsEnabled()); refreshText() }
        val bar = DitherBar(context)
        val bar2 = DitherBar(context)

        val pad = (10 * density).toInt()
        fun cell(v: View, weight: Float = 1f) = LinearLayout.LayoutParams(0, (56 * density).toInt(), weight).apply { setMargins(pad / 2, 0, pad / 2, 0) }

        val header = FrameLayout(context).apply {
            addView(floorLabel, FrameLayout.LayoutParams(-2, -2, android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL))
            addView(fpsLabel, FrameLayout.LayoutParams(-2, -2, android.view.Gravity.END or android.view.Gravity.CENTER_VERTICAL))
        }
        val row1 = LinearLayout(context).apply {
            addView(undo, cell(undo)); addView(clear, cell(clear))
        }
        val row2 = LinearLayout(context).apply {
            addView(pauseButton, cell(pauseButton, 1.4f)); addView(fpsButton, cell(fpsButton))
        }
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(header, LinearLayout.LayoutParams(-1, (44 * density).toInt()))
            addView(bar, LinearLayout.LayoutParams(-1, -2).apply { topMargin = pad / 2; bottomMargin = pad })
            val notesParams = if (host.wide) LinearLayout.LayoutParams(-1, 0, 1f) else LinearLayout.LayoutParams(-1, (300 * density).toInt())
            addView(notepad, notesParams)
            addView(bar2, LinearLayout.LayoutParams(-1, -2).apply { topMargin = pad; bottomMargin = pad })
            addView(row1, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = pad })
            addView(row2, LinearLayout.LayoutParams(-1, -2))
        }
        view = if (host.wide) col else android.widget.ScrollView(context).also { it.addView(col) }
        view.setBackgroundColor(style.bg)
        listOf<(PixelStyle) -> Unit>(
            floorLabel::applyStyle, fpsLabel::applyStyle, pauseButton::applyStyle, undo::applyStyle, clear::applyStyle,
            fpsButton::applyStyle, bar::applyStyle, bar2::applyStyle, notepad::applyStyle,
        ).forEach { it(style) }
        notepad.switchTo(PAGE_OUTSIDE)
    }

    /** Called about every 400 ms with the latest values the render thread published. */
    fun onSnapshot(s: RunnerSnapshot) {
        val raw = s.probeValues.getOrNull(0) ?: Double.NaN
        val newFloor = if (raw.isNaN() || raw < 0) -1 else raw.toInt()
        floor = newFloor
        fps = s.fps
        val key = if (floor >= 0) "floor_%04d".format(floor) else PAGE_OUTSIDE
        if (key != lastKey) { lastKey = key; notepad.switchTo(key) }
        refreshText()
    }

    private fun refreshText() { floorLabel.update(); fpsLabel.update(); fpsButton.update() }

    fun setTouchButtonsVisible(visible: Boolean) { pauseButton.visibility = if (visible) View.VISIBLE else View.INVISIBLE }

    fun save() = notepad.save()

    private companion object { const val PAGE_OUTSIDE = "page_outside" }
}
