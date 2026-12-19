package com.cinebook.mobile.data.repository

import com.cinebook.mobile.data.model.BookingConfirmationDto
import com.cinebook.mobile.data.model.BookingDetailDto
import com.cinebook.mobile.data.model.BookingRequestDto
import com.cinebook.mobile.data.model.BookingSummaryDto
import com.cinebook.mobile.data.model.PageDto
import com.cinebook.mobile.data.model.RefundDto
import com.cinebook.mobile.data.model.SeatInventoryDto
import com.cinebook.mobile.data.remote.BookingApi
import com.cinebook.mobile.data.remote.SessionManager

interface BookingDataSource {
    suspend fun inventory(showtimeId: Int): SeatInventoryDto
    suspend fun create(request: BookingRequestDto): BookingConfirmationDto
    suspend fun history(page: Int, size: Int, search: String? = null): PageDto<BookingSummaryDto>
    suspend fun detail(bookingId: Int): BookingDetailDto
    suspend fun cancel(bookingId: Int): RefundDto
}

class BookingRepository(private val session: SessionManager) : BookingDataSource {
    override suspend fun inventory(showtimeId: Int): SeatInventoryDto {
        require(showtimeId > 0) { "showtimeId must be positive" }
        return session.read { service(BookingApi::class.java).inventory(showtimeId) }
    }

    override suspend fun create(request: BookingRequestDto): BookingConfirmationDto {
        require(request.showtimeId > 0) { "showtimeId must be positive" }
        require(request.seatIds.isNotEmpty() && request.seatIds.all { it > 0 } &&
            request.seatIds.distinct().size == request.seatIds.size) {
            "seatIds must contain distinct positive IDs"
        }
        return session.write { service(BookingApi::class.java).create(request) }
    }

    override suspend fun history(
        page: Int,
        size: Int,
        search: String?,
    ): PageDto<BookingSummaryDto> {
        require(page >= 0) { "page must be zero or positive" }
        require(size in 1..100) { "size must be between 1 and 100" }
        require(search == null || search.length <= 200) { "search must be at most 200 characters" }
        return session.read { service(BookingApi::class.java).history(page, size, search) }
    }

    override suspend fun detail(bookingId: Int): BookingDetailDto {
        require(bookingId > 0) { "bookingId must be positive" }
        return session.read { service(BookingApi::class.java).detail(bookingId) }
    }

    override suspend fun cancel(bookingId: Int): RefundDto {
        require(bookingId > 0) { "bookingId must be positive" }
        return session.write { service(BookingApi::class.java).cancel(bookingId) }
    }
}
