package life.furrer.nine.core.ui

import android.app.Activity
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsetsController
import life.furrer.nine.core.prefs.NinePrefs

/** The base every full-screen Nine activity extends, owning the boilerplate each one would
 *  otherwise repeat: the configured (optionally monospace) theme, applied in [onCreate] so a
 *  subclass's own onCreate builds its views under it after calling super, and the hidden status
 *  bar, hidden right after every [setContentView] (the DecorView only exists from then on) and
 *  again whenever the window regains focus (a swipe-reveal or a dialog can bring the bar back).
 *
 *  Not for screens that must not look like this: translucent trampolines without UI, or anything
 *  whose theme isn't the configured one. */
abstract class NineActivity : Activity() {

    /** What [applyConfiguredTheme] applied in [onCreate], for a long-lived screen's
     *  [recreateIfFontChanged] check in onResume. */
    protected var appliedMonospaceFont = false
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appliedMonospaceFont = applyConfiguredTheme()
        appliedLight = Palette.light
    }

    private var appliedLight = false

    /** The phone's own light/dark setting changed while this screen is open: the manifest keeps
     *  the screen alive (configChanges="uiMode"), and it is repainted where it stands. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        followLook()
    }

    override fun onResume() {
        super.onResume()
        followLook()
    }

    /** Repaints this screen if the look it was drawn in is no longer the one in force. */
    protected fun followLook() {
        val light = NinePrefs.useLightTheme(this)
        Palette.light = light
        val fontChanged = NinePrefs.useMonospaceFont(this) != appliedMonospaceFont
        val lookChanged = light != appliedLight
        if (!lookChanged && !fontChanged) return
        appliedLight = light
        appliedMonospaceFont = applyConfiguredTheme()
        window.setBackgroundDrawable(ColorDrawable(Palette.BLACK))
        window.statusBarColor = Palette.BLACK
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val flag = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            window.insetsController?.setSystemBarsAppearance(if (light) flag else 0, flag)
        }
        window.decorView.repaintTree(
            if (lookChanged) Palette.translation(toLight = light) else emptyMap(),
            if (fontChanged) appliedMonospaceFont else null,
        )
        onLookChanged()
    }

    /** For what a screen draws from [Palette] itself, outside its views. */
    protected open fun onLookChanged() {}

    override fun setContentView(view: View?) {
        super.setContentView(view)
        hideStatusBar()
    }

    override fun setContentView(view: View?, params: ViewGroup.LayoutParams?) {
        super.setContentView(view, params)
        hideStatusBar()
    }

    override fun setContentView(layoutResID: Int) {
        super.setContentView(layoutResID)
        hideStatusBar()
    }

    /** The two soft keys under the screen, the same on every screen: the left one opens the
     *  screen's menu (it reaches the screen as KEYCODE_MENU) and the right one goes back (as
     *  KEYCODE_BACK). Phones that already send MENU/BACK for them are unaffected. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val mapped = when (event.keyCode) {
            KeyEvent.KEYCODE_SOFT_LEFT -> KeyEvent.KEYCODE_MENU
            KeyEvent.KEYCODE_SOFT_RIGHT -> KeyEvent.KEYCODE_BACK
            else -> return super.dispatchKeyEvent(event)
        }
        return super.dispatchKeyEvent(
            KeyEvent(
                event.downTime, event.eventTime, event.action, mapped, event.repeatCount,
                event.metaState, event.deviceId, event.scanCode, event.flags, event.source,
            ),
        )
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideStatusBar()
    }
}
