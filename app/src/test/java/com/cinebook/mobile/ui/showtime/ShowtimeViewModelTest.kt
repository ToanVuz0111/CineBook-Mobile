package com.cinebook.mobile.ui.showtime

import com.cinebook.mobile.data.model.ApiErrorDto
import com.cinebook.mobile.data.model.GenreDto
import com.cinebook.mobile.data.model.MovieDto
import com.cinebook.mobile.data.model.MovieStatus
import com.cinebook.mobile.data.model.PageDto
import com.cinebook.mobile.data.model.ShowtimeDto
import com.cinebook.mobile.data.model.ShowtimeStatus
import com.cinebook.mobile.data.remote.NetworkError
import com.cinebook.mobile.data.remote.NetworkFailure
import com.cinebook.mobile.data.repository.CatalogError
import com.cinebook.mobile.data.repository.MovieCatalogSource
import com.cinebook.mobile.data.repository.ShowtimeScheduleSource
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.TimeZone
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class MutableClock(
    @Volatile var currentInstant: Instant,
    private val zone: ZoneId = ZoneOffset.UTC,
) : Clock() {
    override fun getZone(): ZoneId = zone
    override fun withZone(zone: ZoneId): Clock = MutableClock(currentInstant, zone)
    override fun instant(): Instant = currentInstant
}

private class FakeMovieSource(
    var onMovie: suspend (id: Int) -> MovieDto,
) : MovieCatalogSource {
    var movieCalls = 0

    override suspend fun movie(id: Int): MovieDto {
        movieCalls++
        return onMovie(id)
    }

    override suspend fun movies(
        page: Int,
        size: Int,
        search: String?,
        status: String?,
    ): PageDto<MovieDto> = throw UnsupportedOperationException("Unused in ShowtimeViewModelTest")

    override suspend fun genres(): List<GenreDto> =
        throw UnsupportedOperationException("Unused in ShowtimeViewModelTest")
}

private class FakeShowtimeSource(
    var onShowtimes: suspend (
        movieId: Int?,
        date: LocalDate?,
        roomId: Int?,
        status: String?,
    ) -> List<ShowtimeDto>,
) : ShowtimeScheduleSource {
    val queries = mutableListOf<Query>()

    data class Query(
        val movieId: Int?,
        val date: LocalDate?,
        val roomId: Int?,
        val status: String?,
    )

    override suspend fun showtimes(
        movieId: Int?,
        date: LocalDate?,
        roomId: Int?,
        status: String?,
    ): List<ShowtimeDto> {
        queries += Query(movieId, date, roomId, status)
        return onShowtimes(movieId, date, roomId, status)
    }

    override suspend fun showtime(id: Int): ShowtimeDto =
        throw UnsupportedOperationException("Unused in ShowtimeViewModelTest")
}

class ShowtimeViewModelTest {
    private val inception = MovieDto(
        movieId = 2,
        title = "Inception",
        durationMinutes = 148,
        releaseDate = "2010-07-16",
        genres = listOf("Action", "Science Fiction"),
        status = MovieStatus.ACTIVE,
    )

