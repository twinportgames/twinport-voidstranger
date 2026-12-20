package io.github.twinportgames.voidstranger

import io.github.twinportgames.core.GameFont
import io.github.twinportgames.core.NativeFont
import io.github.twinportgames.core.NativeImage
import net.perfectdreams.butterscotch.android.ButterscotchNative

/**
 * The game's own sprites and fonts, read at run time from the user's imported data.win through the host (patch 0012) and kept in
 * memory only. Nothing is written to disk and nothing ships in the app (docs/reference/redistribution.md). Everything returns null
 * when the game files are not there, and callers fall back to the original [io.github.twinportgames.core.VoidFont].
 */
object GameArt {
    private var path: String? = null
    private val sprites = HashMap<String, List<NativeImage>>()
    private val fonts = HashMap<String, GameFont?>()

    /** Opens (or re-opens) [dataWin]; false when it cannot be parsed. */
    @Synchronized fun open(dataWin: String): Boolean {
        if (path == dataWin) return true
        sprites.clear(); fonts.clear(); path = null
        return try { if (ButterscotchNative.artOpen(dataWin)) { path = dataWin; true } else false } catch (e: Throwable) { false }
    }

    @Synchronized fun close() {
        if (path != null) { try { ButterscotchNative.artClose() } catch (_: Throwable) {} }
        path = null; sprites.clear(); fonts.clear()
    }

    /** One frame of a sprite as the game draws it (its four grey levels), or null. */
    @Synchronized fun sprite(name: String, frame: Int = 0): NativeImage? {
        if (path == null) return null
        val all = sprites.getOrPut(name) {
            val idx = ButterscotchNative.artSpriteIndex(name)
            if (idx < 0) emptyList()
            else (0 until ButterscotchNative.artSpriteFrames(idx)).mapNotNull { f -> ButterscotchNative.artSpriteFrameRgba(idx, f)?.let(NativeImage::fromHostRgba) }
        }
        return all.getOrNull(frame)
    }

    /** All frames of a sprite, in order (empty when the sprite or the game files are missing). */
    @Synchronized fun frames(name: String): List<NativeImage> {
        sprite(name, 0)
        return sprites[name] ?: emptyList()
    }

    @Synchronized fun font(name: String): NativeFont? {
        if (path == null) return null
        return fonts.getOrPut(name) {
            val glyphs = ButterscotchNative.artFontGlyphs(name) ?: return@getOrPut null
            val sheet = ButterscotchNative.artFontImageRgba(name)?.let(NativeImage::fromHostRgba) ?: return@getOrPut null
            GameFont(glyphs, sheet)
        }
    }

    /** The text font of the game's menus and notes. */
    const val TEXT_FONT = "fnt_text_12"
}
