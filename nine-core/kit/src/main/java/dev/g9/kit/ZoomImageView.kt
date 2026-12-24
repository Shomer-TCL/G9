package dev.g9.kit

import android.content.Context
import android.graphics.Matrix
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.widget.ImageView
import life.furrer.nine.core.ui.Palette

/** The keypad's zoom steps, as times the size that fits the screen. */
internal val ZOOM_STEPS = floatArrayOf(1f, 1.5f, 2.5f, 4f, 6f)
private const val TOGGLE_STEP = 2

/** A picture fitted to the screen on black, with the keypad's zoom: [zoomIn] and [zoomOut] go one
 *  step, [fit] back to the whole picture, and [pan] moves a zoomed picture, clamped so it never
 *  leaves the screen. An animated drawable (GIF, animated WebP) starts when set and stops when
 *  replaced. */
class ZoomImageView(context: Context) : ImageView(context) {

    /** Which of [ZOOM_STEPS] is on. */
    var zoomStep = 0
        private set

    val isZoomed: Boolean get() = zoomStep > 0

    /** "2.5x", for the hint line. */
    val zoomLabel: String get() = ZOOM_STEPS[zoomStep].let { if (it % 1f == 0f) "${it.toInt()}x" else "${it}x" }

    private var panX = 0f
    private var panY = 0f

    init {
        scaleType = ScaleType.MATRIX
        setBackgroundColor(0xFF000000.toInt()) // photos always sit on black, in either look
        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyMatrix() }
    }

    val hasPicture: Boolean get() = drawable != null

    /** Replaces the picture and goes back to the whole of it. */
    fun show(picture: Drawable?) {
        (drawable as? AnimatedImageDrawable)?.stop()
        zoomStep = 0
        panX = 0f
        panY = 0f
        setImageDrawable(picture)
        applyMatrix()
        (picture as? AnimatedImageDrawable)?.start()
    }

    /** Puts a sharper copy of the same picture in place, keeping the zoom and the spot. */
    fun sharpen(picture: Drawable) {
        setImageDrawable(picture)
        applyMatrix()
    }

    /** @return false when it is already as close as it goes. */
    fun zoomIn(): Boolean = zoomTo(zoomStep + 1)

    /** @return false when the whole picture already shows. */
    fun zoomOut(): Boolean = zoomTo(zoomStep - 1)

    fun fit(): Boolean = isZoomed && zoomTo(0)

    fun toggleZoom() {
        zoomTo(if (isZoomed) 0 else TOGGLE_STEP)
    }

    private fun zoomTo(step: Int): Boolean {
        if (!hasPicture || step !in ZOOM_STEPS.indices || step == zoomStep) return false
        // The spot in the middle of the screen stays in the middle.
        val ratio = ZOOM_STEPS[step] / ZOOM_STEPS[zoomStep]
        zoomStep = step
        panX *= ratio
        panY *= ratio
        applyMatrix()
        return true
    }

    /** A quarter of the screen per key press reads as one deliberate step. */
    fun panStep(): Float = width / 4f

    fun pan(dx: Float, dy: Float) {
        if (!isZoomed) return
        panX += dx
        panY += dy
        applyMatrix()
    }

    private fun applyMatrix() {
        val d = drawable ?: return
        val dw = d.intrinsicWidth.toFloat()
        val dh = d.intrinsicHeight.toFloat()
        val vw = width.toFloat()
        val vh = height.toFloat()
        if (vw == 0f || vh == 0f || dw <= 0f || dh <= 0f) return
        val fit = minOf(vw / dw, vh / dh)
        val scale = fit * ZOOM_STEPS[zoomStep]
        val maxPanX = ((dw * scale - vw) / 2).coerceAtLeast(0f)
        val maxPanY = ((dh * scale - vh) / 2).coerceAtLeast(0f)
        panX = panX.coerceIn(-maxPanX, maxPanX)
        panY = panY.coerceIn(-maxPanY, maxPanY)
        imageMatrix = Matrix().apply {
            postScale(scale, scale)
            postTranslate((vw - dw * scale) / 2 + panX, (vh - dh * scale) / 2 + panY)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        (drawable as? AnimatedImageDrawable)?.stop()
    }
}
