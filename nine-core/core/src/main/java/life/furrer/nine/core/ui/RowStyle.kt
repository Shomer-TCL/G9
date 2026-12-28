package life.furrer.nine.core.ui

import android.graphics.Paint
import android.graphics.Typeface
import android.widget.TextView

/** The suite's selection convention for a plain single-line row. Dark look (Shomer modern): rounded
 *  lighter fill with a blue outline, bold. Light look: the same shape in soft blue with dark text. Rows with
 *  more than one styled element style themselves directly instead. */
fun TextView.applyRowSelectionStyle(selected: Boolean, card: Boolean = false, radiusDp: Int = 12) {
    setTextColor(if (selected) Palette.FOCUS_TEXT else Palette.GRAY_DIM)
    if (card) background = Palette.cardBackground(this, selected, radiusDp)
    else Palette.focusBackground(this, selected)
    setTypeface(typeface, if (selected) Typeface.BOLD else Typeface.NORMAL)
    paintFlags = paintFlags and Paint.UNDERLINE_TEXT_FLAG.inv()
}
