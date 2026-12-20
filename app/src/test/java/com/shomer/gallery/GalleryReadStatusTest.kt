package com.shomer.gallery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryReadStatusTest {
    @Test fun olderAndroidCopyDoesNotOfferTheSelectedPhotosPermission() {
        for (api in listOf(30, 33)) {
            assertFalse(galleryReadAccessCopy(api).contains("pick some"))
            assertTrue(galleryReadAccessCopy(api).contains("allow access or decline"))
        }
        assertTrue(galleryReadAccessCopy(34).contains("pick some"))
    }

    @Test fun restoringAccessShowsLoadingInsteadOfAnOldEmptyOrFailedRead() {
        assertEquals("Couldn't load photos or videos", galleryBrowseStatus(true, false, true, false))
        assertEquals("No photos or videos here", galleryBrowseStatus(true, false, false, false))
        assertEquals("Loading…", galleryBrowseStatus(false, false, false, false))
        assertEquals("The trash is empty", galleryBrowseStatus(true, false, false, true))
        assertNull(galleryBrowseStatus(true, true, false, false))
    }
}
