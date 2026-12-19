package io.github.twinportgames.voidstranger

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import io.github.twinportgames.core.DitherBar
import io.github.twinportgames.core.NotebookHooks
import io.github.twinportgames.core.NotebookView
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
    /** Captures the game screen as the player sees it (for notebook snapshots); null on failure. */
    fun captureTopScreen(onResult: (android.graphics.Bitmap?) -> Unit)
}

/**
 * The companion screen in Void Stranger's style (ADR 0012): black and white, hard pixels, no system chrome.
 * v0.1 content: the paged notebook (pages tagged with the floor), the floor tracker, an FPS counter and a touch PAUSE button.
 *
 * Floor tracker: shows only the floor counter the game itself draws in its HUD (ds_player_info cell 1,2 of obj_inventory,
 * read through the runner). When the game has no floor (title, menus) it shows nothing. Nothing else about the floor
 * (names, totals, what lies ahead) is read or shown (ADR 0012). Room names are never exposed.
 */
class VsCompanion(context: Context, private val host: CompanionHost) {
    private val density = context.resources.displayMetrics.density
    private var style = PixelStyle.monochrome(density)
    private val skins = mutableListOf<(PixelStyle) -> Unit>()
    private var paletteKey = ""
    private val restyle = mutableListOf<(PixelStyle) -> Unit>()

    private val hooks = object : NotebookHooks {
        override val dir: File get() = host.notesDir()
        /** The floor, only while the game shows one (ADR 0012). */
        override fun pageTag(): String? = if (floor >= 0) "FLOOR $floor" else null
        override fun captureTopScreen(onResult: (android.graphics.Bitmap?) -> Unit) = host.captureTopScreen(onResult)
    }
    /** The root of the companion screen: the notebook adds its edit layer here so it covers the whole screen. */
    private val root = android.widget.FrameLayout(context)
    private val notebook = NotebookView(context, hooks, overlayHost = { root })
    private val floorLabel = PixelLabel(context, { if (floor >= 0) "FLOOR $floor" else "" }, 1)
    private var locust: String? = null
    private val locustLabel = PixelLabel(context, { "LOCUSTS ${locust ?: ""}" }, 1)
    private val fpsLabel = PixelLabel(context, { if (host.fpsEnabled()) "$fps FPS" else "" }, 1)
    private val pauseButton = PixelButton(context, { "PAUSE" }) { host.pressPause() }.also { it.textScale = 3 }
    private val fpsButton: PixelButton
    private var floor = -1
    private var fps = 0

    val view: View
    /** Called when the palette of the game changed. */
    var onStyleChanged: ((PixelStyle) -> Unit)? = null

    init {
        fun button(label: () -> String, scale: Int = 2, filled: Boolean = false, tap: () -> Unit) =
            PixelButton(context, label, tap).also { it.filled = filled; it.textScale = scale }
        fpsButton = button({ if (host.fpsEnabled()) "FPS: ON" else "FPS: OFF" }) { host.setFpsEnabled(!host.fpsEnabled()); refreshText() }
        val bar = DitherBar(context)
        val bar2 = DitherBar(context)

        val pad = (10 * density).toInt()
        fun cell(v: View, weight: Float = 1f) = LinearLayout.LayoutParams(0, (48 * density).toInt(), weight).apply { setMargins(pad / 2, 0, pad / 2, 0) }

        val row2 by lazy { LinearLayout(context).apply {
            addView(pauseButton, cell(pauseButton, 1.4f)); addView(fpsButton, cell(fpsButton))
        } }
        // One small status strip on top (floor, locusts, fps), the notebook takes the rest, then the buttons.
        val status = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(floorLabel)
            addView(locustLabel, LinearLayout.LayoutParams(-2, -2).apply { marginStart = pad * 2 })
            addView(android.view.View(context), LinearLayout.LayoutParams(0, 0, 1f))
            addView(fpsLabel)
        }
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(status, LinearLayout.LayoutParams(-1, (30 * density).toInt()))
            addView(bar, LinearLayout.LayoutParams(-1, -2).apply { topMargin = pad / 2; bottomMargin = pad / 2 })
            addView(notebook, if (host.wide) LinearLayout.LayoutParams(-1, 0, 1f) else LinearLayout.LayoutParams(-1, (440 * density).toInt()))
            addView(bar2, LinearLayout.LayoutParams(-1, -2).apply { topMargin = pad / 2; bottomMargin = pad / 2 })
            addView(row2, LinearLayout.LayoutParams(-1, -2))
        }
        root.addView(if (host.wide) col else android.widget.ScrollView(context).also { it.addView(col) }, android.widget.FrameLayout.LayoutParams(-1, -1))
        view = root
        view.setBackgroundColor(style.bg)
        skins += listOf<(PixelStyle) -> Unit>(
            floorLabel::applyStyle, locustLabel::applyStyle, fpsLabel::applyStyle, pauseButton::applyStyle,
            fpsButton::applyStyle, bar::applyStyle, bar2::applyStyle, { s -> notebook.applyStyle(s) },
            { view.setBackgroundColor(it.bg) },
        )
        skins.forEach { it(style) }
    }

    /** Called about every 400 ms with the latest values the render thread published. */
    fun onSnapshot(s: RunnerSnapshot) {
        // Follow the colour selection of the game, live (ADR 0012).
        val paletteNow = s.palette.joinToString(",")
        if (paletteNow != paletteKey) {
            paletteKey = paletteNow
            PixelStyle.fromPalette(s.palette, density)?.let { st -> style = st; skins.forEach { it(st) }; onStyleChanged?.invoke(st) }
        }
        // Nothing is shown unless the game's own HUD exists right now (ADR 0012): not at the title, in menus or in cutscenes.
        val hud = VsProbes.hudVisible(s.presence)
        locust = if (hud) VsProbes.locustText(s.probeValues) else null
        val raw = if (hud) s.probeValues.getOrNull(VsProbes.FLOOR) ?: Double.NaN else Double.NaN
        val newFloor = if (raw.isNaN() || raw < 0) -1 else raw.toInt()
        floor = newFloor
        fps = s.fps
        refreshText()
    }

    private fun refreshText() { locustLabel.visibility = if (locust != null) View.VISIBLE else View.GONE; locustLabel.update(); floorLabel.update(); fpsLabel.update(); fpsButton.update() }

    fun setTouchButtonsVisible(visible: Boolean) { pauseButton.visibility = if (visible) View.VISIBLE else View.INVISIBLE }

    /** True while the notebook text field is open: soft-keyboard keys must not reach the game. */
    val isTextEditing: Boolean get() = notebook.isTextEditing

    fun save() = notebook.save()
    fun close() = notebook.close()
    /** L1/R1 flip notebook pages while the notebook has focus; returns true when it took the key. */
    fun onKey(e: android.view.KeyEvent) = notebook.onKey(e)
    /** Other controller input hands focus back to the game. */
    fun onGameInput() = notebook.onGameInput()
    fun setDrawerOpen(open: Boolean) = notebook.setDrawerOpen(open)


}
