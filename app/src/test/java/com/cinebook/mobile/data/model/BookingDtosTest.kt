package com.cinebook.mobile.data.model

import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookingDtosTest {
    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()

    @Test
    fun decodesInventoryBookingDetailAndRefundRecords() {
        val inventory = moshi.adapter(SeatInventoryDto::class.java).fromJson(
            """{"showtimeId":12,"seats":[{"seatId":7,"seatCode":"A01","seatType":"STANDARD","price":75000,"available":true}]}"""
        )!!
        assertEquals(12, inventory.showtimeId)
        assertEquals(75_000L, inventory.seats.single().price)
        assertTrue(inventory.seats.single().available)

        val detail = moshi.adapter(BookingDetailDto::class.java).fromJson(
            """{"booking":{"bookingId":50,"showtimeId":12,"movieTitle":"Inception","startTime":"2026-12-20T10:00:00Z","bookedUtc":"2026-12-19T10:00:00Z","status":"CONFIRMED","totalAmount":75000},"tickets":[{"ticketId":90,"seatCode":"A01","price":75000}],"payments":[{"paymentType":"PAYMENT","paymentStatus":"SUCCESS","amount":75000,"transactionUtc":"2026-12-19T10:00:00Z"}]}"""
        )!!
        assertEquals(50, detail.booking.bookingId)
        assertEquals("A01", detail.tickets.single().seatCode)
        assertEquals("PAYMENT", detail.payments.single().paymentType)

        val refund = moshi.adapter(RefundDto::class.java).fromJson(
            """{"bookingId":50,"status":"CANCELLED","refundAmount":75000}"""
        )!!
        assertEquals(75_000L, refund.refundAmount)
    }

    @Test
    fun decodesPagedHistoryAndSerializesPaymentOutcomeAsWireString() {
        val pageType = Types.newParameterizedType(PageDto::class.java, BookingSummaryDto::class.java)
        val page = moshi.adapter<PageDto<BookingSummaryDto>>(pageType).fromJson(
            """{"items":[{"bookingId":50,"showtimeId":12,"movieTitle":"Inception","startTime":"2026-12-20T10:00:00Z","bookedUtc":"2026-12-19T10:00:00Z","status":"CONFIRMED","totalAmount":75000}],"page":0,"size":20,"totalElements":1,"totalPages":1}"""
        )!!
        assertEquals(50, page.items.single().bookingId)
        assertEquals(1L, page.totalElements)

        val requestJson = moshi.adapter(BookingRequestDto::class.java).toJson(
            BookingRequestDto(12, listOf(7, 8), PaymentOutcome.FAILURE)
        )
        assertTrue(requestJson.contains(""""paymentOutcome":"FAILURE""""))
        assertFalse(requestJson.contains("customerId"))
    }
}
