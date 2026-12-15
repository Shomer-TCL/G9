package com.shomer.gallery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatchTransferFeedbackTest {
    @Test fun stopAtFirstFailureAndReportEarlierSuccessfulItems() {
        val attempted = mutableListOf<Int>()
        val error = batchTransferFailure(listOf(2, 3, 5, 7), "copied") {
            attempted += it
            if (it == 5) "can't read it" else null
        }
        assertEquals(listOf(2, 3, 5), attempted)
        assertEquals("copied 2 of 4; stopped: can't read it", error)
    }

    @Test fun failedFirstItemDoesNotCountAsCompleted() {
        assertEquals("moved 0 of 2; stopped: it's already there",
            batchTransferFailure(listOf(2, 3), "moved") { "it's already there" })
    }

    @Test fun anUnexpectedFailureStillReportsPreviousSuccesses() {
        val attempted = mutableListOf<Int>()
        val error = batchTransferFailure(listOf(1, 2, 3), "moved") {
            attempted += it
            if (it == 2) throw IllegalStateException("synthetic")
            null
        }
        assertEquals(listOf(1, 2), attempted)
        assertEquals("moved 1 of 3; stopped: failed: IllegalStateException", error)
    }

    @Test fun successAndSingleItemFailureKeepTheirOldContract() {
        assertNull(batchTransferFailure(listOf(1, 2), "copied") { null })
        assertEquals("can't find it", batchTransferFailure(listOf(1), "copied") { "can't find it" })
    }
}
