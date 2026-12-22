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
}
