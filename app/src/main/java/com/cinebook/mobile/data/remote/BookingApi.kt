package com.cinebook.mobile.data.remote

import com.cinebook.mobile.data.model.BookingConfirmationDto
import com.cinebook.mobile.data.model.BookingDetailDto
import com.cinebook.mobile.data.model.BookingRequestDto
import com.cinebook.mobile.data.model.BookingSummaryDto
import com.cinebook.mobile.data.model.PageDto
import com.cinebook.mobile.data.model.RefundDto
import com.cinebook.mobile.data.model.SeatInventoryDto
import retrofit2.Call
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface BookingApi {
    @GET("showtimes/{id}/seats")
    fun inventory(@Path("id") showtimeId: Int): Call<SeatInventoryDto>

    @POST("bookings")
    fun create(@Body request: BookingRequestDto): Call<BookingConfirmationDto>

    @GET("bookings/me")
    fun history(
        @Query("page") page: Int,
        @Query("size") size: Int,
        @Query("search") search: String?,
    ): Call<PageDto<BookingSummaryDto>>

    @GET("bookings/{id}")
    fun detail(@Path("id") bookingId: Int): Call<BookingDetailDto>

    @POST("bookings/{id}/cancel")
    fun cancel(@Path("id") bookingId: Int): Call<RefundDto>
}
