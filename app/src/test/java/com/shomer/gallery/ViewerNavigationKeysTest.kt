package com.shomer.gallery

import org.junit.Assert.assertEquals
import org.junit.Test

class ViewerNavigationKeysTest {
    @Test fun heldBackCannotSkipAdditionalLayers() {
        assertEquals(ViewerBackAction.EXIT_ZOOM, viewerBackAction(0, false, true, true))
        assertEquals(ViewerBackAction.IGNORE, viewerBackAction(1, false, false, true))
        assertEquals(ViewerBackAction.HIDE_DETAILS, viewerBackAction(0, false, false, true))
        assertEquals(ViewerBackAction.IGNORE, viewerBackAction(2, false, false, false))
        assertEquals(ViewerBackAction.CLOSE, viewerBackAction(0, false, false, false))
    }

    @Test fun canceledBackDoesNotCloseOrDismissAnything() {
        assertEquals(ViewerBackAction.IGNORE, viewerBackAction(0, true, false, false))
        assertEquals(ViewerBackAction.IGNORE, viewerBackAction(0, true, true, true))
    }

    @Test fun repeatedBoundaryMovesNeverRenderAReplacementPositionHint() {
        val effects = mutableListOf<String>()
        val move = { i: Int, dir: Int, limited: Boolean ->
            viewerStep(i, 3, dir, limited, { effects += "position $it" }, { effects += it })
        }
        repeat(2) { move(0, -1, false) }
        move(2, 1, false)
        repeat(2) { move(2, 1, true) }
        move(1, 1, true)
        assertEquals(listOf("This is the first one", "This is the first one", "This is the last one",
            "The end of the loaded list", "The end of the loaded list", "position 2"), effects)
    }
}
