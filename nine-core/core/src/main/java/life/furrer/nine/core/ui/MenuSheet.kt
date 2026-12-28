package life.furrer.nine.core.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextPaint
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** A [enabled] = false row is dimmed and can't be chosen: OK does nothing on it and Up/Down skip
 *  over it. [key] names the key that does the same without the menu, shown at the row's end. */
data class MenuItem(val label: String, val enabled: Boolean = true, val key: String = "", val action: () -> Unit)

/** A menu row with its shortcut key drawn at the right end. */
private class MenuRow(context: Context, private val key: String) : TextView(context) {
    private val keyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 14f * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.RIGHT
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (key.isEmpty()) return
        keyPaint.typeface = typeface
        keyPaint.color = if (isSelected) Palette.FOCUS_TEXT else Palette.GRAY_MUTED
        val base = height / 2f - (keyPaint.ascent() + keyPaint.descent()) / 2
        canvas.drawText(key, width - dp(ROW_SIDE_PADDING_DP).toFloat(), base, keyPaint)
    }
}

/** Black at ~82% opacity — leaves the content behind at roughly the ~18% visibility §9.6 calls
 *  for, without touching that content view's own alpha (and having to restore it on close). */
private const val SCRIM_COLOR = 0xD2000000.toInt()
/** A lighter dim for the light look, so the blue-white sheet still stands out. */
private const val SCRIM_COLOR_LIGHT = 0x8C000000.toInt()
/** The sheet never covers more than this share of the screen; longer menus scroll. */
private const val MAX_HEIGHT_FRACTION = 0.8f
private const val ROW_TEXT_SIZE_SP = 14f
private const val ROW_SIDE_PADDING_DP = Dimens.SIDE_PADDING_DP
// Matches Dimens.ROW_VERTICAL_PADDING_DP, the same per-row padding every other list in the suite
// uses — the menu previously used a much larger 10dp here, which read as oddly loose next to
// those other rows.
private const val ROW_VERTICAL_PADDING_DP = Dimens.ROW_VERTICAL_PADDING_DP
private const val QUESTION_TEXT_SIZE_SP = 14f
private const val QUESTION_TOP_PADDING_DP = 10

/** The menu overlay from §9.6, opened by the left soft key. Hosting activities must be FrameLayout-rooted so
 *  this can sit on top as an extra child added once in onCreate, and must check
 *  [interceptKeyEvent] (from dispatchKeyEvent) or [handleKeyDown] (from onKeyDown) before their
 *  own key handling — the same "modal intercepts input first" shape as an AlertDialog, just
 *  drawn in-window instead of a separate window (needed so the screen behind stays visible,
 *  dimmed, rather than being covered opaquely). */
class MenuSheet(context: Context) : FrameLayout(context), Repaints {

    private var items: List<MenuItem> = emptyList()
    private var selectedIndex: Int = 0
    private val listContainer: LinearLayout
    private val listScroll: ScrollView
    private val questionText: TextView
    private val column: LinearLayout

    var isShowing: Boolean = false
        private set

    /** The key whose ACTION_DOWN the menu handled, until its ACTION_UP arrives — see
     *  [interceptKeyEvent]. */
    private var consumedKeyUp: Int? = null

    /** The key whose ACTION_DOWN the menu handled last, so that key's auto-repeat DOWNs - which
     *  keep coming after a held OK or digit has already chosen a row and closed the sheet - are
     *  swallowed instead of reaching the host (a held digit typing into a search field behind
     *  it, a held OK opening the row behind it). Cleared by the next fresh DOWN. */
    private var repeatingKey: Int? = null

