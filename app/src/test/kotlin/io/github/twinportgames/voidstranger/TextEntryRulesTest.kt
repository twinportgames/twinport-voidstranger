package io.github.twinportgames.voidstranger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextEntryRulesTest {
    @Test fun startingANoteTurnsTypingOnAndEndingItTurnsItOff() {
        assertEquals(true, TextEntryRules.entryChange(wasOn = false, nowOn = true))
        assertEquals(false, TextEntryRules.entryChange(wasOn = true, nowOn = false))
    }

    @Test fun movingToAnotherNoteLeavesTheKeyboardAlone() {
        assertNull(TextEntryRules.entryChange(wasOn = true, nowOn = true))
        assertNull(TextEntryRules.entryChange(wasOn = false, nowOn = false))
    }

    @Test fun aTapOutsideTheEditEndsTheNote() {
        assertTrue(TextEntryRules.touchCommits(editActive = true, onPageWithWriteTool = false)) // a button, or nothing at all
        assertFalse(TextEntryRules.touchCommits(editActive = true, onPageWithWriteTool = true)) // the page in WRITE moves the note instead
        assertFalse(TextEntryRules.touchCommits(editActive = false, onPageWithWriteTool = false)) // nothing to end
    }

    /** rc5: the window only became focusable after the tap that started the note, so that tap moved no focus and no keyboard came. */
    @Test fun theCompanionWindowIsArmedWhileTheWriteToolIsSelected() {
        assertTrue(TextEntryRules.armed(onCompanionWindow = true, editMode = true, writeTool = true))
        assertFalse("PEN or ERASER: touch only, the controller stays on the game", TextEntryRules.armed(onCompanionWindow = true, editMode = true, writeTool = false))
        assertFalse("DONE left the edit mode with WRITE still selected", TextEntryRules.armed(onCompanionWindow = true, editMode = false, writeTool = true))
        assertFalse("the drawer is part of the game's own window", TextEntryRules.armed(onCompanionWindow = false, editMode = true, writeTool = true))
    }
}
