package com.shomer.gallery

import android.app.AppOpsManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectWriteTest {
    private val allowed = AppOpsManager.MODE_ALLOWED
    private val ignored = AppOpsManager.MODE_IGNORED
    private val errored = AppOpsManager.MODE_ERRORED
    private val default = AppOpsManager.MODE_DEFAULT

    @Test fun allFilesAccessIsEnoughOnItsOwn() {
        assertTrue(Actions.directWriteAllowed(true, errored, errored))
        assertTrue(Actions.directWriteAllowed(true, allowed, ignored))
    }

    @Test fun bothWriteMediaOpsMustBeAllowed() {
        assertTrue(Actions.directWriteAllowed(false, allowed, allowed))
        assertFalse(Actions.directWriteAllowed(false, allowed, ignored))
        assertFalse(Actions.directWriteAllowed(false, ignored, allowed))
        assertFalse(Actions.directWriteAllowed(false, allowed, default))
        assertFalse(Actions.directWriteAllowed(false, default, default))
        assertFalse(Actions.directWriteAllowed(false, errored, errored))
    }

    @Test fun theOpNamesAreTheFrameworkOnes() {
        assertEquals("android:write_media_images", Actions.OP_WRITE_MEDIA_IMAGES)
        assertEquals("android:write_media_video", Actions.OP_WRITE_MEDIA_VIDEO)
    }

    @Test fun onlyTheRefusedItemsFallBackToTheRequest() {
        assertEquals(emptyList<String>(), Actions.refusedBy(listOf("a", "b")) { true })
        assertEquals(listOf("b", "d"), Actions.refusedBy(listOf("a", "b", "c", "d")) { it == "a" || it == "c" })
        assertEquals(listOf("a"), Actions.refusedBy(listOf("a")) { false })
    }
}
