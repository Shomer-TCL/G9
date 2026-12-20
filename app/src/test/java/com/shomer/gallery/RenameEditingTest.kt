package com.shomer.gallery

import android.view.KeyEvent
import com.shomer.gallery.dpad.OkHold
import com.shomer.gallery.dpad.PressKey
import java.text.BreakIterator
import org.junit.Assert.*
import org.junit.Test

class RenameEditingTest {
    private fun preceding(text: String, caret: Int): Int =
        BreakIterator.getCharacterInstance().apply { setText(text) }.preceding(caret)

    @Test fun aCollapsedCaretAtTheStartDoesNotDeleteForward() {
        assertNull(renameBackspaceRange(3, 0, 0) { throw AssertionError("no backward character") })
    }

    @Test fun aReversedSelectionStillDeletesOnlyItsOwnRange() {
        assertEquals(RenameDeleteRange(1, 4), renameBackspaceRange(5, 4, 1) {
            throw AssertionError("selection needs no character lookup")
        })
    }

    @Test fun surrogateAndCombiningEditsUseWholeCharacterBounds() {
        for (name in listOf("A😀", "Ae\u0301")) {
            assertEquals(RenameDeleteRange(1, name.length), renameBackspaceRange(name.length, name.length, name.length) {
                preceding(name, it)
            })
        }
    }

    @Test fun aCaretWithoutAValidEarlierBoundaryDoesNotDelete() {
        assertNull(renameBackspaceRange(4, 2, 2) { -1 })
        assertNull(renameBackspaceRange(4, 2, 2) { 2 })
    }

    @Test fun aRenameReleaseMustMatchAndCannotReplayAfterCancel() {
        val press = OkHold()
        val key = PressKey(KeyEvent.KEYCODE_DPAD_CENTER, 1, 12)
        press.down(key, 0, false)
        assertFalse(press.up(key.copy(device = 2), false))
        assertFalse(press.up(key, true))
        assertFalse(press.up(key, false))
        press.down(key, 0, false)
        press.cancel()
        assertFalse(press.up(key, false))
        // The editor ignores repeats instead of dispatching a long action.
        press.down(key, 0, false)
        assertTrue(press.up(key, false))
        assertFalse(press.up(key, false))
    }
}
