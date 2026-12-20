package com.shomer.gallery

import android.view.KeyEvent
import com.shomer.gallery.dpad.OkHold
import com.shomer.gallery.dpad.PressKey
import com.shomer.gallery.dpad.SlideshowExitPress
import org.junit.Assert.*
import org.junit.Test

class KeyOwnershipTest {
    private val center = PressKey(KeyEvent.KEYCODE_DPAD_CENTER, 1, 20)
    private val back = PressKey(KeyEvent.KEYCODE_BACK, 1, 30)

    @Test fun anUnownedRepeatOrReleaseCannotActOrEraseTheCurrentOkPress() {
        val ok = OkHold()
        ok.down(center, 0, false)
        for (other in listOf(center.copy(code = KeyEvent.KEYCODE_ENTER), center.copy(device = 2), center.copy(downTime = 19))) {
            assertFalse(ok.down(other, 1, false))
            assertFalse(ok.swallows(other, 1))
            assertFalse(ok.up(other, false))
        }
        assertTrue(ok.up(center, false))
        assertFalse(ok.up(center, false))
    }

    @Test fun heldOkActsOnceAndSwallowsOnlyItsOwnRepeats() {
        val ok = OkHold()
        assertFalse(ok.down(center, 1, false))
        assertFalse(ok.down(center, 0, false))
        assertTrue(ok.down(center, 1, false))
        assertFalse(ok.down(center, 2, false))
        assertTrue(ok.swallows(center, 2))
        assertFalse(ok.up(center, false))
        assertFalse(ok.swallows(center, 3))
    }

    @Test fun cancellationOfOkCannotBeReplayedAfterFocusLoss() {
        val ok = OkHold()
        ok.down(center, 0, true)
        assertFalse(ok.up(center, false))
        ok.down(center, 0, false)
        assertFalse(ok.up(center, true))
        assertFalse(ok.up(center, false))
        ok.down(center, 0, false)
        ok.cancel()
        assertFalse(ok.down(center, 1, false))
        assertFalse(ok.up(center, false))
    }

    @Test fun theKeyThatStoppedSlideshowCannotNavigateOnItsRepeatOrRelease() {
        val exit = SlideshowExitPress()
        exit.begin(back)
        assertTrue(exit.consume(back, up = false))
        assertTrue(exit.consume(back, up = false))
        assertFalse(exit.consume(back.copy(downTime = 50), up = false))
        assertTrue(exit.consume(back, up = true))
        assertFalse(exit.consume(back, up = true))
    }

    @Test fun aDifferentPressWorksNormallyAndFocusLossDropsTheStopOwner() {
        val exit = SlideshowExitPress()
        exit.begin(back)
        assertFalse(exit.consume(center, up = false))
        assertFalse(exit.consume(center, up = true))
        assertTrue(exit.consume(back, up = false))
        exit.cancel()
        assertFalse(exit.consume(back, up = true))
    }
}
