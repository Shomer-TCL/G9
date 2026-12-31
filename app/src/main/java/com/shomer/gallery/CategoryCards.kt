package com.shomer.gallery

import dev.g9.kit.GalleryItem
import dev.g9.kit.SECTION_PICTURES
import dev.g9.kit.SECTION_SCREENSHOTS
import dev.g9.kit.SECTION_VIDEOS
import dev.g9.kit.typeSection

/** Exactly the same categories and ordering as the existing Group by Type layout. */
internal data class CategoryCard(val name: String, val count: Int, val newest: GalleryItem)

internal fun categoryCards(items: List<GalleryItem>): List<CategoryCard> {
    val byName = items.sortedByDescending { it.addedAtMs }.groupBy(::typeSection)
    val fixed = listOf(SECTION_PICTURES, SECTION_VIDEOS, SECTION_SCREENSHOTS)
    return (fixed.filter(byName::containsKey) + byName.keys.filterNot { it in fixed }).map { name ->
        val group = byName.getValue(name)
        CategoryCard(name, group.size, group.first())
    }
}

/** A fixed screenful: even the last page keeps the chosen density. */
internal class CategoryNavigation(val count: Int, density: Int) {
    val columns = if (density == 9 && count > 4) 3 else 2
    val capacity = columns * columns
    val pages = ((count + capacity - 1) / capacity).coerceAtLeast(1)
    fun page(index: Int) = index.coerceAtLeast(0) / capacity
    fun select(previous: Int, target: Int?): Int = if (count == 0) -1 else
        (target ?: previous).coerceIn(0, count - 1)

    fun horizontal(index: Int, delta: Int): Int = if (index !in 0 until count) select(index, null) else
        (index + delta).coerceIn(0, count - 1)

    fun vertical(index: Int, delta: Int): Int {
        if (index !in 0 until count) return select(index, null)
        val row = index / columns
        val lastRow = (count - 1) / columns
        val next = (row + delta).coerceIn(0, lastRow)
        return if (row == next) index else (next * columns + index % columns).coerceAtMost(count - 1)
    }

    fun pageMove(index: Int, delta: Int): Int {
        if (index !in 0 until count) return select(index, null)
        val next = (page(index) + delta).coerceIn(0, pages - 1)
        return if (next == page(index)) index else (next * capacity + index % capacity).coerceAtMost(count - 1)
    }
}
