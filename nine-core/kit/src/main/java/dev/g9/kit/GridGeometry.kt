package dev.g9.kit

const val GRID_COLUMNS = 3
const val GRID_GAP_DP = 5
const val GRID_GUTTER_DP = 8
const val GRID_CORNER_DP = 10

/** Shared by the thumbnail request and canvas layout, including narrow displays. */
fun gridCardSide(width: Int, gutter: Int, gap: Int, columns: Int = GRID_COLUMNS): Int =
    ((width - 2 * gutter - (columns - 1) * gap) / columns.coerceAtLeast(1)).coerceAtLeast(1)