    init {
        setBackgroundColor(if (Palette.light) SCRIM_COLOR_LIGHT else SCRIM_COLOR)
        visibility = View.GONE

        listContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        listScroll = object : ScrollView(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                // Leaves room for the question and hint, so a long menu scrolls instead of
                // pushing them off the screen.
                val cap = (resources.displayMetrics.heightPixels * MAX_HEIGHT_FRACTION).toInt() - dp(56)
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST))
            }
        }.apply {
            isVerticalScrollBarEnabled = true
            isFocusable = false
            addView(listContainer)
        }
        questionText = TextView(context).apply {
            textSize = QUESTION_TEXT_SIZE_SP
            setTextColor(Palette.GRAY_DIM)
            setPadding(dp(ROW_SIDE_PADDING_DP), dp(QUESTION_TOP_PADDING_DP), dp(ROW_SIDE_PADDING_DP), dp(ROW_VERTICAL_PADDING_DP))
        }
        val softKeys = SoftKeyBar(context).apply { set("Close", "Select", "Back") }
        val rule = View(context).apply { setBackgroundColor(Palette.DIVIDER) }
        column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.SURFACE)
            addView(rule, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)))
            addView(listScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(softKeys, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        addView(
            column,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM),
        )
    }

    override fun repaint() {
        setBackgroundColor(if (Palette.light) SCRIM_COLOR_LIGHT else SCRIM_COLOR)
        styleRows()
    }

    /** Shows [items], chosen with Up/Down and OK (this copy has no number-key picking). Callers
     *  should only pass items that apply right now. A long list scrolls with the highlight.
     *
     *  [question], when given, is shown unnumbered above the rows: what a confirmation asks, the
     *  suite's answer to an AlertDialog (see [confirm]). */
    fun show(items: List<MenuItem>, question: String? = null) {
        // In the column only while there is one, so a plain menu is laid out exactly as before.
        questionText.text = question.orEmpty()
        if (question.isNullOrEmpty()) {
            column.removeView(questionText)
        } else if (questionText.parent == null) {
            column.addView(questionText, 1, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        this.items = items
        this.selectedIndex = items.indexOfFirst { it.enabled }.coerceAtLeast(0)
        renderItems()
        visibility = View.VISIBLE
        isShowing = true
    }

    private fun renderItems() {
        listContainer.removeAllViews()
        items.forEachIndexed { index, item ->
            val row = MenuRow(context, item.key).apply {
                text = item.label
                textSize = ROW_TEXT_SIZE_SP
                includeFontPadding = false
                minHeight = dp(34)
                setPadding(dp(ROW_SIDE_PADDING_DP), dp(ROW_VERTICAL_PADDING_DP), dp(if (item.key.isBlank()) ROW_SIDE_PADDING_DP else 36), dp(ROW_VERTICAL_PADDING_DP))
            }
            listContainer.addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(6), dp(2), dp(6), dp(2))
            })
        }
        styleRows()
        listScroll.scrollTo(0, 0)
        listScroll.post { scrollToSelected() }
    }

    /** Restyles the rows in place (no rebuild), so Up/Down can keep the highlight in view. */
    private fun styleRows() {
        items.forEachIndexed { index, item ->
            val row = listContainer.getChildAt(index) as? TextView ?: return@forEachIndexed
            row.isSelected = index == selectedIndex
            row.applyRowSelectionStyle(selected = index == selectedIndex && item.enabled, card = true, radiusDp = 10)
            if (!item.enabled) row.setTextColor(Palette.GRAY_FAINT)
        }
    }

    private fun scrollToSelected() {
        val row = listContainer.getChildAt(selectedIndex) ?: return
        if (row.top < listScroll.scrollY) {
            listScroll.scrollTo(0, row.top)
        } else if (row.bottom > listScroll.scrollY + listScroll.height) {
            listScroll.scrollTo(0, row.bottom - listScroll.height)
        }
    }

    /** Asks before something that can't be undone, on the sheet rather than in a dialog — the way
     *  M9, P9 and C9 already asked: [question] above, then [yes] and [no]. Back or [no]
     *  closes it with nothing done. */
    fun confirm(question: String, yes: String, no: String = "Cancel", onYes: () -> Unit) {
        show(listOf(MenuItem(yes, action = onYes), MenuItem(no) {}), question)
    }

    fun hide() {
        visibility = View.GONE
        isShowing = false
    }

    /** For hosts that route keys through `dispatchKeyEvent`: call first, and return true when this
     *  does. While shown it takes every event, acting on ACTION_DOWN via [handleKeyDown].
     *
     *  It also swallows the ACTION_UP of the key it handled last. Choosing a row via OK or a digit
     *  closes the sheet while handling that key's ACTION_DOWN, so by the time the matching
     *  ACTION_UP arrives [isShowing] is already false, and it would otherwise fall through into
     *  the host's own OK ACTION_UP handling (confirmed on-device: choosing "New contact" via OK
     *  also opened the previously-selected contact's detail screen). Tracked by key code rather
     *  than by [isShowing] so that trailing UP is swallowed whatever the menu's visibility became
     *  while handling the DOWN. Hosts that use onKeyDown never see that UP as a press, so they keep
     *  calling [handleKeyDown] directly. */
    // Not an override of View.dispatchKeyEvent: the sheet never holds focus, so the framework
    // never routes keys to it; its host hands them over explicitly.
    fun interceptKeyEvent(event: KeyEvent): Boolean {
        if (isShowing) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                handleKeyDown(event.keyCode, event)
                consumedKeyUp = event.keyCode
            }
            return true
        }
        if (event.action == KeyEvent.ACTION_UP && event.keyCode == consumedKeyUp) {
            consumedKeyUp = null
            return true
        }
        return event.action == KeyEvent.ACTION_DOWN && handleKeyDown(event.keyCode, event)
    }

    /** @return true if the key was consumed — callers check this before their own onKeyDown
     *  handling while [isShowing]. Swallows everything while shown, even keys it doesn't
     *  otherwise act on, so nothing behind the scrim can react to a keypress meant for the menu.
     *  Up/Down move the highlight and OK invokes the highlighted row; Back or either soft key
     *  closes the sheet. */
    fun handleKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!isShowing) {
            if (event.repeatCount > 0 && keyCode == repeatingKey) return true
            repeatingKey = null
            return false
        }
        repeatingKey = keyCode
        when (keyCode) {
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT -> hide()
            KeyEvent.KEYCODE_DPAD_UP -> move(-1)
            KeyEvent.KEYCODE_DPAD_DOWN -> move(1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                // An action can open another sheet before the current physical press ends.
                // Don't let a held OK choose a row in that replacement menu.
                if (event.repeatCount == 0 && !event.isCanceled) choose(items.getOrNull(selectedIndex))
            }
        }
        return true
    }

    /** Moves the highlight one enabled row in [direction], wrapping. */
    private fun move(direction: Int) {
        if (items.none { it.enabled }) return
        do {
            selectedIndex = (selectedIndex + direction + items.size) % items.size
        } while (!items[selectedIndex].enabled)
        styleRows()
        scrollToSelected()
    }

    /** A disabled row is left alone (the menu stays open); anything else closes it and runs. */
    private fun choose(item: MenuItem?) {
        if (item != null && !item.enabled) return
        hide()
        item?.action?.invoke()
    }
}
