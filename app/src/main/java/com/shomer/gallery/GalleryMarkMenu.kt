package com.shomer.gallery

import dev.g9.kit.GalleryItem
import dev.g9.kit.GalleryMarks
import dev.g9.kit.GalleryRow

/** Apply the menu label's intent only while its original target is still in the rendered list. */
internal fun setGalleryMark(
    marks: GalleryMarks,
    currentItems: Map<Long, GalleryItem>,
    anchorId: Long,
    marked: Boolean,
): Boolean {
    if (anchorId !in currentItems) return false
    if (marks.isMarked(anchorId) != marked) marks.toggle(anchorId)
    return true
}

/** Mark the original target's current day, never the day of a replacement selection. */
internal fun markGalleryDay(marks: GalleryMarks, rows: List<GalleryRow>, anchorId: Long): Boolean {
    var start = rows.indexOfFirst { it is GalleryRow.Item && it.item.id == anchorId }
    if (start < 0) return false
    while (start > 0 && rows[start - 1] is GalleryRow.Item) start--
    for (index in start until rows.size) {
        val item = (rows[index] as? GalleryRow.Item)?.item ?: break
        if (!marks.isMarked(item.id)) marks.toggle(item.id)
    }
    return true
}
