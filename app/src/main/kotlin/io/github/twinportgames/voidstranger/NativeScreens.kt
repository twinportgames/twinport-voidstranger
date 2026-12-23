package io.github.twinportgames.voidstranger

import io.github.twinportgames.core.Hit
import io.github.twinportgames.core.NativeBitmap
import io.github.twinportgames.core.NativeFont
import io.github.twinportgames.core.NativeImage
import io.github.twinportgames.core.Shades
import io.github.twinportgames.core.VoidFont
import io.github.twinportgames.core.drawCentered
import io.github.twinportgames.core.drawRight
import io.github.twinportgames.core.wrap

/** What a screen is drawn with. [art] is null before the game files are imported: then only original pixels are used (ADR 0012). */
class Look(val font: NativeFont, val shades: Shades, val art: Art?) {
    class Art(val girl: NativeImage?, val diamond: NativeImage?, val title: NativeImage?, val arrowLeft: NativeImage?, val arrowRight: NativeImage?)

    companion object {
        /** The game's own logo sprite (108 x 24), read from the user's data.win only; ADR 0017 amendment. */
        const val LOGO_SPRITE = "spr_title_voidstranger"

        /** The real logo only once the game files are imported and the sprite was read; otherwise null and the screen keeps its text title in the font. */
        fun logoFor(imported: Boolean, sprite: NativeImage?): NativeImage? = if (imported) sprite else null

        /** The look with the game's font and art when data.win opens, else the original font and none. */
        fun load(dataWin: String?, shades: Shades): Look {
            val font = if (dataWin != null && GameArt.open(dataWin)) GameArt.font(GameArt.TEXT_FONT) else null
            if (font == null) return Look(VoidFont, shades, null)
            return Look(font, shades, Art(
                GameArt.sprite("spr_menu_continue", 3), GameArt.sprite("spr_menu_page_icon_a", 9), logoFor(true, GameArt.sprite(LOGO_SPRITE, 0)),
                GameArt.sprite("spr_button_prompts", 1), GameArt.sprite("spr_button_prompts", 3),
            ))
        }
    }
}

class Item(val label: String, val enabled: Boolean = true)

/** The launcher, pre-import and pause screens: layout and drawing on the main 224 x 144 canvas and the companion 256 x 192 canvas. */
object Screens {
    const val MAIN_W = 224
    const val MAIN_H = 144
    const val COMP_W = 256
    const val COMP_H = 192
    const val VERSION_TAG = "twinport 0.2"

    // ---- the game's pause-menu layout (main canvas) ----

    const val ROW_H = 16
    private const val ROW_TOP = 10
    private const val RIGHT_EDGE = 108
    /** The least space left of the menu column, in canvas pixels. */
    const val MENU_MARGIN = 2
    /** The longest list that leaves room for the logo under it; a longer list (the seven-item main page) gets the logo above it instead. */
    const val LOGO_MAX_ITEMS = 5
    /** The menu column's width (the game's picture starts at x 112) and the lowest y a list may reach: the page diamond sits at y 134. */
    private const val COLUMN_W = 112
    private const val LIST_BOTTOM = 130
    private const val LOGO_TOP = 2
    private const val LOGO_GAP = 3

    /** Where a list's rows start, how far apart they are and, for a long list with the real logo, where the logo goes (above the rows). */
    class MenuLayout(val rowTop: Int, val rowH: Int, val logoY: Int?, val logoScale: Int)

    /**
     * The largest whole-number scale of a [logoW] x [logoH] logo that fits above [count] rows of [lineH] pixels without overlapping them or leaving the
     * menu column, the rows kept at least [lineH] + 1 apart; 0 when even 1x does not fit. Canvas pixels: the canvas itself is shown at a whole-number
     * scale in every window (NativeScale), so the layout is the same at 1920x1080 and at the smallest window.
     */
    fun logoScale(logoW: Int, logoH: Int, count: Int, lineH: Int): Int {
        if (logoW <= 0 || logoH <= 0) return 0
        val rows = (count - 1).coerceAtLeast(0) * (lineH + 1) + lineH
        val byWidth = (COLUMN_W - 2 * MENU_MARGIN) / logoW
        val byHeight = (LIST_BOTTOM - LOGO_TOP - LOGO_GAP - rows) / logoH
        return minOf(byWidth, byHeight).coerceAtLeast(0)
    }

    /** [logo] is the real logo when there is one; a list of more than [LOGO_MAX_ITEMS] rows then moves down and tightens to make room for it. */
    fun menuLayout(count: Int, lineH: Int, logo: NativeImage?): MenuLayout {
        val k = if (logo != null && count > LOGO_MAX_ITEMS) logoScale(logo.w, logo.h, count, lineH) else 0
        if (k == 0) return MenuLayout(ROW_TOP, ROW_H, null, 0)
        val top = LOGO_TOP + logo!!.h * k + LOGO_GAP
        return MenuLayout(top, ((LIST_BOTTOM - top - lineH) / (count - 1)).coerceIn(lineH + 1, ROW_H), LOGO_TOP, k)
    }

