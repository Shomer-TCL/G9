/*
 * Shomer D-pad layer for G9: the OK key behaves the same on every screen. A short press acts
 * when the key comes back up; holding it runs the screen's second action once instead.
 */
package com.shomer.gallery.dpad

import android.view.KeyEvent

/** Centre, Enter and keypad Enter all count as the OK key. */
fun isOk(keyCode: Int): Boolean =
    keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
        keyCode == KeyEvent.KEYCODE_ENTER ||
        keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER

/**
 * Tells a short OK press from a held one, for screens that read keys in onKeyDown/onKeyUp.
 * Only a press whose first DOWN reached the screen counts, so the UP left over after the
 * menu sheet chose a row on DOWN never clicks the row behind it.
 */
class OkHold {
    private var armed = false
    private var held = false

    /** @return true on the first key repeat: run the context action now (once). */
    fun down(event: KeyEvent): Boolean {
        if (event.repeatCount == 0) {
            armed = true
            held = false
            return false
        }
        if (!armed || held) return false
        held = true
        return true
    }

    /** True for the repeats that keep coming after a hold acted; the screen swallows them so
     *  they can't reach a menu the hold just opened. */
    fun swallows(event: KeyEvent): Boolean = held && event.repeatCount > 0

    /** @return true when the release is a plain click (not after a hold, not a stray UP). */
    fun up(event: KeyEvent): Boolean {
        val click = armed && !held && !event.isCanceled
        armed = false
        held = false
        return click
    }
}
