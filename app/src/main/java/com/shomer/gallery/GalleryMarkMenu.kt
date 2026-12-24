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

/** The ids in the same section as [anchorId], in order; empty when that is no longer listed. */
internal fun gallerySection(rows: List<GalleryRow>, anchorId: Long): List<Long> {
    var start = rows.indexOfFirst { it is GalleryRow.Item && it.item.id == anchorId }
    if (start < 0) return emptyList()
    while (start > 0 && rows[start - 1] is GalleryRow.Item) start--
    return rows.subList(start, rows.size).asSequence()
        .map { (it as? GalleryRow.Item)?.item?.id }.takeWhile { it != null }.filterNotNull().toList()
}

/** Ticks all of [ids], or unticks them when all are ticked already.
 *  @return false when there was no room for all of them. */
internal fun toggleGalleryMarks(marks: GalleryMarks, ids: List<Long>): Boolean {
    val on = !ids.all(marks::isMarked)
    for (id in ids) {
        if (marks.isMarked(id) != on && marks.toggle(id) == GalleryMarks.Result.FULL) return false
    }
    return true
}

/** "this photo", "this video", "these 5 photos", "these 5 items" for a question. */
internal fun countText(items: List<GalleryItem>): String {
    val videos = items.count { it.isVideo }
    return when {
        items.size == 1 -> if (videos == 1) "this video" else "this photo"
        videos == 0 -> "these ${items.size} photos"
        videos == items.size -> "these ${items.size} videos"
        else -> "these ${items.size} items"
    }
}

/** What a trash, restore or delete of [asked] did when [failed] of them could not be done. */
internal fun changedText(requestCode: Int, asked: Int, failed: Int): String {
    val done = (asked - failed).coerceAtLeast(0)
    val (verb, base) = when (requestCode) {
        Actions.REQUEST_TRASH -> "Moved" to "move"
        Actions.REQUEST_RESTORE -> "Restored" to "restore"
        else -> "Deleted" to "delete"
    }
    val where = if (requestCode == Actions.REQUEST_TRASH) " to the trash" else ""
    return when {
        failed > 0 && done == 0 -> "Android wouldn't $base ${if (asked == 1) "it" else "any of the $asked"}"
        failed > 0 -> "$verb $done of $asked$where; Android wouldn't $base the rest"
        asked > 1 -> "$verb $asked$where"
        else -> "$verb$where"
    }
}
