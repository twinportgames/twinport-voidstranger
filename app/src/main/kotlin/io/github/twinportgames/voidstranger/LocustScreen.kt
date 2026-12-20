package io.github.twinportgames.voidstranger

import io.github.twinportgames.core.NativeBitmap
import io.github.twinportgames.core.NativeImage
import io.github.twinportgames.core.drawCentered
import io.github.twinportgames.core.drawRight

/** The toy's sprites, all from the user's data.win at run time: the early locust idol with its flash and shrink, plus the generic flash, sparkle and floor. */
class LocustArt(val idol: List<NativeImage>, val idolFlash: List<NativeImage>, val shrink: List<NativeImage>, val flash: List<NativeImage>,
                val sparkle: List<NativeImage>, val floor: NativeImage) {
    companion object {
        /** Null when the game files (or one of the sprites) are missing: then the toy is simply not offered. */
        fun load(): LocustArt? {
            val idol = GameArt.frames("spr_locust_idol"); val floor = GameArt.sprite("spr_floor", 0)
            if (idol.isEmpty() || floor == null) return null
            return LocustArt(idol, GameArt.frames("spr_locust_idol_flash"), GameArt.frames("spr_locust_shrink"), GameArt.frames("spr_flash"), GameArt.frames("spr_sparkle"), floor)
        }
    }
}

/** Draws the toy on the 256 x 192 companion canvas, laid out like the game's HUD row: a bar on top, the floor row below. */
object LocustScreen {
    fun draw(bm: NativeBitmap, look: Look, art: LocustArt, toy: LocustToy) {
        val s = look.shades; val f = look.font
        bm.clear(s.bg)
        bm.rect(0, 0, LocustToy.W, 16, s.ink)
        val inRound = toy.phase == LocustToy.Phase.ROUND
        if (inRound) {
            bm.blitTinted(art.idol[0], 6, 0, s.bg)
            f.draw(bm, 28, 0, "%02d".format(toy.count), s.bg)
            f.drawCentered(bm, 128, 0, "0:%02d".format(toy.secondsLeft), s.bg)
        } else if (toy.phase == LocustToy.Phase.END) f.drawCentered(bm, 128, 0, "0:00", s.bg)
        f.drawRight(bm, 250, 0, "best %02d".format(toy.best), s.bg)

        for (x in 0 until LocustToy.W step 16) bm.blit(art.floor, x, LocustToy.FLOOR_Y, s)
        for (l in toy.locusts) drawLocust(bm, s, art, l)

        when (toy.phase) {
            LocustToy.Phase.IDLE -> f.drawCentered(bm, 128, 64, "tap to start", s.ink)
            LocustToy.Phase.END -> {
                f.drawCentered(bm, 128, 48, "%02d caught".format(toy.count), s.ink)
                if (toy.newBest) {
                    f.drawCentered(bm, 128, 68, "new best!", s.ink)
                    val k = toy.endAgeMs / 150
                    art.sparkle.takeIf { it.isNotEmpty() }?.let { sp ->
                        bm.blit(sp[(k + 3) % sp.size], 70, 44, s); bm.blit(sp[(k + 4) % sp.size], 172, 50, s)
                    }
                } else f.drawCentered(bm, 128, 68, "best %02d".format(toy.best), s.dim)
                f.drawCentered(bm, 128, 104, "tap to play again", s.ink)
            }
            LocustToy.Phase.ROUND -> {}
        }
    }

    private fun drawLocust(bm: NativeBitmap, s: io.github.twinportgames.core.Shades, art: LocustArt, l: LocustToy.Locust) {
        val x = l.x.toInt(); val y = l.y.toInt()
        fun put(img: NativeImage?) { if (img != null) bm.blit(if (l.flip) flipped(img) else img, x, y, s) }
        when (l.mode) {
            LocustToy.Mode.REST, LocustToy.Mode.MOVE -> put(art.idol[l.frame.coerceIn(0, art.idol.size - 1)])
            LocustToy.Mode.FLASH -> {
                art.idolFlash.takeIf { it.isNotEmpty() }?.let { put(it[(l.age / 50) % it.size]) } ?: put(art.idol[0])
                art.flash.takeIf { it.isNotEmpty() }?.let { bm.blit(it[(l.age * it.size / LocustToy.FLASH_MS).coerceAtMost(it.size - 1)], x, y, s) }
            }
            LocustToy.Mode.SHRINK -> {
                val p = l.age.coerceIn(0, LocustToy.SHRINK_MS - 1)
                art.shrink.takeIf { it.isNotEmpty() }?.let { put(it[p * it.size / LocustToy.SHRINK_MS]) }
                art.sparkle.takeIf { it.isNotEmpty() }?.let { sp ->
                    val k = p * sp.size / LocustToy.SHRINK_MS
                    bm.blit(sp[k], x - 8, y - 14, s); bm.blit(sp[(k + 3) % sp.size], x + 8, y - 20, s)
                }
            }
        }
    }

    private val flips = HashMap<NativeImage, NativeImage>()
    private fun flipped(img: NativeImage): NativeImage = flips.getOrPut(img) {
        NativeImage(img.w, img.h, IntArray(img.w * img.h) { img.pixels[(it / img.w) * img.w + (img.w - 1 - it % img.w)] })
    }
}
