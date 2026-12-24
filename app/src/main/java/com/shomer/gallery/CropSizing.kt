package com.shomer.gallery

/** Square or rotated crops can already be narrower than the ordinary nudge minimum. */
internal fun resizeCropEdge(origin: Float, edge: Float, delta: Float, minimum: Float): Float {
    if (delta == 0f) return edge
    val lowerBound = minOf(origin + minimum, edge, 1f)
    return (edge + delta).coerceIn(lowerBound, 1f)
}

/** A crop box as parts (0..1) of the picture. */
internal data class CropBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top

    fun moved(dx: Float, dy: Float): CropBox {
        val x = dx.coerceIn(minOf(-left, 0f), maxOf(1f - right, 0f))
        val y = dy.coerceIn(minOf(-top, 0f), maxOf(1f - bottom, 0f))
        return CropBox(left + x, top + y, right + x, bottom + y)
    }

    /** The far corner moved by [dw], [dh]. With a fixed [shape] (width over height, in parts)
     *  either one grows or shrinks the whole box, which stays inside the picture. */
    fun sized(dw: Float, dh: Float, shape: Float?, minimum: Float): CropBox {
        if (shape == null) {
            return copy(
                right = resizeCropEdge(left, right, dw, minimum),
                bottom = resizeCropEdge(top, bottom, dh, minimum),
            )
        }
        val grow = if (dw != 0f) dw else dh
        if (grow == 0f) return this
        // The longer side takes the step; the smallest box keeps its shorter side at minimum.
        val least = minOf(width, if (shape >= 1f) minimum * shape else minimum)
        val most = minOf(1f, shape)
        val w = (width + if (shape >= 1f) grow else grow * shape).coerceIn(minOf(least, most), most)
        return around(w, w / shape)
    }

    /** The biggest box of this [shape] in about this box's place and size. */
    fun shaped(shape: Float): CropBox {
        var w = kotlin.math.sqrt(width * height * shape)
        var h = w / shape
        val fit = minOf(1f, 1f / w, 1f / h)
        w *= fit
        h *= fit
        return around(w, h)
    }

    /** A [w] by [h] box with this one's middle, pushed back inside the picture. */
    private fun around(w: Float, h: Float): CropBox {
        val x = ((left + right - w) / 2).coerceIn(0f, maxOf(0f, 1f - w))
        val y = ((top + bottom - h) / 2).coerceIn(0f, maxOf(0f, 1f - h))
        return CropBox(x, y, minOf(1f, x + w), minOf(1f, y + h))
    }

    companion object {
        /** What a new crop starts from: most of the picture, so the box can be seen. */
        val START = CropBox(0.1f, 0.1f, 0.9f, 0.9f)
    }
}

/** The shapes the crop box can be held to. */
internal enum class CropShape(val label: String, val ratio: Float?) {
    FREE("Free", null),
    SQUARE("Square", 1f),
    WIDE_4_3("4:3", 4f / 3f),
    TALL_3_4("3:4", 3f / 4f),
    WIDE_16_9("16:9", 16f / 9f),
    TALL_9_16("9:16", 9f / 16f);

    fun next(): CropShape = entries[(ordinal + 1) % entries.size]

    /** The same shape after the picture under it was turned a quarter. */
    fun turned(): CropShape = when (this) {
        WIDE_4_3 -> TALL_3_4
        TALL_3_4 -> WIDE_4_3
        WIDE_16_9 -> TALL_9_16
        TALL_9_16 -> WIDE_16_9
        else -> this
    }

    /** Width over height in parts of a picture of this many pixels. */
    fun inParts(pictureWidth: Int, pictureHeight: Int): Float? = ratio?.let { it * pictureHeight / pictureWidth }
}
