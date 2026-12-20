package com.cinebook.mobile.ui.showtime

import com.cinebook.mobile.data.remote.ApiClient
import com.cinebook.mobile.data.remote.SessionManager
import com.cinebook.mobile.data.repository.CatalogError
import com.cinebook.mobile.data.repository.MovieRepository
import com.cinebook.mobile.data.repository.ShowtimeRepository
import com.cinebook.mobile.di.AppContainer
import com.cinebook.mobile.ui.home.HomeViewModel
import com.cinebook.mobile.ui.movie.MovieDetailViewModel
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * End-to-end Member 2 C07 catalog verification exercising guest browsing, pagination, search,
 * empty states, transient outage recovery, Movie Detail handoff (movieId = 2), and Showtime
 * Selection handoff (showtimeId = 12) over the shared SessionManager and ApiClient.
 */
class CatalogHandoffIntegrationTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val simulateOutage = AtomicBoolean(false)
    private lateinit var session: SessionManager
    private lateinit var movieRepository: MovieRepository
    private lateinit var showtimeRepository: ShowtimeRepository

    private fun HttpExchange.reply(status: Int, json: String) {
        val bytes = json.toByteArray()
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    @Before
    fun setUp() {
        server.createContext("/api/movies") { ex ->
            if (simulateOutage.get()) {
                ex.reply(503, """{"code":"SERVICE_UNAVAILABLE","message":"database offline"}""")
                return@createContext
            }
            when (ex.requestURI.path) {
                "/api/movies/2" -> ex.reply(
                    200,
                    """
                    {
                        "movieId": 2,
                        "title": "Inception",
                        "durationMinutes": 148,
                        "releaseDate": "2010-07-16",
                        "genres": ["Action", "Science Fiction"],
                        "status": "ACTIVE"
                    }
                    """.trimIndent(),
                )
                else -> {
                    val query = ex.requestURI.rawQuery.orEmpty()
                    when {
                        query.contains("search=NoSuchFilm") -> ex.reply(
                            200,
                            """{"items":[],"page":0,"size":2,"totalElements":0,"totalPages":0}""",
                        )
                        query.contains("search=Incep") -> ex.reply(
                            200,
                            """
                            {
                                "items": [
                                    {
                                        "movieId": 2,
                                        "title": "Inception",
                                        "durationMinutes": 148,
                                        "releaseDate": "2010-07-16",
                                        "genres": ["Action", "Science Fiction"],
                                        "status": "ACTIVE"
                                    }
                                ],
                                "page": 0,
                                "size": 2,
                                "totalElements": 1,
                                "totalPages": 1
                            }
                            """.trimIndent(),
                        )
                        query.contains("page=1") -> ex.reply(
                            200,
                            """
                            {
                                "items": [
                                    {
                                        "movieId": 3,
                                        "title": "Dune: Part Two",
                                        "durationMinutes": 166,
                                        "releaseDate": null,
                                        "genres": ["Action", "Adventure", "Science Fiction"],
                                        "status": "ACTIVE"
                                    }
                                ],
                                "page": 1,
                                "size": 2,
                                "totalElements": 3,
                                "totalPages": 2
                            }
                            """.trimIndent(),
                        )
                        else -> ex.reply(
                            200,
                            """
                            {
                                "items": [
                                    {
                                        "movieId": 1,
                                        "title": "Interstellar",
                                        "durationMinutes": 169,
                                        "releaseDate": "2014-11-07",
                                        "genres": ["Adventure", "Drama", "Science Fiction"],
                                        "status": "ACTIVE"
                                    },
                                    {
                                        "movieId": 2,
                                        "title": "Inception",
                                        "durationMinutes": 148,
                                        "releaseDate": "2010-07-16",
                                        "genres": ["Action", "Science Fiction"],
                                        "status": "ACTIVE"
                                    }
                                ],
                                "page": 0,
                                "size": 2,
                                "totalElements": 3,
                                "totalPages": 2
                            }
                            """.trimIndent(),
                        )
                    }
                }
            }
        }

        server.createContext("/api/showtimes") { ex ->
            if (simulateOutage.get()) {
                ex.close()
                return@createContext
            }
            val query = ex.requestURI.rawQuery.orEmpty()
            if (query.contains("date=2026-12-20")) {
                ex.reply(
                    200,
                    """
                    [
                        {
                            "showtimeId": 11,
                            "movieId": 2,
                            "roomId": 1,
                            "startTime": "2026-12-20T09:00:00+07:00",
                            "endTime": "2026-12-20T11:28:00+07:00",
                            "standardPrice": 75000,
                            "vipPrice": 110000,
                            "status": "SCHEDULED"
                        },
                        {
                            "showtimeId": 12,
                            "movieId": 2,
                            "roomId": 1,
                            "startTime": "2026-12-20T17:00:00+07:00",
                            "endTime": "2026-12-20T19:28:00+07:00",
                            "standardPrice": 75000,
                            "vipPrice": 110000,
                            "status": "SCHEDULED"
                        },
                        {
                            "showtimeId": 13,
                            "movieId": 2,
                            "roomId": 2,
                            "startTime": "2026-12-20T20:00:00+07:00",
                            "endTime": "2026-12-20T22:28:00+07:00",
                            "standardPrice": 80000,
                            "vipPrice": 115000,
                            "status": "CANCELLED"
                        }
                    ]
                    """.trimIndent(),
                )
            } else {
                ex.reply(200, "[]")
            }
        }

        server.start()
        session = SessionManager(
            ApiClient("http://127.0.0.1:${server.address.port}/api/", AppContainer.createMoshi()),
        )
        movieRepository = MovieRepository(session)
        showtimeRepository = ShowtimeRepository(session)
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    private suspend fun awaitCondition(description: String, predicate: () -> Boolean) {
        repeat(100) {
            if (predicate()) return
            delay(15L)
        }
        throw AssertionError("Timed out waiting for: $description")
    }

    @Test
    fun fullGuestCatalogFlowProducesVerifiedMovieAndShowtimeHandoffIds() = runBlocking {
        val job = SupervisorJob()
        val scope = CoroutineScope(Dispatchers.Default + job)
        try {
            // Confirm guest state (no signed-in Customer required for catalog browsing).
            assertNull(session.identity.value)

            // 1. Home initial load & pagination across 2 pages (including null releaseDate item).
            val homeVm = HomeViewModel(
                repository = movieRepository,
                pageSize = 2,
                searchDebounceMs = 0L,
                coroutineScope = scope,
            )
            awaitCondition("initial page 0 loaded") {
                !homeVm.state.value.isInitialLoading && homeVm.state.value.movies.size == 2
            }
            assertTrue(homeVm.state.value.hasNextPage)

            homeVm.loadNextPage()
            awaitCondition("page 1 appended") {
                !homeVm.state.value.isLoadingMore && homeVm.state.value.movies.size == 3
            }
            assertEquals(listOf(1, 2, 3), homeVm.state.value.movies.map { it.movieId })
            assertNull(homeVm.state.value.movies[2].releaseDate)

            // 2. Empty search query -> Clear search -> Valid partial title search ("Incep").
            homeVm.onSearchQueryChange("NoSuchFilm")
            awaitCondition("empty search completed") {
                !homeVm.state.value.isInitialLoading && homeVm.state.value.isEmpty
            }
            assertTrue(homeVm.state.value.isSearching)

            homeVm.clearSearch()
            awaitCondition("cleared search reloaded") {
                !homeVm.state.value.isInitialLoading && homeVm.state.value.movies.size == 2
            }

            homeVm.onSearchQueryChange("Incep")
            awaitCondition("Inception search loaded") {
                !homeVm.state.value.isInitialLoading &&
                    homeVm.state.value.movies.map { it.movieId } == listOf(2)
            }

            // Handoff 1: Home -> MovieDetail(movieId = 2)
            val selectedMovieId = homeVm.state.value.movies.single().movieId
            assertEquals(2, selectedMovieId)

            // 3. Transient backend failure & safe retry on Movie Detail.
            simulateOutage.set(true)
            val detailVm = MovieDetailViewModel(
                movieId = selectedMovieId,
                repository = movieRepository,
                coroutineScope = scope,
            )
            awaitCondition("detail outage observed") {
                !detailVm.state.value.isLoading && detailVm.state.value.error != null
            }
            assertTrue(detailVm.state.value.error is CatalogError.Transient)

            simulateOutage.set(false)
            detailVm.retry()
            awaitCondition("detail recovered") {
                !detailVm.state.value.isLoading && detailVm.state.value.movie != null
            }
            assertEquals("Inception", detailVm.state.value.movie?.title)
            assertTrue(detailVm.state.value.canSelectShowtime)

            // Handoff 2: MovieDetail -> Showtime(movieId = 2) at 10:00 +07:00 on 20/12/2026
            val clock = Clock.fixed(Instant.parse("2026-12-20T03:00:00Z"), ZoneOffset.UTC)
            val showtimeVm = ShowtimeViewModel(
                movieId = selectedMovieId,
                movieRepository = movieRepository,
                showtimeRepository = showtimeRepository,
                clock = clock,
                coroutineScope = scope,
            )
            awaitCondition("showtimes loaded for 2026-12-20") {
                !showtimeVm.state.value.isLoading && showtimeVm.state.value.showtimes.isNotEmpty()
            }

            // Only future SCHEDULED showtimeId 12 is bookable (11 started at 09:00, 13 is CANCELLED).
            assertEquals(listOf(12), showtimeVm.state.value.showtimes.map { it.showtimeId })
            assertEquals(1, showtimeVm.state.value.startedOnDateCount)

            // Check an empty date (2026-12-21), then return to 2026-12-20.
            showtimeVm.selectDate(LocalDate.of(2026, 12, 21))
            awaitCondition("empty date loaded") {
                !showtimeVm.state.value.isLoading && showtimeVm.state.value.isEmptyForDate
            }
            assertFalse(showtimeVm.validateSelection(12))

            showtimeVm.selectDate(LocalDate.of(2026, 12, 20))
            awaitCondition("returned to populated date") {
                !showtimeVm.state.value.isLoading && showtimeVm.state.value.showtimes.size == 1
            }

            // Handoff 3: Showtime -> Member 3 BookingFlow.start(showtimeId = 12)
            val selectedShowtimeId = showtimeVm.state.value.showtimes.single().showtimeId
            assertEquals(12, selectedShowtimeId)
            assertTrue(showtimeVm.validateSelection(selectedShowtimeId))
            assertNull(session.identity.value)
        } finally {
            job.cancelAndJoin()
        }
    }
}
