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

class PagePositionTest {
    @Test fun thePositionIsThePageCounterInPlainText() {
        org.junit.Assert.assertEquals("page 3/7", PageMenuRules.positionText(index = 2, count = 7))
    }

    @Test fun aPageAtAnEndCannotMoveFurther() {
        assertFalse(PageMenuRules.canMove(index = 0, count = 7, d = -1))
        assertTrue(PageMenuRules.canMove(index = 0, count = 7, d = 1))
        assertFalse(PageMenuRules.canMove(index = 6, count = 7, d = 1))
        assertTrue(PageMenuRules.canMove(index = 6, count = 7, d = -1))
        assertFalse(PageMenuRules.canMove(index = 0, count = 1, d = 1))
    }
}
