package com.cinebook.mobile.ui.booking

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PresentationFormatTest {
    @Test fun moneyUsesVietnameseGroupingWithNoDecimals() {
        assertEquals("0 ₫", cinemaMoney(0))
        assertTrue(cinemaMoney(185_000).matches(Regex("185\\D\\d{3} ₫")))
        assertTrue(cinemaMoney(1_500_000).matches(Regex("1\\D\\d{3}\\D\\d{3} ₫")))
        assertTrue(cinemaMoney(75_000).matches(Regex("75\\D\\d{3} ₫")))
    }

    @Test fun parsesInstantAndOffsetStringsAsComparableInstants() {
        assertEquals(
            Instant.parse("2026-12-20T10:00:00Z"),
            parseServerInstant("2026-12-20T17:00:00+07:00"),
        )
        assertEquals(Instant.parse("2026-12-19T09:30:00Z"), parseServerInstant("2026-12-19T09:30:00Z"))
    }

    @Test fun formatsCinemaDateTimeInHoChiMinhZone() {
        assertEquals("20/12/2026 17:00", formatCinemaDateTime("2026-12-20T10:00:00Z"))
        assertEquals("20/12/2026 17:00", formatCinemaDateTime("2026-12-20T17:00:00+07:00"))
        assertEquals("21/12/2026 00:05", formatCinemaDateTime("2026-12-20T17:05:00Z"))
    }

    @Test fun malformedTimestampsAreShownAsReceived() {
        assertEquals("not-a-timestamp", formatCinemaDateTime("not-a-timestamp"))
    }

    @Test fun statusTextKeepsServerCodeBesidePlainLabel() {
        assertEquals("Confirmed (CONFIRMED)", bookingStatusText("CONFIRMED"))
        assertEquals("Cancelled (CANCELLED)", bookingStatusText("CANCELLED"))
        assertEquals("PENDING (PENDING)", bookingStatusText("PENDING"))
    }
}
