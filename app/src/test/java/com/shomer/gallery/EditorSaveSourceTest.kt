package com.shomer.gallery

import org.junit.Assert.*
import org.junit.Test

class EditorSaveSourceTest {
    @Test fun replacingTheOriginalNeverUsesThePreviewFallback() {
        var writes = 0
        val ready = editorSaveSource<String>(overwrite = true, rendered = null) {
            fail("preview is for copies only")
            "preview"
        }
        ready?.let { writes++ }
        assertNull(ready)
        assertEquals(0, writes)
    }

    @Test fun aSuccessfulNormalRenderIsUsedForEitherMode() {
        for (overwrite in listOf(true, false)) {
            assertEquals("normal", editorSaveSource(overwrite, "normal") {
                fail("normal render already succeeded")
                "preview"
            })
        }
    }

    @Test fun copyKeepsTheExistingPreviewFallbackAndMissingSourceFailure() {
        assertEquals("preview", editorSaveSource(overwrite = false, rendered = null) { "preview" })
        assertNull(editorSaveSource<String>(overwrite = false, rendered = null) { null })
    }
}
