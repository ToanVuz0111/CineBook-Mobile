package com.cinebook.mobile.data.repository

import com.cinebook.mobile.data.model.ShowtimeDto
import com.cinebook.mobile.data.model.ShowtimeStatus
import com.cinebook.mobile.data.model.filterFutureScheduled
import com.cinebook.mobile.data.remote.SessionManager
import com.cinebook.mobile.data.remote.ShowtimeApi
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

interface ShowtimeScheduleSource {
    suspend fun showtimes(
        movieId: Int? = null,
        date: LocalDate? = null,
        roomId: Int? = null,
        status: String? = ShowtimeStatus.SCHEDULED,
    ): List<ShowtimeDto>

    suspend fun showtime(id: Int): ShowtimeDto
}

class ShowtimeRepository(private val session: SessionManager) : ShowtimeScheduleSource {
    override suspend fun showtimes(
        movieId: Int?,
        date: LocalDate?,
        roomId: Int?,
        status: String?,
    ): List<ShowtimeDto> {
        val dateQuery = date?.format(DateTimeFormatter.ISO_LOCAL_DATE)
        val statusQuery = status?.trim()?.ifEmpty { null }
        return session.read {
            service(ShowtimeApi::class.java).list(
                movieId = movieId,
                roomId = roomId,
                date = dateQuery,
                status = statusQuery,
            )
        }
    }

    override suspend fun showtime(id: Int): ShowtimeDto =
        session.read { service(ShowtimeApi::class.java).detail(id) }

    suspend fun futureScheduledShowtimes(
        movieId: Int,
        date: LocalDate? = null,
        now: Instant = Instant.now(),
    ): List<ShowtimeDto> =
        showtimes(
            movieId = movieId,
            date = date,
            status = ShowtimeStatus.SCHEDULED,
        ).filterFutureScheduled(now = now, cinemaDate = date)
}
