package com.shomer.gallery

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowseBackInputTest {
    @Test fun holdingBackAfterClearingMarksCannotLeaveTheList() {
        var hasMarks = true
        val steps = mutableListOf<String>()
        fun back(repeats: Int = 0, canceled: Boolean = false) =
            handleBrowseBack(repeats, canceled, hasMarks, { steps += "cancel folder" }, {
                steps += "clear"
                hasMarks = false
            }, { steps += "close" })
        back()
        back(repeats = 1)
        back(canceled = true)
        assertEquals(listOf("cancel folder", "clear"), steps)
        back()
        assertEquals(listOf("cancel folder", "clear", "cancel folder", "close"), steps)
    }
}
