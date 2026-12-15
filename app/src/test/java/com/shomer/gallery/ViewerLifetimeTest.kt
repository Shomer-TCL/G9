package com.shomer.gallery

import org.junit.Assert.*
import org.junit.Test

class ViewerLifetimeTest {
    @Test fun oldReloadCannotRebindAfterNavigationEvenIfTheSameItemIsShownAgain() {
        val viewer = ViewerLifetime()
        viewer.showNewSelection()
        val old = viewer.startRead()
        assertTrue(viewer.owns(old))
        viewer.showNewSelection()
        viewer.showNewSelection()
        assertFalse(viewer.owns(old))
        assertTrue(viewer.owns(viewer.startRead()))
    }

    @Test fun newestReloadWinsAndClearingTheViewRejectsItsPendingResult() {
        val viewer = ViewerLifetime()
        val old = viewer.startRead()
        val newest = viewer.startRead()
        assertFalse(viewer.owns(old))
        assertTrue(viewer.owns(newest))
        viewer.showNewSelection()
        assertFalse(viewer.owns(newest))
    }

    @Test fun delayedAutomaticPlaybackRequiresTheLiveForeground() {
        val viewer = ViewerLifetime()
        assertFalse(viewer.canStartAutomatically(false, false))
        viewer.resume()
        assertTrue(viewer.canStartAutomatically(false, false))
        assertFalse(viewer.canStartAutomatically(true, false))
        assertFalse(viewer.canStartAutomatically(false, true))
        viewer.pause()
        assertFalse(viewer.canStartAutomatically(false, false))
    }
}
