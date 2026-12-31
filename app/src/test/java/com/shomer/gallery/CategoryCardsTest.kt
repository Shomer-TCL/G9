package com.shomer.gallery

import dev.g9.kit.GalleryGroup
import dev.g9.kit.GalleryItem
import dev.g9.kit.GalleryRow
import dev.g9.kit.buildGroupedRows
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class CategoryCardsTest {
    private fun item(id: Long, folder: String, video: Boolean = false, path: String? = null) = GalleryItem(
        id = id, isVideo = video, addedAtMs = id, durationMs = 0, sizeBytes = 100,
        width = 10, height = 10, bucketId = folder.hashCode().toLong(), folder = folder,
        path = path, mimeType = if (video) "video/mp4" else "image/jpeg",
    )

    @Test fun matchesOriginalVisibleTypeSectionsWithoutDuplicateOrMissingItems() {
        val items = listOf(item(1,"Camera"), item(2,"Movies",true), item(3,"Screenshots"),
            item(4,"Download"), item(5,"Camera",true), item(6,"100MEDIA",path="/DCIM/100MEDIA/a"),
            item(7,"WhatsApp Images"), item(8,"Download",true), item(9,"Download"))
        val headers = buildGroupedRows(items, GalleryGroup.TYPE, LocalDate.now()).filterIsInstance<GalleryRow.DayHeader>()
        val cards = categoryCards(items)
        assertEquals(headers.map { it.label to it.count }, cards.map { it.name to it.count })
        assertEquals(items.size, cards.sumOf { it.count })
        assertEquals(listOf(6L,8L,3L,9L,7L), cards.map { it.newest.id })
    }

    @Test fun densityAndPageBoundaries() {
        for (n in listOf(0,1,4,5,9,10,30)) {
            val four = CategoryNavigation(n,4)
            val nine = CategoryNavigation(n,9)
            assertEquals(2,four.columns)
            assertEquals(if (n <= 4) 2 else 3,nine.columns)
            assertEquals((n+four.capacity-1).div(four.capacity).coerceAtLeast(1),four.pages)
            assertEquals((n+nine.capacity-1).div(nine.capacity).coerceAtLeast(1),nine.pages)
            assertEquals(if(n==0) -1 else 0,nine.select(-1,null))
            assertEquals(if(n==0) -1 else n-1,nine.select(50,null))
        }
    }

    @Test fun spatialMovementPagesAndReturnAreBounded() {
        val nav = CategoryNavigation(10,9)
        assertEquals(1,nav.horizontal(0,1))
        assertEquals(0,nav.horizontal(1,-1))
        assertEquals(4,nav.vertical(1,1))
        assertEquals(7,nav.vertical(4,1))
        assertEquals(9,nav.vertical(7,1))
        assertEquals(6,nav.vertical(9,-1))
        assertEquals(9,nav.pageMove(1,1))
        assertEquals(0,nav.pageMove(9,-1))
        assertEquals(1,nav.page(9))
        assertEquals(2,nav.select(9,2))
        assertEquals(9,nav.horizontal(9,1))
        assertEquals(9,nav.vertical(9,1))
    }
}
