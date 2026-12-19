package io.github.twinportgames.voidstranger

import io.github.twinportgames.voidstranger.engine.GridProbe

/**
 * The game state the companion screen reads, all from obj_inventory.ds_player_info, the grid the HUD object (obj_floor_hpn)
 * draws from (cells are [x, y]):
 *  - [1, 2] floor number
 *  - [0, 1] locust display flag: the HUD draws the locust count only while this is non-zero
 *  - [1, 1] locust count (the HUD shows it as two digits, capped at 99)
 */
object VsProbes {
    val ALL = listOf(
        GridProbe("obj_inventory", "ds_player_info", 1, 2),
        GridProbe("obj_inventory", "ds_player_info", 0, 1),
        GridProbe("obj_inventory", "ds_player_info", 1, 1),
    )
    /** The HUD objects (one per area style). The game draws floor and locusts only while one of them exists. */
    val HUD_OBJECTS = listOf("obj_floor_hpn", "obj_floor_hpn2", "obj_floor_hpn3", "obj_floor_hpn4")

    fun hudVisible(presence: IntArray): Boolean = presence.any { it > 0 }

    const val FLOOR = 0
    const val LOCUST_FLAG = 1
    const val LOCUST_COUNT = 2

    /** The text the HUD would show for the locusts, or null when the HUD would show none. */
    fun locustText(values: DoubleArray): String? {
        val flag = values.getOrNull(LOCUST_FLAG) ?: return null
        val count = values.getOrNull(LOCUST_COUNT) ?: return null
        if (flag.isNaN() || flag == 0.0 || count.isNaN()) return null
        return "%02d".format(count.toInt().coerceIn(0, 99))
    }
}
