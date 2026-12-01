package life.furrer.nine.core.ui

import android.app.Activity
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
    when {
        light && useMonospace -> setTheme(R.style.Theme_Nine_Light_Monospace)
        light -> setTheme(R.style.Theme_Nine_Light)
        useMonospace -> setTheme(R.style.Theme_Nine_Monospace)
    }
    return useMonospace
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