    /** [img] with every pixel repeated [k] x [k] times (nearest neighbour, so the pixel art stays crisp). */
    fun scaled(img: NativeImage, k: Int): NativeImage {
        if (k <= 1) return img
        val out = NativeImage(img.w * k, img.h * k)
        for (y in 0 until out.h) for (x in 0 until out.w) out.pixels[y * out.w + x] = img.pixels[(y / k) * img.w + x / k]
        return out
    }

    /** The x the menu column's right edge sits at: [RIGHT_EDGE], pushed right when the widest label would pass the left margin. */
    fun menuRightEdge(font: NativeFont, items: List<Item>): Int = maxOf(RIGHT_EDGE, MENU_MARGIN + (items.maxOfOrNull { font.width(it.label) } ?: 0))

    /**
     * The touch rectangle of every row of [menu]: as wide as the row is drawn, which is the whole menu column and, when the widest label pushed the
     * right edge past it (the SETTINGS page), up to that edge too. [edge] is [menuRightEdge] of the items.
     */
    fun menuHits(count: Int, lineH: Int = 12, logo: NativeImage? = null, edge: Int = RIGHT_EDGE): List<Hit> {
        val l = menuLayout(count, lineH, logo)
        val w = maxOf(COLUMN_W, edge + MENU_MARGIN)
        return List(count) { Hit(0, l.rowTop - 2 + it * l.rowH, w, l.rowH, it.toString()) }
    }

    /** The touch rectangles of [items] on whichever screen [look] draws: the buttons before import, the menu after. Touch and the D-pad both read these. */
    fun hits(look: Look, items: List<Item>): List<Hit> =
        if (look.art == null) buttonHits(items.size) else menuHits(items.size, look.font.lineHeight, look.art.title, menuRightEdge(look.font, items))

    /** The widest a one-line status can be on the menu screens: right-aligned to x 220, clear of the page diamond at the left. */
    const val STATUS_W = 200

    /** [text] cut at the last whole character that fits [STATUS_W], ending in a dot; the text itself when it fits. A last resort: the texts in [LauncherStatus] all fit. */
    fun fitStatus(font: NativeFont, text: String): String {
        if (font.width(text) <= STATUS_W) return text
        var n = text.length
        while (n > 0 && font.width(text.take(n) + ".") > STATUS_W) n--
        return text.take(n).trimEnd() + "."
    }

    /** Items right-aligned in a column on the left, the game's menu picture on the right, the page diamond bottom left. */
    fun menu(bm: NativeBitmap, look: Look, items: List<Item>, selected: Int, status: String?) {
        val s = look.shades
        bm.clear(s.bg)
        look.art?.girl?.let { bm.blit(it, 112, 0, s) }
        val edge = menuRightEdge(look.font, items)
        val title = look.art?.title
        val l = menuLayout(items.size, look.font.lineHeight, title)
        items.forEachIndexed { i, it ->
            look.font.drawRight(bm, edge, l.rowTop + i * l.rowH, it.label, if (i == selected && it.enabled) s.ink else s.dim)
        }
        look.art?.diamond?.let { bm.blit(it, 4, 134, s) }
        // The real logo: above a long list (the seven-item main page, tightened to fit), under a short one.
        if (title != null) {
            if (l.logoY != null) { val big = scaled(title, l.logoScale); bm.blit(big, maxOf(MENU_MARGIN, edge - big.w), l.logoY, s) }
            else if (items.size <= LOGO_MAX_ITEMS) bm.blit(title, maxOf(MENU_MARGIN, edge - title.w), ROW_TOP + items.size * ROW_H + 10, s)
        }
        look.font.drawRight(bm, 220, 128, fitStatus(look.font, status ?: VERSION_TAG), s.dim)
    }

    /** A plus drawn as a symmetric cross, [arm] pixels each side of a [thick]-pixel centre, centred on [cx], [cy]. (The game's own font draws "+" as a bolt.) */
    fun plus(bm: NativeBitmap, cx: Int, cy: Int, color: Int, arm: Int = 4, thick: Int = 3) {
        val half = thick / 2
        bm.rect(cx - arm - half, cy - half, 2 * arm + thick, thick, color)
        bm.rect(cx - half, cy - arm - half, thick, 2 * arm + thick, color)
    }

    // ---- the original-pixels screen (before the game files exist, or when they are damaged) ----

    private const val BTN_X = 14
    private const val BTN_W = 124
    private const val BTN_TOP = 40
    private const val BTN_STEP = 14
    private const val BTN_H = 12

    fun buttonHits(count: Int): List<Hit> = List(count) { Hit(BTN_X, BTN_TOP + it * BTN_STEP, BTN_W, BTN_H, it.toString()) }

    fun ownFrame(bm: NativeBitmap, s: Shades) {
        val dark = mix(s.dim, s.bg)
        for (y in 0 until bm.h) for (x in 0 until bm.w) {
            val e = minOf(x, y, bm.w - 1 - x, bm.h - 1 - y)
            if (e < 6 && (x + y) % 2 == 0 && (e == 1 || e == 2 || e == 4)) bm.put(x, y, if (e != 4) s.dim else dark)
        }
    }

