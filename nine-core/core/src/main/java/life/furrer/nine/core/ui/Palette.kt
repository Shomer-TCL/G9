package life.furrer.nine.core.ui

import android.graphics.drawable.GradientDrawable
import android.view.View
import kotlin.math.roundToInt

/** The colour system every Nine screen shares. The names are the original dark look's (BLACK is
 *  the background, WHITE the main text); [light] swaps every role of the Shomer slate palette
 *  for a light look: cool blue background, navy text and a soft blue focus ring, which
 *  reads better than white-on-black on a small flip-phone screen in daylight. [NineActivity]
 *  sets [light] from Settings → Theme (by default the phone's own setting) before any view is
 *  built, and again when it changes under an open screen. */
object Palette {
    @JvmStatic var light: Boolean = true

    /** Background. */
    val BLACK: Int get() = if (light) 0xFFE2ECF7.toInt() else 0xFF0B0E13.toInt()
    /** Main text, the selected row's text. */
    val WHITE: Int get() = if (light) 0xFF14202E.toInt() else 0xFFF2F4F7.toInt()
    /** Unselected rows. */
    val GRAY_DIM: Int get() = if (light) 0xFF34435A.toInt() else 0xFFD0D6DE.toInt()
    /** Secondary lines (a row's meta, a subtitle). */
    val GRAY_MUTED: Int get() = if (light) 0xFF4C5B70.toInt() else 0xFF9AA4B2.toInt()
    /** Hints, headers, disabled rows. */
    val GRAY_FAINT: Int get() = if (light) 0xFF53647A.toInt() else 0xFF6B7480.toInt()
    val DIVIDER: Int get() = if (light) 0xFFBFD1E6.toInt() else 0xFF232A35.toInt()
    /** Card, secondary card, and keypad footer match Launcher modern-1. */
    val SURFACE: Int get() = if (light) 0xFFF1F7FD.toInt() else 0xFF161B22.toInt()
    val SURFACE_ALT: Int get() = if (light) 0xFFD5E3F2.toInt() else 0xFF1C222B.toInt()
    val SOFT_BAR: Int get() = if (light) 0xFFCFDFF0.toInt() else 0xFF10141A.toInt()
    val GREEN: Int get() = if (light) 0xFF17703D.toInt() else 0xFF89E1A7.toInt()
    val RED: Int get() = if (light) 0xFFB3261E.toInt() else 0xFFCF6679.toInt()
    /** The focused row's fill. */
    val FOCUS_BG: Int get() = if (light) 0xFFA9CBF1.toInt() else 0xFF1E2A3C.toInt()
    /** The focused row's text. */
    val FOCUS_TEXT: Int get() = if (light) 0xFF0A2540.toInt() else 0xFFFFFFFF.toInt()
    /** A thin bar at the focused row's left edge, so focus shows even on a washed-out screen. */
    val ACCENT: Int get() = if (light) 0xFF1B57B0.toInt() else 0xFF3D8BFF.toInt()

    /** Shomer modern look (modern-1): the dark look uses the store palette (slate background,
     *  blue accent). Focus is a rounded, lighter fill with a 2dp blue outline. */
    @JvmStatic
    fun focusBackground(view: View, selected: Boolean) {
        if (!selected) { view.background = null; return }
        val d = view.resources.displayMetrics.density
        view.background = GradientDrawable().apply {
            cornerRadius = 10 * d
            setColor(FOCUS_BG)
            setStroke((2 * d).roundToInt(), ACCENT)
        }
    }

