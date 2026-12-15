package com.shomer.gallery

/** Square or rotated crops can already be narrower than the ordinary nudge minimum. */
internal fun resizeCropEdge(origin: Float, edge: Float, delta: Float, minimum: Float): Float {
    if (delta == 0f) return edge
    val lowerBound = minOf(origin + minimum, edge, 1f)
    return (edge + delta).coerceIn(lowerBound, 1f)
}
