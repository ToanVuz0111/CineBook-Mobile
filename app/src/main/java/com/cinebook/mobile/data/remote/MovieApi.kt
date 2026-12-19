package com.cinebook.mobile.data.remote

import com.cinebook.mobile.data.model.GenreDto
import com.cinebook.mobile.data.model.MovieDto
import com.cinebook.mobile.data.model.PageDto
import retrofit2.Call
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface MovieApi {
    @GET("movies")
    fun list(
        @Query("page") page: Int = 0,
        @Query("size") size: Int = 20,
        @Query("search") search: String? = null,
        @Query("status") status: String? = null,
    ): Call<PageDto<MovieDto>>

    @GET("movies/{id}")
    fun detail(@Path("id") id: Int): Call<MovieDto>

    @GET("genres")
    fun genres(): Call<List<GenreDto>>
}