    /** A compact Shomer card: always a surface, selected adds the 2dp blue outline. */
    fun cardBackground(view: View, selected: Boolean = false, radiusDp: Int = 12): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = view.dp(radiusDp).toFloat()
            setColor(if (selected) FOCUS_BG else SURFACE)
            setStroke(view.dp(if (selected) 2 else 1).coerceAtLeast(1), if (selected) ACCENT else DIVIDER)
        }

    /** A text box being typed in: its own fill, inside the same 2dp outline as a focused row. */
    fun fieldBackground(view: View) {
        val d = view.resources.displayMetrics.density
        view.background = GradientDrawable().apply {
            cornerRadius = 6 * d
            setColor(SURFACE_ALT)
            setStroke((2 * d).roundToInt(), ACCENT)
        }
    }

    /** What each page, text and line color of one look is in the other. The focus colors are left
     *  out: a focused row is drawn afresh by whoever owns it. */
    internal fun translation(toLight: Boolean): Map<Int, Int> {
        fun all() = listOf(BLACK, WHITE, GRAY_DIM, GRAY_MUTED, GRAY_FAINT, DIVIDER, GREEN, RED, SURFACE, SURFACE_ALT, SOFT_BAR)
        val now = light
        light = !toLight
        val from = all()
        light = toLight
        val to = all()
        light = now
        return from.zip(to).toMap()
    }

    private const val PASTEL_MAX_SATURATION = 0.45
    private const val PASTEL_LIGHTNESS = 0.72

    /** CalDAV servers hand out saturated web colors (#FF0000, #0000FF) that glare on true
     *  black. Converts to HSL, clamps saturation to at most 0.45 and fixes lightness at ~0.72 —
     *  a consistent pastel band regardless of how saturated or dark the source color was —
     *  while preserving hue, so calendars stay visually distinguishable. */
    fun pastelize(argb: Int): Int {
        val a = (argb ushr 24) and 0xFF
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF

        val (h, s, _) = rgbToHsl(r, g, b)
        val (nr, ng, nb) = hslToRgb(h, minOf(s, PASTEL_MAX_SATURATION), PASTEL_LIGHTNESS)
        return (a shl 24) or (nr shl 16) or (ng shl 8) or nb
    }

    /** @return (hue in [0, 360), saturation in [0, 1], lightness in [0, 1]) */
    fun rgbToHsl(r: Int, g: Int, b: Int): Triple<Double, Double, Double> {
        val rf = r / 255.0
        val gf = g / 255.0
        val bf = b / 255.0
        val max = maxOf(rf, gf, bf)
        val min = minOf(rf, gf, bf)
        val l = (max + min) / 2.0
        if (max == min) return Triple(0.0, 0.0, l)

        val d = max - min
        val s = if (l > 0.5) d / (2.0 - max - min) else d / (max + min)
        val h = 60.0 * when (max) {
            rf -> ((gf - bf) / d + (if (gf < bf) 6.0 else 0.0))
            gf -> (bf - rf) / d + 2.0
            else -> (rf - gf) / d + 4.0
        }
        return Triple(h, s, l)
    }

    /** Inverse of [rgbToHsl]. @return (r, g, b) each in [0, 255]. */
    fun hslToRgb(h: Double, s: Double, l: Double): Triple<Int, Int, Int> {
        if (s == 0.0) {
            val v = toByte(l)
            return Triple(v, v, v)
        }
        val q = if (l < 0.5) l * (1 + s) else l + s - l * s
        val p = 2 * l - q
        val hk = h / 360.0
        return Triple(
            toByte(hueToRgbChannel(p, q, hk + 1.0 / 3.0)),
            toByte(hueToRgbChannel(p, q, hk)),
            toByte(hueToRgbChannel(p, q, hk - 1.0 / 3.0)),
        )
    }

    private fun hueToRgbChannel(p: Double, q: Double, tIn: Double): Double {
        var t = tIn
        if (t < 0) t += 1.0
        if (t > 1) t -= 1.0
        return when {
            t < 1.0 / 6.0 -> p + (q - p) * 6.0 * t
            t < 1.0 / 2.0 -> q
            t < 2.0 / 3.0 -> p + (q - p) * (2.0 / 3.0 - t) * 6.0
            else -> p
        }
    }

    private fun toByte(value: Double): Int = (value * 255.0).roundToInt().coerceIn(0, 255)

    /** Sort key for arranging a set of colors into a visually smooth rainbow — what a
     *  color-picker grid should order its swatches by, instead of whatever order the data
     *  happened to arrive in (alphabetical by a CalDAV color's own name, insertion order of a
     *  hand-authored preset list, ...). Used by both `ColorPickerActivity` callers, C9's
     *  `EventStore.queryEventColors` and M9's unread-marker presets, rather than each sorting
     *  independently, so "what order do swatches appear in" stays one shared rule.
     *
     *  Primarily hue, but a near-zero-saturation color (gray, or close to it) gets pushed after
     *  every real hue instead of sorting by its own [rgbToHsl] hue value — [rgbToHsl] defines hue
     *  as `0` whenever `max == min` (saturation 0), which would otherwise land every gray right
     *  next to pure reds (hue `0` too) rather than grouped sensibly with the other neutrals. */
    fun paletteSortKey(argb: Int): Double {
        val (h, s, l) = rgbToHsl((argb ushr 16) and 0xFF, (argb ushr 8) and 0xFF, argb and 0xFF)
        return if (s < 0.15) 1000.0 + l else h
    }
}
