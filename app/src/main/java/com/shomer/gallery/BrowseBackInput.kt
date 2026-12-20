package com.shomer.gallery

/** Browse Back may clear marks or leave the list, but never both on a single press. */
internal fun handleBrowseBack(
    repeatCount: Int,
    canceled: Boolean,
    hasMarks: Boolean,
    cancelFolder: () -> Unit,
    clearMarks: () -> Unit,
    close: () -> Unit,
) {
    if (repeatCount != 0 || canceled) return
    cancelFolder()
    if (hasMarks) clearMarks() else close()
}
