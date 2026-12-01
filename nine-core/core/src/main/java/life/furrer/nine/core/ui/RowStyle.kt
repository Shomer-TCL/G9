package life.furrer.nine.core.ui

import android.graphics.Paint
import android.graphics.Typeface
import android.widget.TextView

/** The suite's selection convention for a plain single-line row. Dark look: white + underline
 *  vs. dim gray. Light look: dark text on a soft blue bar, bold, vs. plain dark gray. Rows with
 *  more than one styled element style themselves directly instead. */
fun TextView.applyRowSelectionStyle(selected: Boolean) {
    setTextColor(if (selected) Palette.FOCUS_TEXT else Palette.GRAY_DIM)
    if (Palette.light) {
        setBackgroundColor(if (selected) Palette.FOCUS_BG else 0)
        setTypeface(typeface, if (selected) Typeface.BOLD else Typeface.NORMAL)
        paintFlags = paintFlags and Paint.UNDERLINE_TEXT_FLAG.inv()
    } else {
        paintFlags = if (selected) {
            paintFlags or Paint.UNDERLINE_TEXT_FLAG
        } else {
            paintFlags and Paint.UNDERLINE_TEXT_FLAG.inv()
        }
    }
}
