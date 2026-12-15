package com.shomer.gallery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorMenuInputTest {
    @Test fun heldBackDoesNotDismissTheDirtyEditorConfirmation() {
        var shown = false
        var dismissals = 0
        fun back(repeatCount: Int = 0, canceled: Boolean = false) =
            editorMenuKeyDown(true, repeatCount, canceled) {
                if (!shown) false else {
                    shown = false
                    dismissals++
                    true
                }
            }

        assertFalse(back()) // Nothing currently owns Back; the dirty host opens its sheet.
        shown = true
        assertTrue(back(repeatCount = 1))
        assertTrue(back(canceled = true))
        assertTrue(shown)
        assertEquals(0, dismissals)
        assertTrue(back()) // A new physical press can intentionally dismiss the shown sheet.
        assertFalse(shown)
        assertEquals(1, dismissals)
    }

    @Test fun directionRepeatsAreStillForwardedToTheMenu() {
        var moves = 0
        repeat(2) { n ->
            assertTrue(editorMenuKeyDown(false, n, false) {
                moves++
                true
            })
        }
        assertEquals(2, moves)
    }
}
