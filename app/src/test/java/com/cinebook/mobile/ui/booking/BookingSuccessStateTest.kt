package com.cinebook.mobile.ui.booking

import com.cinebook.mobile.data.model.BookingDetailDto
import com.cinebook.mobile.data.model.BookingSummaryDto
import org.junit.Assert.assertEquals
import org.junit.Test

class BookingSuccessStateTest {
    @Test fun headlineReflectsLoadingDeniedCancelledAndConfirmedStates() {
        assertEquals("Loading your booking", successHeadline(SuccessDetailState.Loading))
        assertEquals(
            "Booking unavailable",
            successHeadline(SuccessDetailState.Failed("This booking is not available for your account.")),
        )
        assertEquals("Booking confirmed", successHeadline(detail("CONFIRMED")))
        assertEquals("Booking cancelled", successHeadline(detail("CANCELLED")))
        assertEquals("Booking status", successHeadline(detail("PENDING")))
    }

    private fun detail(status: String): SuccessDetailState.Content {
        val summary = BookingSummaryDto(
            bookingId = 50,
            showtimeId = 12,
            movieTitle = "Inception",
            startTime = "2026-12-20T10:00:00Z",
            bookedUtc = "2026-12-19T10:00:00Z",
            status = status,
            totalAmount = 185_000,
        )
        return SuccessDetailState.Content(BookingDetailDto(summary, emptyList(), emptyList()))
    }
}
