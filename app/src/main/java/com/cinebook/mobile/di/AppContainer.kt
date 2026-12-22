package com.cinebook.mobile.di

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.cinebook.mobile.data.local.PreferencesRepository
import com.cinebook.mobile.data.remote.ApiClient
import com.cinebook.mobile.data.remote.SessionManager
import com.cinebook.mobile.data.repository.AuthRepository
import com.cinebook.mobile.data.repository.BookingRepository
import com.cinebook.mobile.data.repository.MovieRepository
import com.cinebook.mobile.data.repository.ShowtimeRepository

class AppContainer(val apiBaseUrl: String?, val preferences: PreferencesRepository) {
    val moshi = createMoshi()
    val session = SessionManager(ApiClient(apiBaseUrl, moshi))
    val auth = AuthRepository(session)
    val movieRepository = MovieRepository(session)
    val showtimeRepository = ShowtimeRepository(session)
    val bookingRepository = BookingRepository(session)

    companion object {
        fun createMoshi(): Moshi = Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }
}
