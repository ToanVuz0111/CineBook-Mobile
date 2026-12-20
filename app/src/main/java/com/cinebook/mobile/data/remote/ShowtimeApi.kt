package com.cinebook.mobile.data.remote

import com.cinebook.mobile.data.model.ShowtimeDto
import retrofit2.Call
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface ShowtimeApi {
    @GET("showtimes")
    fun list(
        @Query("movieId") movieId: Int? = null,
        @Query("roomId") roomId: Int? = null,
        @Query("date") date: String? = null,
        @Query("status") status: String? = null,
    ): Call<List<ShowtimeDto>>

    @GET("showtimes/{id}")
    fun detail(@Path("id") id: Int): Call<ShowtimeDto>
}
