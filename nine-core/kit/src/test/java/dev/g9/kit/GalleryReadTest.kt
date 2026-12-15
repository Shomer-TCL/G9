package dev.g9.kit

import org.junit.Assert.*
import org.junit.Test

class GalleryReadTest {
    @Test fun aSuccessfulEmptyReadIsNotUnavailable() {
        assertEquals(emptyList<GalleryItem>(), GalleryRead.Available(emptyList()).itemsIfAllowed(true))
        assertNull(GalleryRead.Unavailable.itemsIfAllowed(true))
    }

    @Test fun publicationWithoutAccessDoesNotAcceptAResult() {
        assertNull(GalleryRead.Available(emptyList()).itemsIfAllowed(false))
        assertNull(GalleryRead.Unavailable.itemsIfAllowed(false))
    }

    @Test fun clearingThumbnailsInvalidatesOldWorkButAllowsNewWork() {
        val epoch = ThumbnailEpoch()
        val old = epoch.snapshot()
        assertTrue(epoch.isCurrent(old))
        epoch.invalidate()
        val fresh = epoch.snapshot()
        assertFalse(epoch.isCurrent(old))
        assertTrue(epoch.isCurrent(fresh))
    }
}
