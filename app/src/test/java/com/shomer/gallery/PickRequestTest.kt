package com.shomer.gallery

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PickRequestTest {
    private fun takes(vararg types: String) = PickRequest.of(types.toList(), multiple = false)

    @Test fun aKindTakesEveryFileOfThatKindOnly() {
        assertTrue(takes("image/*").accepts("image/jpeg"))
        assertFalse(takes("image/*").accepts("video/mp4"))
        assertTrue(takes("image/*", "video/*").accepts("video/mp4"))
    }

    @Test fun anythingOrNoTypeTakesBoth() {
        for (wanted in listOf(takes("*/*"), takes())) {
            assertTrue(wanted.accepts("image/png"))
            assertTrue(wanted.accepts("video/3gpp"))
        }
    }

    @Test fun anExactTypeTakesJustThat() {
        assertTrue(takes("image/PNG").accepts("image/png"))
        assertFalse(takes("image/png").accepts("image/jpeg"))
    }

    @Test fun theListTypesOfPickMeanTheirKind() {
        assertTrue(takes("vnd.android.cursor.dir/image").accepts("image/jpeg"))
        assertFalse(takes("vnd.android.cursor.dir/image").accepts("video/mp4"))
        assertTrue(takes("vnd.android.cursor.dir/video").accepts("video/mp4"))
    }
}
