package io.github.twinportgames.voidstranger

/** ADR 0015: the page menu has a close target besides BACK. A tap anywhere that is not a menu button closes it. */
internal object PageMenuRules {
    /** Hit height in canvas px: the 18 px drawn button plus 1 px above and below (>= 96 px at the Duo's x5 scale). */
    const val MENU_HIT_H = 20

    fun tapClosesMenu(menuOpen: Boolean, id: String?): Boolean =
        menuOpen && !(id != null && id.length == 3 && id.startsWith("pm") && id[2] in '0'..'3')

    /** The page counter, also shown while a page is moved so each press shows where the page is now. Plain text (ADR 0012). */
    fun positionText(index: Int, count: Int): String = "page ${index + 1}/$count"

    /** False at either end of the notebook: the move entry is drawn dim there. */
    fun canMove(index: Int, count: Int, d: Int): Boolean = index + d in 0 until count
}
