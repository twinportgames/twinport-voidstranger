package io.github.twinportgames.voidstranger

/** ADR 0015: the page menu has a close target besides BACK. A tap anywhere that is not a menu button closes it. */
internal object PageMenuRules {
    /** Hit height in canvas px: the 18 px drawn button plus 1 px above and below (>= 96 px at the Duo's x5 scale). */
    const val MENU_HIT_H = 20

    fun tapClosesMenu(menuOpen: Boolean, id: String?): Boolean =
        menuOpen && !(id != null && id.length == 3 && id.startsWith("pm") && id[2] in '0'..'3')
}
