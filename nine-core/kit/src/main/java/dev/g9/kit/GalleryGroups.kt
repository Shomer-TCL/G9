package dev.g9.kit

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** How the gallery's cards are put in sections. [id] is what is remembered; [label] is shown. */
enum class GalleryGroup(val id: String, val label: String) {
    TYPE("type", "Type"),
    DAY("day", "Day"),
    WEEK("week", "Week"),
    MONTH("month", "Month"),
    NONE("none", "None");

    /** The next choice, wrapping round. */
    fun next(): GalleryGroup = entries[(ordinal + 1) % entries.size]

    companion object {
        fun from(id: String?): GalleryGroup = entries.firstOrNull { it.id == id } ?: TYPE
    }
}

const val SECTION_PICTURES = "Pictures"
const val SECTION_VIDEOS = "Videos"
const val SECTION_SCREENSHOTS = "Screenshots"

/** The section [item] belongs in by type: videos, screenshots, pictures (the camera's folders and
 *  Pictures itself), and any other folder under its own name. */
fun typeSection(item: GalleryItem): String {
    if (item.isVideo) return SECTION_VIDEOS
    val folder = item.folder.trim()
    return when {
        folder.contains("screenshot", ignoreCase = true) -> SECTION_SCREENSHOTS
        folder.isEmpty() || PICTURE_FOLDERS.any { folder.equals(it, ignoreCase = true) } -> SECTION_PICTURES
        // The camera app makes folders such as DCIM/100MEDIA.
        item.path?.contains("/DCIM/", ignoreCase = true) == true -> SECTION_PICTURES
        else -> folder
    }
}

private val PICTURE_FOLDERS = listOf("Camera", "DCIM", "Pictures")
private val FIXED_SECTIONS = listOf(SECTION_PICTURES, SECTION_VIDEOS, SECTION_SCREENSHOTS)

/** [items] in sections, the newest first inside each. By type: pictures, videos, screenshots, then
 *  the other folders, the one added to last first. By date: the newest section first. */
fun buildGroupedRows(
    items: List<GalleryItem>,
    group: GalleryGroup,
    today: LocalDate,
    zone: ZoneId = ZoneId.systemDefault(),
    firstDayOfWeek: DayOfWeek = DayOfWeek.SUNDAY,
    locale: Locale = Locale.getDefault(),
): List<GalleryRow> {
    val sorted = items.sortedByDescending { it.addedAtMs }
    if (group == GalleryGroup.NONE) return sorted.map { GalleryRow.Item(it) }
    // groupBy keeps the order sections are first met in, which is newest first.
    val sections: List<Pair<String, List<GalleryItem>>> = when (group) {
        GalleryGroup.TYPE -> {
            val byName = sorted.groupBy(::typeSection)
            FIXED_SECTIONS.mapNotNull { name -> byName[name]?.let { name to it } } +
                byName.filterKeys { it !in FIXED_SECTIONS }.toList()
        }
        else -> sorted.groupBy { item ->
            sectionStart(Instant.ofEpochMilli(item.addedAtMs).atZone(zone).toLocalDate(), group, firstDayOfWeek)
        }.map { (start, inSection) -> dateLabel(start, group, today, firstDayOfWeek, locale) to inSection }
    }
    val rows = ArrayList<GalleryRow>(sorted.size + sections.size)
    for ((label, inSection) in sections) {
        rows += GalleryRow.DayHeader(label, inSection.size)
        inSection.mapTo(rows) { GalleryRow.Item(it) }
    }
    return rows
}

private fun sectionStart(day: LocalDate, group: GalleryGroup, firstDayOfWeek: DayOfWeek): LocalDate = when (group) {
    GalleryGroup.WEEK -> day.with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
    GalleryGroup.MONTH -> day.withDayOfMonth(1)
    else -> day
}

