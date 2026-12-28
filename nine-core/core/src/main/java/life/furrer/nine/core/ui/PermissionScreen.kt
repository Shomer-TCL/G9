package life.furrer.nine.core.ui

import android.content.Context
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** §9.13's "first run" screen — a plain black screen naming what's needed and why, with no
 *  persisted "have I shown this before" flag: showing it any time the activity's required
 *  permission isn't currently granted (not just on the very first-ever launch) naturally covers
 *  both the first run and "explains and offers to ask again" after a denial in one screen. `OK`
 *  (`DPAD_CENTER`/`ENTER`) re-issues the permission request; `BACK` leaves the app, since there's
 *  nothing useful to show without it. Hosting activities add this as an extra `FrameLayout` child
 *  on top of their normal content (same shape as [MenuSheet]) and check [interceptKeyEvent]
 *  (from dispatchKeyEvent) or [handleKeyDown] (from onKeyDown) before their own key handling. */
class PermissionScreen(context: Context) : FrameLayout(context), Repaints {

    var onGrant: () -> Unit = {}
    var onLeave: () -> Unit = {}

    var isShowing: Boolean = false
        private set

    private val messageView: TextView = TextView(context).apply {
        textSize = 14f
        includeFontPadding = false
        gravity = Gravity.CENTER_VERTICAL
        setTextColor(Palette.GRAY_DIM)
        setPadding(dp(14), dp(14), dp(14), dp(14))
    }

    init {
        setBackgroundColor(Palette.BLACK)
        visibility = View.GONE

        val hint = SoftKeyBar(context).apply { set("", "Allow", "Exit") }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply {
                text = "Photos and videos"
                applyRole(TextRole.TITLE)
                setPadding(dp(12), dp(14), dp(12), dp(6))
            })
            addView(messageView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                setMargins(dp(8), dp(4), dp(8), dp(8))
            })
            addView(hint)
        }
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun repaint() {
        messageView.background = Palette.cardBackground(messageView)
    }

    fun show(message: String) {
        repaint()
        messageView.text = message
        visibility = View.VISIBLE
        isShowing = true
    }

    fun hide() {
        visibility = View.GONE
        isShowing = false
    }

    /** For hosts that route keys through `dispatchKeyEvent`: call first, and return true when this
     *  does. While shown it swallows every event, so nothing behind it reacts, and acts on
     *  ACTION_DOWN via [handleKeyDown]. */
    fun interceptKeyEvent(event: KeyEvent): Boolean {
        if (!isShowing) return false
        if (event.action == KeyEvent.ACTION_DOWN) handleKeyDown(event.keyCode)
        return true
    }

    /** @return true if the key was consumed — callers check this before their own key handling
     *  while [isShowing], the same "modal intercepts input first" shape as [MenuSheet]. */
    fun handleKeyDown(keyCode: Int): Boolean {
        if (!isShowing) return false
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> onGrant()
            KeyEvent.KEYCODE_BACK -> onLeave()
        }
        return true
    }
}
