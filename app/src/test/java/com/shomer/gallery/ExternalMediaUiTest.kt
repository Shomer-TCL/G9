package com.shomer.gallery

import org.junit.Assert.*
import org.junit.Test

class ExternalMediaUiTest {
    private class Canceled : RuntimeException()
    private class NoHandler : RuntimeException()

    @Test fun anOptionalMetadataRefusalDoesNotRepresentAFileOpenResult() {
        val missing = readOptionalMetadata<String>(isCancellation = { it is Canceled }) {
            throw SecurityException("optional metadata unavailable")
        }
        assertNull(missing)
        assertEquals("video/mp4", readOptionalMetadata(isCancellation = { it is Canceled }) { "video/mp4" })
    }

    @Test fun optionalMetadataCancellationIsNotSwallowed() {
        val canceled = Canceled()
        val result = runCatching {
            readOptionalMetadata<String>(isCancellation = { it is Canceled }) { throw canceled }
        }
        assertSame(canceled, result.exceptionOrNull())
    }

    @Test fun invalidBlankMimeUsesTheExistingWildcardWithoutChangingKnownTypes() {
        assertEquals("*/*", shareType(listOf("")))
        assertEquals("*/*", shareType(listOf(" ")))
        assertEquals("image/jpeg", shareType(listOf("image/jpeg")))
        assertEquals("video/*", shareType(listOf("video/mp4", "video/webm")))
        assertEquals("*/*", shareType(listOf("image/jpeg", "")))
    }

    @Test fun chooserOutcomesDistinguishOpeningDenialAndMissingHandler() {
        var calls = 0
        val noHandler = { e: RuntimeException -> e is NoHandler }
        assertEquals(ShareLaunch.OPENED, launchShare(noHandler) { calls++ })
        assertEquals(ShareLaunch.DENIED, launchShare(noHandler) { calls++; throw SecurityException() })
        assertEquals(ShareLaunch.NO_HANDLER, launchShare(noHandler) { calls++; throw NoHandler() })
        assertEquals(3, calls)
    }

    @Test fun unexpectedFailuresAreNotFalselyReportedAsNoHandler() {
        val bug = IllegalStateException()
        val result = runCatching { launchShare(isNoHandler = { it is NoHandler }) { throw bug } }
        assertSame(bug, result.exceptionOrNull())
    }
}
