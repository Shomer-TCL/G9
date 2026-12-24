package dev.g9.kit

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class GalleryGroupsTest {
    private val zone = ZoneOffset.UTC

    // A Thursday.
    private val today = LocalDate.of(2026, 12, 24)

    private fun item(id: Long, day: LocalDate, folder: String = "Camera", video: Boolean = false, path: String? = null) = GalleryItem(
        id = id, isVideo = video, addedAtMs = day.atTime(12, 0).toInstant(zone).toEpochMilli() + id,
        durationMs = 0, sizeBytes = 100, width = 10, height = 10, bucketId = folder.hashCode().toLong(),
        folder = folder, path = path, mimeType = if (video) "video/mp4" else "image/jpeg",
    )

    private fun rows(group: GalleryGroup, vararg items: GalleryItem) =
        buildGroupedRows(items.toList(), group, today, zone, DayOfWeek.SUNDAY, Locale.ENGLISH)

    private fun List<GalleryRow>.shape() = map { row ->
        when (row) {
            is GalleryRow.DayHeader -> "${row.label} ${row.count}"
            is GalleryRow.Item -> row.item.id
        }
    }

    @Test
    fun typePutsPicturesVideosAndScreenshotsFirstThenOtherFolders() {
        val rows = rows(
            GalleryGroup.TYPE,
            item(1, today, "Download"),
            item(2, today, "Screenshots"),
            item(3, today, "Camera", video = true),
            item(4, today.minusDays(3)),
            item(5, today),
            item(6, today.minusDays(1), "100MEDIA", path = "/storage/emulated/0/DCIM/100MEDIA/a.jpg"),
        )
        assertEquals(
            listOf<Any>("Pictures 3", 5L, 6L, 4L, "Videos 1", 3L, "Screenshots 1", 2L, "Download 1", 1L),
            rows.shape(),
        )
    }

    @Test
    fun weeksStartOnTheirFirstDay() {
        val rows = rows(
            GalleryGroup.WEEK,
            item(1, today),
            item(2, LocalDate.of(2026, 12, 20)),
            item(3, LocalDate.of(2026, 12, 19)),
            item(4, LocalDate.of(2026, 12, 9)),
            item(5, LocalDate.of(2025, 12, 31)),
        )
        assertEquals(
            listOf<Any>("This week 2", 1L, 2L, "Last week 1", 3L, "Week of 6 Dec 1", 4L, "Week of 28 Dec 2025 1", 5L),
            rows.shape(),
        )
    }

    @Test
    fun monthsAndDaysAndNone() {
        val items = arrayOf(item(1, today), item(2, LocalDate.of(2026, 11, 30)), item(3, LocalDate.of(2026, 11, 2)))
        assertEquals(listOf<Any>("December 2026 1", 1L, "November 2026 2", 2L, 3L), rows(GalleryGroup.MONTH, *items).shape())
        assertEquals(listOf<Any>("Today 1", 1L, "Mon 30 Nov 1", 2L, "Mon 2 Nov 1", 3L), rows(GalleryGroup.DAY, *items).shape())
        assertEquals("Yesterday", dayText(today.minusDays(1), today, Locale.US))
        assertEquals("Wed 31 Dec 2025", dayText(LocalDate.of(2025, 12, 31), today, Locale.US))
        assertEquals(listOf<Any>(1L, 2L, 3L), rows(GalleryGroup.NONE, *items).shape())
    }

    @Test
    fun rememberedChoiceComesBackAndUnknownFallsToType() {
        GalleryGroup.entries.forEach { assertEquals(it, GalleryGroup.from(it.id)) }
        assertEquals(GalleryGroup.TYPE, GalleryGroup.from(null))
        assertEquals(GalleryGroup.TYPE, GalleryGroup.NONE.next())
    }

    // Row indexes: 0 header, 1 2 3 / 4, 5 header, 6 7, 8 header, 9
    private val grid = GalleryGrid(
        listOf(3 + 1, 2, 1).flatMapIndexed { section, count ->
            listOf(GalleryRow.DayHeader("s$section", count)) + List(count) { GalleryRow.Item(item(section * 10L + it, today)) }
        },
        columns = 3,
    )

    @Test
    fun upAndDownKeepTheColumnWhereTheyCan() {
        assertEquals(4, grid.vertical(1, 1))
        assertEquals(4, grid.vertical(3, 1)) // the shorter line's last card
        assertEquals(6, grid.vertical(4, 1)) // over the header
        assertEquals(9, grid.vertical(7, 1))
        assertEquals(9, grid.vertical(9, 1))
        assertEquals(4, grid.vertical(6, -1))
        assertEquals(1, grid.vertical(1, -1))
        assertEquals(9, grid.vertical(1, 50))
        assertEquals(1, grid.vertical(9, -50))
    }

    @Test
    fun sidewaysStepsOverHeadersAndStopsAtTheEnds() {
        assertEquals(6, grid.sideways(4, 1))
        assertEquals(4, grid.sideways(6, -1))
        assertEquals(1, grid.sideways(1, -1))
        assertEquals(9, grid.sideways(9, 1))
    }

    @Test
    fun sectionJumpsGoToTheStartThenTheSectionBefore() {
        assertEquals(6, grid.section(3, 1))
        assertEquals(9, grid.section(9, 1))
        assertEquals(6, grid.section(7, -1))
        assertEquals(1, grid.section(6, -1))
        assertEquals(1, grid.section(1, -1))
    }

    @Test
    fun aChangedFileGetsANewThumbnail() {
        val before = item(1, today)
        assertNotEquals(thumbnailStamp(before), thumbnailStamp(before.copy(modifiedAtMs = 5_000)))
        assertNotEquals(thumbnailStamp(before), thumbnailStamp(before.copy(width = 20, height = 5)))
        assertEquals(thumbnailStamp(before), thumbnailStamp(before.copy(folder = "x")))
    }
}
