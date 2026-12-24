package com.shomer.gallery

internal enum class ViewerBackAction { IGNORE, EXIT_ZOOM, HIDE_DETAILS, CLOSE }

internal fun viewerBackAction(
    repeatCount: Int,
    canceled: Boolean,
    zoomed: Boolean,
    detailsShown: Boolean,
): ViewerBackAction = when {
    repeatCount != 0 || canceled -> ViewerBackAction.IGNORE
    zoomed -> ViewerBackAction.EXIT_ZOOM
    detailsShown -> ViewerBackAction.HIDE_DETAILS
    else -> ViewerBackAction.CLOSE
}

/** Moving and hitting a boundary each own their resulting display; never render both. */
internal fun viewerStep(
    index: Int,
    count: Int,
    direction: Int,
    mayBeLimited: Boolean,
    showAt: (Int) -> Unit,
    showBoundary: (String) -> Unit,
) {
    if (index !in 0 until count) return
    val target = index + direction
    if (target in 0 until count) showAt(target)
    else showBoundary(if (direction < 0) "This is the first one" else galleryEndStatus(mayBeLimited))
}
