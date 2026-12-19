package com.cinebook.mobile.data.model

enum class PaymentOutcome {
    SUCCESS,
    FAILURE,
}

data class SeatInventoryDto(
    val showtimeId: Int,
    val seats: List<SeatDto>,
)

data class SeatDto(
    val seatId: Int,
    val seatCode: String,
    val seatType: String,
    val price: Long,
    val available: Boolean,
)

data class BookingRequestDto(
    val showtimeId: Int,
    val seatIds: List<Int>,
    val paymentOutcome: PaymentOutcome,
)

data class TicketDto(
    val ticketId: Int,
    val seatCode: String,
    val price: Long,
)

data class BookingConfirmationDto(
    val bookingId: Int,
    val showtimeId: Int,
    val status: String,
    val totalAmount: Long,
    val tickets: List<TicketDto>,
)

data class BookingSummaryDto(
    val bookingId: Int,
    val showtimeId: Int,
    val movieTitle: String,
    val startTime: String,
    val bookedUtc: String,
    val status: String,
    val totalAmount: Long,
)

data class PaymentPostingDto(
    val paymentType: String,
    val paymentStatus: String,
    val amount: Long,
    val transactionUtc: String,
)

data class BookingDetailDto(
    val booking: BookingSummaryDto,
    val tickets: List<TicketDto>,
    val payments: List<PaymentPostingDto>,
)

data class RefundDto(
    val bookingId: Int,
    val status: String,
    val refundAmount: Long,
)
