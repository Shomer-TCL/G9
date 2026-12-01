package life.furrer.nine.core.ui

import android.app.Activity
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup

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
    }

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
