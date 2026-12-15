package com.shomer.gallery

import org.junit.Assert.assertEquals
import org.junit.Test

class RenameBackInputTest {
    @Test fun repeatCanClearTheNameButOnlyFreshBackClosesTheEmptyEditor() {
        var length = 2
        var closes = 0
        fun back(repeats: Int = 0, canceled: Boolean = false) =
            renameBackDown(length == 0, repeats, canceled, { length-- }, { closes++ })
        back()
        back(repeats = 1)
        back(repeats = 2)
        back(canceled = true)
        assertEquals(0, length)
        assertEquals(0, closes)

        back()
        assertEquals(1, closes)
    }

    @Test fun canceledBackDoesNotDeleteFromANonemptyName() {
        var deletes = 0
        var closes = 0
        renameBackDown(false, 0, true, { deletes++ }, { closes++ })
        renameBackDown(false, 2, true, { deletes++ }, { closes++ })
        assertEquals(0, deletes)
        assertEquals(0, closes)
    }
}
