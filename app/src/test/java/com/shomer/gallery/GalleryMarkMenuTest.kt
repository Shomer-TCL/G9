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
        assertTrue(markGalleryDay(marks, rows, b.item.id))
        assertEquals(listOf(a.item, b.item), marks.resolve(listOf(a, b, other, last).associate { it.item.id to it.item }))
    }

    @Test
    fun missingOriginalTargetCannotMarkTheFallbackDay() {
        val marks = GalleryMarks()
        marks.toggle(50)
        assertFalse(markGalleryDay(marks, listOf(GalleryRow.DayHeader("Fallback"), row(9)), 12))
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
}
