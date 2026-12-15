package com.shomer.gallery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderPickerRequestsTest {
    private val requests = FolderPickerRequests()

    @Test fun newestQueryOwnsThePresentationEvenWhenAnOlderQueryFinishesLast() {
        val seen = mutableListOf<List<String>>()
        val ids = listOf(7L)
        val photo = requests.begin(ids)
        val video = requests.begin(ids)
        if (requests.accepts(video, ids, true)) seen.add(listOf("Movies/"))
        if (requests.accepts(photo, ids, true)) seen.add(listOf("Pictures/"))
        assertEquals(listOf(listOf("Movies/")), seen)
    }

    @Test fun failedNewestQueryCannotReuseTheOldRequestsList() {
        val ids = listOf(7L)
        val old = requests.begin(ids)
        val newest = requests.begin(ids)
        val errors = mutableListOf<String>()
        assertFalse(requests.accepts(old, ids, true))
        if (requests.accepts(newest, ids, true)) {
            errors += "couldn't load folders"
            requests.cancel()
        }
        assertEquals(listOf("couldn't load folders"), errors)
        assertFalse(requests.accepts(old, ids, true))
        assertFalse(requests.accepts(newest, ids, true))
    }

    @Test fun navigationOrLostFocusCannotShowTheOldResult() {
        val request = requests.begin(listOf(7L))
        assertFalse(requests.accepts(request, listOf(7L), false))
        assertFalse(requests.accepts(request, listOf(8L), true))
        requests.cancel()
        assertFalse(requests.accepts(request, listOf(7L), true))
    }

    @Test fun choosingRequiresTheSameSelectionAndConsumesOnlyOnce() {
        val ids = listOf(4L, 7L)
        val request = requests.begin(ids)
        assertFalse(requests.consume(request, listOf(4L), true))
        assertFalse(requests.consume(request, ids, false))
        assertTrue(requests.consume(request, ids, true))
        assertFalse(requests.consume(request, ids, true))
    }
}
