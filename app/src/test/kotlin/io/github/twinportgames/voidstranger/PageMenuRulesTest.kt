package io.github.twinportgames.voidstranger

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageMenuRulesTest {
    @Test fun aTapOnBlankSpaceClosesTheMenu() {
        assertTrue(PageMenuRules.tapClosesMenu(menuOpen = true, id = null))
    }

    @Test fun aTapOnThePageOrTheArrowsClosesTheMenu() {
        for (id in listOf("page", "left", "right")) assertTrue(id, PageMenuRules.tapClosesMenu(menuOpen = true, id = id))
    }

    @Test fun theMenuButtonsKeepTheirOwnBehaviour() {
        for (id in listOf("pm0", "pm1", "pm2", "pm3")) assertFalse(id, PageMenuRules.tapClosesMenu(menuOpen = true, id = id))
    }

    @Test fun nothingToCloseWhenTheMenuIsShut() {
        for (id in listOf(null, "page", "pm0", "label")) assertFalse(PageMenuRules.tapClosesMenu(menuOpen = false, id = id))
    }

    @Test fun menuHitsAreAtLeast96PxAtTheDuosX5Scale() {
        assertTrue(PageMenuRules.MENU_HIT_H >= 20)
    }
}
