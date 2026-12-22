package io.github.twinportgames.voidstranger

import io.github.twinportgames.core.Hit

/** A D-pad or stick direction on the launcher. */
enum class Nav { UP, DOWN, LEFT, RIGHT }

/**
 * Spatial navigation (ADR 0014 amendment). [neighbour] reads the same touch rectangles the screen is drawn from, so the D-pad follows the layout:
 * up and down stay in the column and wrap inside it; left and right go to the next column on that side, to the item whose centre is nearest in
 * height (the upper one on a tie), and do nothing at the outer edge. Today every screen of this port is one column, so left and right stay put.
 */
object LauncherNav {
    fun neighbour(rects: List<Hit>, selected: Int, dir: Nav): Int {
        if (rects.isEmpty()) return selected
        if (selected !in rects.indices) return 0
        val here = rects[selected]
        val columns = rects.map { it.x }.distinct().sorted()
        fun centre(r: Hit) = 2 * r.y + r.h
        return when (dir) {
            Nav.UP, Nav.DOWN -> {
                val column = rects.indices.filter { rects[it].x == here.x }.sortedBy { rects[it].y }
                val at = column.indexOf(selected)
                column[(at + (if (dir == Nav.DOWN) 1 else column.size - 1)) % column.size]
            }
            Nav.LEFT, Nav.RIGHT -> {
                val x = columns.getOrNull(columns.indexOf(here.x) + if (dir == Nav.RIGHT) 1 else -1) ?: return selected
                rects.indices.filter { rects[it].x == x }.minByOrNull { Math.abs(centre(rects[it]) - centre(here)) * 1000 + rects[it].y } ?: selected
            }
        }
    }
}