/** "Today", "Yesterday", "Mon 21 Dec", with the year when it isn't this one. */
fun dayText(day: LocalDate, today: LocalDate, locale: Locale = Locale.getDefault()): String = when (day) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> day.format(DateTimeFormatter.ofPattern(if (day.year == today.year) "EEE d MMM" else "EEE d MMM yyyy", locale))
}

private fun dateLabel(start: LocalDate, group: GalleryGroup, today: LocalDate, firstDayOfWeek: DayOfWeek, locale: Locale): String {
    val year = if (start.year == today.year) "" else " ${start.year}"
    return when (group) {
        GalleryGroup.WEEK -> {
            val thisWeek = sectionStart(today, group, firstDayOfWeek)
            when (start) {
                thisWeek -> "This week"
                thisWeek.minusWeeks(1) -> "Last week"
                else -> "Week of " + start.format(DateTimeFormatter.ofPattern("d MMM", locale)) + year
            }
        }
        GalleryGroup.MONTH -> start.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale))
        else -> dayText(start, today, locale)
    }
}

/** Where each row of a grouped list sits in a grid of [columns] cards: a header takes a line of
 *  its own and every section starts on a new line. Selection is an index into [rows]. */
class GalleryGrid(val rows: List<GalleryRow>, val columns: Int) {

    /** One line on the screen: [first] to [last] (inclusive) of [rows]. */
    data class Line(val first: Int, val last: Int, val isHeader: Boolean)

    val lines: List<Line>
    private val lineOf = IntArray(rows.size)

    init {
        val built = ArrayList<Line>()
        var i = 0
        while (i < rows.size) {
            val start = i
            if (rows[i] is GalleryRow.DayHeader) {
                i++
                built += Line(start, start, isHeader = true)
            } else {
                while (i < rows.size && rows[i] is GalleryRow.Item && i - start < columns) i++
                built += Line(start, i - 1, isHeader = false)
            }
            for (k in start until i) lineOf[k] = built.lastIndex
        }
        lines = built
    }

    val firstItem: Int? = rows.indexOfFirst { it is GalleryRow.Item }.takeIf { it >= 0 }
    val lastItem: Int? = rows.indexOfLast { it is GalleryRow.Item }.takeIf { it >= 0 }

    fun line(index: Int): Int = lineOf.getOrElse(index) { 0 }

    fun item(index: Int): GalleryItem? = (rows.getOrNull(index) as? GalleryRow.Item)?.item

    /** The card before (-1) or after (+1) [index], over section borders. */
    fun sideways(index: Int, direction: Int): Int {
        var at = index + direction
        while (at in rows.indices && rows[at] !is GalleryRow.Item) at += direction
        return if (at in rows.indices) at else index
    }

    /** [count] lines of cards up (-) or down (+), in the same column where that line has one. */
    fun vertical(index: Int, count: Int): Int {
        if (index !in rows.indices || rows[index] !is GalleryRow.Item) return firstItem ?: index
        val column = index - lines[lineOf[index]].first
        val direction = if (count < 0) -1 else 1
        var left = if (count < 0) -count else count
        var line = lineOf[index]
        var reached = line
        while (left > 0) {
            line += direction
            val next = lines.getOrNull(line) ?: break
            if (next.isHeader) continue
            reached = line
            left--
        }
        if (reached == lineOf[index]) return index
        val target = lines[reached]
        return minOf(target.first + column, target.last)
    }

    /** The first card of the section after (+1) this one, or of this one and then the one before
     *  it (-1), as "previous" works in a music player. */
    fun section(index: Int, direction: Int): Int {
        if (index !in rows.indices) return index
        var header = index
        while (header > 0 && rows[header] !is GalleryRow.DayHeader) header--
        if (direction < 0) {
            val start = if (rows[header] is GalleryRow.DayHeader) header + 1 else header
            return if (index > start) start else galleryDayJump(rows, index, -1) ?: start
        }
        return galleryDayJump(rows, index, 1) ?: index
    }
}