    private suspend fun withTestScope(block: suspend (CoroutineScope) -> Unit) {
        val job = SupervisorJob()
        val scope = CoroutineScope(Dispatchers.Unconfined + job)
        try {
            block(scope)
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun initialLoadUsesCinemaTodayFiltersPastAndCancelledAndFormatsChipLabels() = runBlocking {
        val originalZone = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))

            // 2026-12-20T18:00:00Z is 21/12/2026 01:00 in Asia/Ho_Chi_Minh (+07:00).
            val clock = MutableClock(Instant.parse("2026-12-20T18:00:00Z"))
            val movieSource = FakeMovieSource { inception }
            val showtimeSource = FakeShowtimeSource { _, _, _, _ ->
                listOf(
                    ShowtimeDto(
                        showtimeId = 10,
                        movieId = 2,
                        roomId = 1,
                        startTime = "2026-12-21T00:30:00+07:00", // Already started at 01:00
                        endTime = "2026-12-21T02:58:00+07:00",
                        standardPrice = 75_000L,
                        vipPrice = 110_000L,
                        status = ShowtimeStatus.SCHEDULED,
                    ),
                    ShowtimeDto(
                        showtimeId = 12,
                        movieId = 2,
                        roomId = 1,
                        startTime = "2026-12-21T17:00:00+07:00", // Future SCHEDULED
                        endTime = "2026-12-21T19:28:00+07:00",
                        standardPrice = 75_000L,
                        vipPrice = 110_000L,
                        status = ShowtimeStatus.SCHEDULED,
                    ),
                    ShowtimeDto(
                        showtimeId = 13,
                        movieId = 2,
                        roomId = 2,
                        startTime = "2026-12-21T20:00:00+07:00", // Future but CANCELLED
                        endTime = "2026-12-21T22:28:00+07:00",
                        standardPrice = 85_000L,
                        vipPrice = 120_000L,
                        status = ShowtimeStatus.CANCELLED,
                    ),
                )
            }

            withTestScope { scope ->
                val viewModel = ShowtimeViewModel(
                    movieId = 2,
                    movieRepository = movieSource,
                    showtimeRepository = showtimeSource,
                    clock = clock,
                    dateWindowDays = 5,
                    coroutineScope = scope,
                )

                val state = viewModel.state.value
                assertEquals(LocalDate.of(2026, 12, 21), state.selectedDate)
                assertEquals(5, state.availableDates.size)
                assertEquals("Inception", state.movie?.title)
                assertEquals(listOf(12), state.showtimes.map { it.showtimeId })
                assertEquals(1, state.startedOnDateCount)
                assertEquals(
                    listOf(
                        FakeShowtimeSource.Query(
                            movieId = 2,
                            date = LocalDate.of(2026, 12, 21),
                            roomId = null,
                            status = ShowtimeStatus.SCHEDULED,
                        ),
                    ),
                    showtimeSource.queries,
                )

                val first = state.availableDates.first()
                assertEquals("Today · 21/12", formatDateChipLabel(first, first))
                assertEquals("Tomorrow · 22/12", formatDateChipLabel(first.plusDays(1), first))
                assertEquals("Wed 23/12", formatDateChipLabel(first.plusDays(2), first))
            }
        } finally {
            TimeZone.setDefault(originalZone)
        }
    }

    @Test
    fun switchingCinemaDateHandlesEmptyDayReusesMovieAndDiscardsStaleDateResponses() = runBlocking {
        withTestScope { scope ->
            val clock = MutableClock(Instant.parse("2026-12-20T05:00:00Z"))
            val staleDec21Gate = CompletableDeferred<List<ShowtimeDto>>()
            val movieSource = FakeMovieSource { inception }
            val showtimeSource = FakeShowtimeSource { _, date, _, _ ->
                when (date) {
                    LocalDate.of(2026, 12, 20) -> listOf(
                        ShowtimeDto(
                            showtimeId = 12,
                            movieId = 2,
                            roomId = 1,
                            startTime = "2026-12-20T17:00:00+07:00",
                            endTime = "2026-12-20T19:28:00+07:00",
                            standardPrice = 75_000L,
                            vipPrice = 110_000L,
                            status = ShowtimeStatus.SCHEDULED,
                        ),
                    )
                    LocalDate.of(2026, 12, 21) -> withContext(NonCancellable) { staleDec21Gate.await() }
                    LocalDate.of(2026, 12, 22) -> emptyList()
                    else -> emptyList()
                }
            }

            val viewModel = ShowtimeViewModel(
                movieId = 2,
                movieRepository = movieSource,
                showtimeRepository = showtimeSource,
                clock = clock,
                coroutineScope = scope,
            )
            assertEquals(listOf(12), viewModel.state.value.showtimes.map { it.showtimeId })
            assertEquals(1, movieSource.movieCalls)

            // Switch rapidly from Dec 21 to Dec 22 before Dec 21 resolves.
            viewModel.selectDate(LocalDate.of(2026, 12, 21))
            viewModel.selectDate(LocalDate.of(2026, 12, 22))
            yield()

            assertEquals(LocalDate.of(2026, 12, 22), viewModel.state.value.selectedDate)
            assertTrue(viewModel.state.value.isEmptyForDate)
            assertEquals(0, viewModel.state.value.startedOnDateCount)
            assertEquals(1, movieSource.movieCalls)

            // Late Dec 21 response must not overwrite Dec 22 empty state.
            staleDec21Gate.complete(
                listOf(
                    ShowtimeDto(
                        showtimeId = 99,
                        movieId = 2,
                        roomId = 3,
                        startTime = "2026-12-21T19:00:00+07:00",
                        endTime = "2026-12-21T21:28:00+07:00",
                        standardPrice = 75_000L,
                        vipPrice = 110_000L,
                        status = ShowtimeStatus.SCHEDULED,
                    ),
                ),
            )
            yield()

            assertEquals(LocalDate.of(2026, 12, 22), viewModel.state.value.selectedDate)
            assertTrue(viewModel.state.value.showtimes.isEmpty())
            assertTrue(viewModel.state.value.isEmptyForDate)
        }
    }

    @Test
    fun validateSelectionBlocksScreeningThatStartsWhileScreenRemainsOpen() = runBlocking {
        withTestScope { scope ->
            // 10:00:00Z == 17:00:00+07:00
            val clock = MutableClock(Instant.parse("2026-12-20T09:55:00Z"))
            val movieSource = FakeMovieSource { inception }
            val showtimeSource = FakeShowtimeSource { _, _, _, _ ->
                listOf(
                    ShowtimeDto(
                        showtimeId = 12,
                        movieId = 2,
                        roomId = 1,
                        startTime = "2026-12-20T17:00:00+07:00",
                        endTime = "2026-12-20T19:28:00+07:00",
                        standardPrice = 75_000L,
                        vipPrice = 110_000L,
                        status = ShowtimeStatus.SCHEDULED,
                    ),
                )
            }

            val viewModel = ShowtimeViewModel(
                movieId = 2,
                movieRepository = movieSource,
                showtimeRepository = showtimeSource,
                clock = clock,
                coroutineScope = scope,
            )
            assertTrue(viewModel.validateSelection(12))
            assertNull(viewModel.state.value.selectionNotice)

            // Advance clock to exact start time (17:00 +07:00): selection must now be rejected.
            clock.currentInstant = Instant.parse("2026-12-20T10:00:00Z")
            assertFalse(viewModel.validateSelection(12))
            assertTrue(viewModel.state.value.showtimes.isEmpty())
            assertEquals(1, viewModel.state.value.startedOnDateCount)
            assertNotNull(viewModel.state.value.selectionNotice)
        }
    }

    @Test
    fun handlesInvalidMovieNotFoundInactiveMovieAndTransientRetry() = runBlocking {
        withTestScope { scope ->
            val clock = MutableClock(Instant.parse("2026-12-20T05:00:00Z"))
            val movieSource = FakeMovieSource {
                throw NetworkFailure(
                    NetworkError.Http(404, ApiErrorDto("MOVIE_NOT_FOUND", "missing")),
                )
            }
            val showtimeSource = FakeShowtimeSource { _, _, _, _ -> emptyList() }

            val invalidVm = ShowtimeViewModel(
                movieId = 0,
                movieRepository = movieSource,
                showtimeRepository = showtimeSource,
                clock = clock,
                coroutineScope = scope,
            )
            assertTrue(invalidVm.state.value.isMovieUnavailable)
            assertEquals(0, movieSource.movieCalls)

            val notFoundVm = ShowtimeViewModel(
                movieId = 404,
                movieRepository = movieSource,
                showtimeRepository = showtimeSource,
                clock = clock,
                coroutineScope = scope,
            )
            assertTrue(notFoundVm.state.value.isMovieUnavailable)
            assertFalse(notFoundVm.state.value.error?.canRetry == true)
            notFoundVm.retry()
            assertEquals(1, movieSource.movieCalls)

            val inactiveVm = ShowtimeViewModel(
                movieId = 9,
                movieRepository = FakeMovieSource { inception.copy(movieId = 9, status = MovieStatus.INACTIVE) },
                showtimeRepository = showtimeSource,
                clock = clock,
                coroutineScope = scope,
            )
            assertTrue(inactiveVm.state.value.isMovieUnavailable)
            assertTrue(showtimeSource.queries.isEmpty())

            var failSchedule = true
            val retryShowtimeSource = FakeShowtimeSource { _, _, _, _ ->
                if (failSchedule) throw NetworkFailure(NetworkError.Connection)
                listOf(
                    ShowtimeDto(
                        showtimeId = 15,
                        movieId = 2,
                        roomId = 1,
                        startTime = "2026-12-20T19:00:00+07:00",
                        endTime = "2026-12-20T21:28:00+07:00",
                        standardPrice = 75_000L,
                        vipPrice = 110_000L,
                        status = ShowtimeStatus.SCHEDULED,
                    ),
                )
            }
            val retryVm = ShowtimeViewModel(
                movieId = 2,
                movieRepository = FakeMovieSource { inception },
                showtimeRepository = retryShowtimeSource,
                clock = clock,
                coroutineScope = scope,
            )
            assertTrue(retryVm.state.value.error is CatalogError.Transient)
            failSchedule = false
            retryVm.retry()
            assertNull(retryVm.state.value.error)
            assertEquals(listOf(15), retryVm.state.value.showtimes.map { it.showtimeId })
        }
    }
}
