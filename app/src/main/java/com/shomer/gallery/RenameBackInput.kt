package com.shomer.gallery

/** Holding Back can clear a name, but only a separate fresh Back closes the empty editor. */
internal fun renameBackDown(
    empty: Boolean,
    repeatCount: Int,
    canceled: Boolean,
    deletePrevious: () -> Unit,
    close: () -> Unit,
) {
    if (canceled) return
    if (!empty) deletePrevious()
    else if (repeatCount == 0) close()
}
