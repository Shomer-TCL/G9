package com.shomer.gallery

import dev.g9.kit.GalleryItem
import dev.g9.kit.GalleryMarks
import dev.g9.kit.GalleryRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryMarkMenuTest {
    private fun row(id: Long) = GalleryRow.Item(
        GalleryItem(id, false, 0, 0, 0, 0, 0, 0, "", null, "image/jpeg"),
    )

    @Test
    fun refreshedListMarksOnlyTheOriginalTargetsCurrentDayInRowOrder() {
        val marks = GalleryMarks()
        val a = row(2)
        val b = row(1)
        val other = row(9)
        val last = row(10)
        val rows = listOf(GalleryRow.DayHeader("Newest"), other,
            GalleryRow.DayHeader("Captured"), a, b, GalleryRow.DayHeader("Oldest"), last)
        assertTrue(toggleGalleryMarks(marks, gallerySection(rows, b.item.id)))
        assertEquals(listOf(a.item, b.item), marks.resolve(listOf(a, b, other, last).associate { it.item.id to it.item }))
    }

    @Test
    fun missingOriginalTargetCannotMarkTheFallbackDay() {
        val marks = GalleryMarks()
        marks.toggle(50)
        assertEquals(emptyList<Long>(), gallerySection(listOf(GalleryRow.DayHeader("Fallback"), row(9)), 12))
        assertFalse(marks.isMarked(9))
        assertTrue(marks.isMarked(50))
        assertEquals(1, marks.size)
    }

    @Test
    fun aSingleStaleMarkDoesNotReturnAfterRefreshPrunedIt() {
        val marks = GalleryMarks()
        marks.toggle(12)
        marks.retainAll(setOf(9))
        assertFalse(setGalleryMark(marks, mapOf(9L to row(9).item), 12, marked = true))
        assertEquals(0, marks.size)
    }

    @Test
    fun aStillPresentSingleTargetGetsTheExplicitMenuAction() {
        val marks = GalleryMarks()
        val current = mapOf(1L to row(1).item)
        assertTrue(setGalleryMark(marks, current, 1, marked = true))
        assertTrue(setGalleryMark(marks, current, 1, marked = true))
        assertTrue(marks.isMarked(1))
        assertTrue(setGalleryMark(marks, current, 1, marked = false))
        assertFalse(marks.isMarked(1))
    }

    @Test
    fun aSectionIsWhatStandsBetweenItsHeaders() {
        val rows = listOf(GalleryRow.DayHeader("Pictures"), row(3), row(2), GalleryRow.DayHeader("Videos"), row(9))
        assertEquals(listOf(3L, 2L), gallerySection(rows, 2))
        assertEquals(listOf(9L), gallerySection(rows, 9))
        assertEquals(emptyList<Long>(), gallerySection(rows, 77))
        assertEquals(listOf(5L, 6L), gallerySection(listOf(row(5), row(6)), 6))
    }

    @Test
    fun tickingASetFillsItFirstAndEmptiesItOnlyWhenFull() {
        val marks = GalleryMarks()
        marks.toggle(2)
        assertTrue(toggleGalleryMarks(marks, listOf(1, 2, 3)))
        assertEquals(3, marks.size)
        assertTrue(toggleGalleryMarks(marks, listOf(1, 2)))
        assertEquals(1, marks.size)
        assertTrue(marks.isMarked(3))
    }

    @Test
    fun tickingMoreThanThereIsRoomForSaysSo() {
        val marks = GalleryMarks(2)
        assertFalse(toggleGalleryMarks(marks, listOf(1, 2, 3)))
        assertEquals(2, marks.size)
    }

    @Test
    fun questionsAndNewsCarryTheCount() {
        val photo = row(1).item
        val video = photo.copy(id = 2, isVideo = true)
        assertEquals("this photo", countText(listOf(photo)))
        assertEquals("these 2 items", countText(listOf(photo, video)))
        assertEquals("these 2 videos", countText(listOf(video, video)))
        assertEquals("Moved 5 to the trash", changedText(Actions.REQUEST_TRASH, 5, 0))
        assertEquals("Moved to the trash", changedText(Actions.REQUEST_TRASH, 1, 0))
        assertEquals("Moved 3 of 5 to the trash; Android wouldn't move the rest", changedText(Actions.REQUEST_TRASH, 5, 2))
        assertEquals("Android wouldn't delete it", changedText(Actions.REQUEST_DELETE, 1, 1))
        assertEquals("Android wouldn't restore any of the 4", changedText(Actions.REQUEST_RESTORE, 4, 4))
    }
}
