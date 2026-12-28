package life.furrer.nine.core.ui

import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import life.furrer.nine.core.prefs.NinePrefs

private const val TEXT_SIZE_SP = 13f
private const val VERTICAL_PADDING_DP = 4
private const val KEYS_TEXT_SIZE_SP = 14f

/** The height of [SoftKeyBar], fixed so a screen can keep that much free under its content. */
const val SOFT_KEY_BAR_DP = 30

/** What the left soft key, OK and the right soft key do now, each above its own key. */
class SoftKeyBar(context: Context) : LinearLayout(context) {
    private val left = label(Gravity.START)
    private val middle = label(Gravity.CENTER)
    private val right = label(Gravity.END)

    init {
        orientation = HORIZONTAL
        setBackgroundColor(Palette.SOFT_BAR)
        val side = dp(8)
        setPadding(side, 0, side, 0)
        for (view in listOf(left, middle, right)) addView(view, LayoutParams(0, dp(SOFT_KEY_BAR_DP), 1f))
    }

    private fun label(side: Int) = TextView(context).apply {
        textSize = KEYS_TEXT_SIZE_SP
        typeface = Typeface.create(typeface, Typeface.BOLD)
        setTextColor(Palette.WHITE)
        gravity = side or Gravity.CENTER_VERTICAL
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    fun set(leftKey: String, ok: String, rightKey: String) {
        left.text = leftKey
        middle.text = ok
        right.text = rightKey
    }
}

/** Puts a [SoftKeyBar] at the bottom of the window, under [content], which gives up that much. */
fun Activity.addSoftKeyBar(content: View, leftKey: String, ok: String, rightKey: String) {
    (content.layoutParams as? ViewGroup.MarginLayoutParams)?.let {
        it.bottomMargin = content.dp(SOFT_KEY_BAR_DP)
        content.layoutParams = it
    }
    val bar = SoftKeyBar(this).apply {
        set(leftKey, ok, rightKey)
        // Under a menu sheet, whichever of the two was added last.
        z = -1f
    }
    addContentView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
}

/** The foot of a screen: a line of hints or news, and under it what the soft keys and OK do.
 *  The hint line can be turned off in Settings; news ([say]) and the key names always show. */
class HintBar(context: Context) : LinearLayout(context) {

    private val textView: TextView
    private val keys = SoftKeyBar(context)
    private var hint = ""
    private var news: String? = null
    private val endNews = Runnable {
        news = null
        render()
    }

    init {
        orientation = VERTICAL
        // Its own background, so it stays readable under the always-black photo viewer too.
        setBackgroundColor(Palette.SOFT_BAR)
        val divider = View(context).apply { setBackgroundColor(Palette.DIVIDER) }
        addView(divider, LayoutParams(LayoutParams.MATCH_PARENT, dp(1)))

        textView = TextView(context).apply {
            textSize = TEXT_SIZE_SP
            includeFontPadding = false
            setPadding(dp(8), dp(VERTICAL_PADDING_DP), dp(8), 0)
        }
        addView(textView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        keys.visibility = View.GONE
        addView(keys, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        render()
    }

    /** "It can be turned off in Settings" — checked on every call rather than observed live,
     *  since every call site already re-invokes this on every render/state change, so a setting
     *  flipped while this screen is in the background still takes effect the next time it
     *  renders anything (its own onResume, if nothing else). */
    fun setText(text: String) {
        hint = text
        render()
    }

    fun setSoftKeys(leftKey: String, ok: String, rightKey: String) {
        keys.set(leftKey, ok, rightKey)
        keys.visibility = View.VISIBLE
    }

    /** Shows what just happened, over the hint, for long enough to read: a hint set meanwhile
     *  waits its turn instead of wiping the message at once. */
    fun say(message: String) {
        removeCallbacks(endNews)
        news = message
        render()
        postDelayed(endNews, (NEWS_MS + message.length * NEWS_MS_PER_LETTER).coerceAtMost(NEWS_MAX_MS))
    }

    /** Takes [say]'s message away early, for the next step to speak. */
    fun hush() {
        removeCallbacks(endNews)
        news = null
        render()
    }

    private fun render() {
        val text = news ?: hint
        textView.maxLines = if (news != null) 4 else 2
        textView.setTextColor(if (news != null) Palette.WHITE else Palette.GRAY_MUTED)
        if (textView.text.toString() != text) textView.text = text
        val show = text.isNotEmpty() && (news != null || NinePrefs.showHintBar(context))
        textView.visibility = if (show) View.VISIBLE else View.GONE
    }

    private companion object {
        const val NEWS_MS = 3_000L
        const val NEWS_MS_PER_LETTER = 60L
        const val NEWS_MAX_MS = 10_000L
    }
}
