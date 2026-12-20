package com.shomer.gallery

import org.junit.Assert.*
import org.junit.Test

class ScreenStateTest {
    @Test fun aPendingAnswerBelongsToOneLiveScreen() {
        val old = WriteApproval()
        val live = WriteApproval()
        var calls = 0
        assertTrue(old.begin { calls++ })
        live.complete(true)
        assertEquals(0, calls)
        old.destroy()
        old.complete(true)
        assertFalse(old.begin { calls++ })
        assertEquals(0, calls)
        assertTrue(live.begin { calls++ })
        live.complete(true)
        live.complete(true)
        assertEquals(1, calls)
    }

    @Test fun anotherLaunchCannotReplaceThePendingCallback() {
        val state = WriteApproval()
        val calls = mutableListOf<String>()
        assertTrue(state.begin { calls += "first" })
        assertFalse(state.begin { calls += "second" })
        state.complete(true)
        assertEquals(listOf("first"), calls)
        assertTrue(state.begin { calls += "declined" })
        state.complete(false)
        assertEquals(listOf("first"), calls)
    }

    @Test fun staleLoadCannotConsumeTheViewerTarget() {
        val selection = ViewerReturnSelection()
        selection.set(8L)
        assertEquals(3L, selection.resolve(true, 3L, setOf(3L, 8L)))
        assertEquals(3L, selection.resolve(true, 3L, setOf(3L)))
        assertEquals(8L, selection.resolve(false, 3L, setOf(3L, 8L)))
        assertEquals(3L, selection.resolve(false, 3L, setOf(3L, 8L)))
    }

    @Test fun freshMissingTargetFallsBackAndDoesNotReappearLater() {
        val selection = ViewerReturnSelection()
        selection.set(8L)
        assertEquals(3L, selection.resolve(false, 3L, setOf(3L)))
        assertNull(selection.resolve(false, 9L, setOf(8L)))
    }
}
