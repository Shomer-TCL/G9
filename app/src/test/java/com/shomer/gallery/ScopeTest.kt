package com.shomer.gallery

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Test

class ScopeTest {
    private fun epoch(iso: String) = Instant.parse(iso).toEpochMilli()

    @Test
    fun trashExpiryUsesCalendarDates() {
        val now = epoch("2025-01-15T23:50:00Z")
        assertEquals("", trashExpiry(0, now, ZoneOffset.UTC))
        assertEquals("gone today", trashExpiry(epoch("2025-01-15T23:55:00Z"), now, ZoneOffset.UTC))
        assertEquals("gone tomorrow", trashExpiry(epoch("2025-01-16T00:10:00Z"), now, ZoneOffset.UTC))
        assertEquals("gone in 29 days", trashExpiry(epoch("2025-02-13T00:00:00Z"), now, ZoneOffset.UTC))
        assertEquals("gone today", trashExpiry(epoch("2025-01-14T23:55:00Z"), now, ZoneOffset.UTC))
    }

    @Test
    fun trashExpiryUsesTheRequestedZoneAcrossSpringForward() {
        val now = epoch("2025-03-09T04:30:00Z") // Saturday 11:30 PM in New York.
        val expiry = epoch("2025-03-09T08:30:00Z") // Sunday 4:30 AM in New York.
        assertEquals("gone tomorrow", trashExpiry(expiry, now, ZoneId.of("America/New_York")))
        assertEquals("gone today", trashExpiry(expiry, now, ZoneOffset.UTC))
    }

    @Test
    fun shareTypeNarrowsToWhatAppsCanTake() {
        assertEquals("image/jpeg", shareType(listOf("image/jpeg")))
        assertEquals("image/*", shareType(listOf("image/jpeg", "image/png")))
        assertEquals("video/*", shareType(listOf("video/mp4", "video/webm")))
        assertEquals("*/*", shareType(listOf("image/jpeg", "video/mp4")))
        assertEquals("*/*", shareType(emptyList()))
    }
}
