package com.shomer.gallery

internal data class RenameDeleteRange(val start: Int, val end: Int)

/** A selection is deleted as-is; a caret only deletes the preceding complete character. */
internal fun renameBackspaceRange(
    length: Int,
    selectionStart: Int,
    selectionEnd: Int,
    precedingBoundary: (Int) -> Int,
): RenameDeleteRange? {
    val start = selectionStart.coerceIn(0, length)
    val end = selectionEnd.coerceIn(0, length)
    if (start != end) return RenameDeleteRange(minOf(start, end), maxOf(start, end))
    if (end == 0) return null
    val before = precedingBoundary(end)
    return if (before in 0 until end) RenameDeleteRange(before, end) else null
}
