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
internal data class PressKey(val code: Int, val device: Int, val downTime: Long) {
    constructor(event: KeyEvent) : this(event.keyCode, event.deviceId, event.downTime)
}

class OkHold {
    private var owner: PressKey? = null
    private var held = false

    fun cancel() {
        owner = null
        held = false
    }

    /** @return true on the first repeat of this press: run its context action once. */
    fun down(event: KeyEvent): Boolean = down(PressKey(event), event.repeatCount, event.isCanceled)

    internal fun down(key: PressKey, repeats: Int, canceled: Boolean): Boolean {
        if (repeats == 0) {
            cancel()
            if (!canceled) owner = key
            return false
        }
        if (owner != key || held || canceled) return false
        held = true
        return true
    }

    /** Swallow only repeats of the press that opened a menu. */
    fun swallows(event: KeyEvent): Boolean = swallows(PressKey(event), event.repeatCount)

    internal fun swallows(key: PressKey, repeats: Int): Boolean = owner == key && held && repeats > 0

    /** @return true when this press is a short, non-canceled click. */
    fun up(event: KeyEvent): Boolean = up(PressKey(event), event.isCanceled)

    internal fun up(key: PressKey, canceled: Boolean): Boolean {
        if (owner != key) return false
        val click = !held && !canceled
        cancel()
        return click
    }
}

/** A press that stopped a slideshow stays consumed until its own UP. */
internal class SlideshowExitPress {
    private var owner: PressKey? = null

    fun begin(key: PressKey) { owner = key }

    fun cancel() { owner = null }

    fun consume(key: PressKey, up: Boolean): Boolean {
        if (owner != key) return false
        if (up) cancel()
        return true
    }
}
