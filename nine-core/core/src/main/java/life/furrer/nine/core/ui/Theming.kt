package life.furrer.nine.core.ui

import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import life.furrer.nine.core.R
import life.furrer.nine.core.prefs.NinePrefs

/** Call before setContentView (ideally right at the top of onCreate) so the optional monospace
 *  font setting applies — every plain TextView picks it up via the theme's default style (see
 *  Theme.Nine.Monospace in nine_themes.xml), including ones rebuilt later, with no per-view
 *  changes. Returns the value it applied, so long-lived activities (see recreateIfFontChanged)
 *  can remember what they were created with. [NineActivity] calls it for every screen. */
fun Activity.applyConfiguredTheme(): Boolean {
    val useMonospace = NinePrefs.useMonospaceFont(this)
    val light = NinePrefs.useLightTheme(this)
    Palette.light = light
    setTheme(
        when {
            light && useMonospace -> R.style.Theme_Nine_Light_Monospace
            light -> R.style.Theme_Nine_Light
            useMonospace -> R.style.Theme_Nine_Monospace
            else -> R.style.Theme_Nine
        },
    )
    return useMonospace
}

/** A view that keeps colors of its own (in a Paint, or by which row is focused) and takes them
 *  from [Palette] again when the look changes under an open screen. */
interface Repaints {
    fun repaint()
}

/** Gives every view below this one the other look's colors in place, so nothing typed, chosen,
 *  scrolled or playing is lost. [Palette.light] already is the new look. */
internal fun View.repaintTree(colors: Map<Int, Int>, monospace: Boolean? = null) {
    (background as? ColorDrawable)?.color?.let(colors::get)?.let(::setBackgroundColor)
    if (this is TextView) {
        colors[currentTextColor]?.let(::setTextColor)
        // In-place change preserves input text, selection, scroll and media controllers.
        monospace?.let { enabled ->
            val style = typeface?.style ?: Typeface.NORMAL
            setTypeface(if (enabled) Typeface.MONOSPACE else Typeface.SANS_SERIF, style)
        }
    }
    if (this is EditText && background is GradientDrawable) Palette.fieldBackground(this)
    if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).repaintTree(colors, monospace)
    // After its children: it may style some of them itself.
    if (this is Repaints) repaint()
    invalidate()
}

/** setTheme() only affects views created afterward, so an activity that stays alive in the
 *  background (a launcher's own home screen, unlike every other screen here which is freshly
 *  started each time) won't pick up a font change made while some other screen was in front —
 *  its own onResume must notice and recreate() itself. Returns true if it did, so callers can
 *  skip the rest of onResume's work that pass. */
fun Activity.recreateIfFontChanged(appliedMonospaceFont: Boolean): Boolean {
    if (NinePrefs.useMonospaceFont(this) != appliedMonospaceFont) {
        recreate()
        return true
    }
    return false
}

/** Same idea for AlertDialogs, which use their own dialog theme rather than the activity's. */
fun Activity.dialogThemeResId(): Int {
    val mono = NinePrefs.useMonospaceFont(this)
    return if (NinePrefs.useLightTheme(this)) {
        if (mono) R.style.Theme_Nine_Dialog_Light_Monospace else R.style.Theme_Nine_Dialog_Light
    } else {
        if (mono) R.style.Theme_Nine_Dialog_Monospace else R.style.Theme_Nine_Dialog
    }
}