    private fun mix(a: Int, b: Int): Int {
        fun ch(sh: Int) = (((a shr sh) and 0xFF) + ((b shr sh) and 0xFF)) / 2
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** Our own emblem: a dithered ring. */
    fun ownEmblem(bm: NativeBitmap, s: Shades, cx: Int, cy: Int, r: Int) {
        for (y in cy - r..cy + r) for (x in cx - r..cx + r) {
            val d = (x - cx) * (x - cx) + (y - cy) * (y - cy)
            if (d <= r * r && d >= (r - 7) * (r - 7) && ((x + y) % 2 == 0 || d >= (r - 3) * (r - 3))) bm.put(x, y, if (d >= (r - 3) * (r - 3)) s.ink else s.dim)
        }
    }

    fun buttons(bm: NativeBitmap, look: Look, heading: String, sub: String, items: List<Item>, selected: Int, note: String, status: String?) {
        val s = look.shades; val f = look.font
        bm.clear(s.bg); ownFrame(bm, s); ownEmblem(bm, s, 184, 80, 26)
        f.draw(bm, 14, 14, heading, s.ink); f.draw(bm, 15, 14, heading, s.ink)
        f.draw(bm, 14, 27, sub, s.dim)
        items.forEachIndexed { i, it ->
            val y = BTN_TOP + i * BTN_STEP
            if (i == selected) { bm.rect(BTN_X, y, BTN_W, BTN_H, s.ink); f.draw(bm, BTN_X + 6, y + 2, it.label, s.bg) }
            else { bm.brackets(BTN_X, y, BTN_W, BTN_H, s.dim, 3); f.draw(bm, BTN_X + 6, y + 2, it.label, if (it.enabled) s.ink else s.dim) }
        }
        f.wrap(status ?: note, 196).take(3).forEachIndexed { i, l -> f.draw(bm, 14, 104 + i * 10, l, s.mid) }
    }

    /** The first-run steps (companion canvas), original pixels only. */
    fun importCompanion(bm: NativeBitmap, look: Look, status: String?) {
        val s = look.shades; val f = look.font
        bm.clear(s.bg); ownFrame(bm, s)
        f.draw(bm, 14, 14, "BEFORE YOU PLAY", s.ink); f.draw(bm, 15, 14, "BEFORE YOU PLAY", s.ink)
        val body = status ?: ("1 BUY VOID STRANGER ON STEAM\n2 COPY ITS FOLDER, OR A ZIP OF IT, TO THIS DEVICE\n3 TAP IMPORT FOLDER OR IMPORT ZIP\n" +
            "4 EVERY FILE IS CHECKED WHILE IT COPIES\n\nNEEDED: DATA.WIN, OPTIONS.INI, AUDIOGROUP1.DAT, AUDIOGROUP2.DAT, VOIDSTRANGER_DATA.CSV\nTESTED WITH VERSION 1.1.3")
        var y = 32
        for (l in f.wrap(body, 228)) { if (y > 160) break; f.draw(bm, 14, y, l, s.mid); y += 11 }
        bar(bm, look, "NO GAME DATA IS IN THIS APP")
    }

    // ---- the launcher companion (idle: logo and file status) ----

    fun bar(bm: NativeBitmap, look: Look, text: String) {
        val s = look.shades
        bm.rect(0, 174, COMP_W, 18, s.ink)
        look.font.drawCentered(bm, COMP_W / 2, 176, text, s.bg)
    }

    fun launcherCompanion(bm: NativeBitmap, look: Look, version: String, files: String, body: String?, barText: String) {
        val s = look.shades; val f = look.font
        bm.clear(s.bg)
        look.art?.title?.let { bm.blit(it, (COMP_W - it.w) / 2, 40, s) }
        f.drawCentered(bm, COMP_W / 2, 84, version, s.mid)
        f.drawCentered(bm, COMP_W / 2, 100, files, s.dim)
        if (body != null) {
            var y = 122
            for (l in f.wrap(body, 232)) { if (y > 166) break; f.drawCentered(bm, COMP_W / 2, y, l, s.mid); y += 13 }
        }
        bar(bm, look, barText)
    }

    /** A scrolling text page on the main canvas (the licences). Returns the number of visible rows. */
    fun textPage(bm: NativeBitmap, look: Look, title: String, lines: List<String>, scroll: Int, hint: String): Int {
        val s = look.shades; val f = look.font
        bm.clear(s.bg)
        f.drawCentered(bm, MAIN_W / 2, 2, title, s.ink)
        val step = f.lineHeight + 1
        val rows = (MAIN_H - 30) / step
        for (i in 0 until rows) lines.getOrNull(scroll + i)?.let { f.draw(bm, 6, 18 + i * step, it, s.mid) }
        f.drawRight(bm, 220, 128, hint, s.dim)
        return rows
    }
}
