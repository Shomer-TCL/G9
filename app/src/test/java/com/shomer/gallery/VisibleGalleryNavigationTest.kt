package com.shomer.gallery

import android.view.KeyEvent
import com.shomer.gallery.dpad.OkHold
import com.shomer.gallery.dpad.PressKey
import org.junit.Assert.*
import org.junit.Test

class VisibleGalleryNavigationTest {
    @Test fun aFolderKeepsItsIdentityWhenRowsReorder() {
        val first = FolderRowKey.Folder(2L)
        val focused = FolderRowKey.Folder(7L)
        val new = FolderRowKey.Folder(19L)
        assertEquals(2, focusInRefreshedFolders(focused, listOf(new, first, focused)))
    }

    @Test fun aMissingFolderLetsTheNormalFallbackHandleSelection() {
        assertNull(focusInRefreshedFolders(FolderRowKey.Folder(2), listOf(FolderRowKey.Folder(7))))
        assertNull(focusInRefreshedFolders(null, listOf(FolderRowKey.Folder(7))))
        assertNull(focusInRefreshedFolders(FolderRowKey.Trash, emptyList()))
    }

    @Test fun trashAndARealZeroFolderUseDifferentKeys() {
        val folder = FolderRowKey.Folder(0)
        val rows = listOf(folder, FolderRowKey.Trash)
        assertEquals(0, focusInRefreshedFolders(folder, rows))
        assertEquals(1, focusInRefreshedFolders(FolderRowKey.Trash, rows))
    }

    @Test fun aReplacedFolderReceivesOnlyAFreshKeyPress() {
        val previous = FolderRowKey.Folder(1)
        val newRows = listOf(FolderRowKey.Folder(2), FolderRowKey.Trash)
        val press = OkHold()
        val key = PressKey(KeyEvent.KEYCODE_DPAD_CENTER, 1, 41)
        press.down(key, 0, false)
        val resolved = focusInRefreshedFolders(previous, newRows) ?: 0
        if (previous != newRows[resolved]) press.cancel()
        assertFalse(press.up(key, false))
        val fresh = key.copy(downTime = 42)
        press.down(fresh, 0, false)
        assertTrue(press.up(fresh, false))
    }

    @Test fun aSaturatedListReportsOnlyWhatWasLoaded() {
        assertEquals("This is the last one", galleryEndStatus(galleryMayBeLimited(4999, 5000)))
        assertEquals("The end of the loaded list", galleryEndStatus(galleryMayBeLimited(5000, 5000)))
        assertEquals("This photo or video is gone", missingGalleryItemStatus(galleryMayBeLimited(0, 5000)))
        assertEquals("This photo or video isn't in the loaded list", missingGalleryItemStatus(galleryMayBeLimited(5000, 5000)))
        assertEquals("The end of the loaded list", galleryEndStatus(galleryMayBeLimited(50000, 50000)))
        assertEquals("5000 photos shown", galleryShownCount("5000 photos", galleryMayBeLimited(5000, 5000)))
        assertEquals("3 photos", galleryShownCount("3 photos", galleryMayBeLimited(3, 5000)))
    }
}
