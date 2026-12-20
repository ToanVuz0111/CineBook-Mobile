package com.cinebook.mobile.data

import com.cinebook.mobile.data.model.ShowtimeDto
import com.cinebook.mobile.data.model.ShowtimeStatus
import com.cinebook.mobile.data.model.cinemaDate
import com.cinebook.mobile.data.model.currentCinemaDate
import com.cinebook.mobile.data.model.filterFutureScheduled
import com.cinebook.mobile.data.model.formatCinemaDate
import com.cinebook.mobile.data.model.formatCinemaDateTime
import com.cinebook.mobile.data.model.formatCinemaTime
import com.cinebook.mobile.data.model.formatVnd
import com.cinebook.mobile.data.model.isFutureScheduled
import com.cinebook.mobile.data.remote.ApiClient
import com.cinebook.mobile.data.remote.NetworkError
import com.cinebook.mobile.data.remote.NetworkFailure
import com.cinebook.mobile.data.remote.SessionManager
import com.cinebook.mobile.data.repository.CatalogError
import com.cinebook.mobile.data.repository.ShowtimeRepository
import com.cinebook.mobile.data.repository.toCatalogError
import com.cinebook.mobile.di.AppContainer
import com.squareup.moshi.Types
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class ShowtimeRepositoryTest {
    private val moshi = AppContainer.createMoshi()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private lateinit var session: SessionManager
    private lateinit var repository: ShowtimeRepository

    private fun HttpExchange.reply(status: Int, json: String) {
        val bytes = json.toByteArray()
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    @Before
    fun start() {
        server.start()
        session = SessionManager(
            ApiClient("http://127.0.0.1:${server.address.port}/api/", moshi),
        )
        repository = ShowtimeRepository(session)
    }

    @After
    fun stop() {
        server.stop(0)
    }

    @Test
    fun showtimeDtosDecodeLongVndPricesAndFormatAmountsAndCinemaTimestamps() {
        val listType = Types.newParameterizedType(List::class.java, ShowtimeDto::class.java)
        val decoded = requireNotNull(
            moshi.adapter<List<ShowtimeDto>>(listType).fromJson(
                """
                [
                    {
                        "showtimeId": 12,
                        "movieId": 2,
                        "roomId": 1,
                        "startTime": "2026-12-20T17:00:00+07:00",
                        "endTime": "2026-12-20T19:28:00+07:00",
                        "standardPrice": 75000,
                        "vipPrice": 3500000000,
                        "status": "SCHEDULED"
                    }
                ]
                """.trimIndent(),
            ),
        )
        val showtime = decoded.single()
        assertEquals(12, showtime.showtimeId)
        assertEquals(2, showtime.movieId)
        assertEquals(1, showtime.roomId)
        assertEquals(75_000L, showtime.standardPrice)
        assertEquals(3_500_000_000L, showtime.vipPrice)
        assertEquals(ShowtimeStatus.SCHEDULED, showtime.status)

        assertEquals("75.000 \u20AB", formatVnd(75_000L))
        assertEquals("185.000 \u20AB", formatVnd(185_000L))
        assertEquals("3.500.000.000 \u20AB", formatVnd(3_500_000_000L))
        assertEquals("20/12/2026 17:00", formatCinemaDateTime(showtime.startTime))
        assertEquals("17:00", formatCinemaTime(showtime.startTime))
        assertEquals("19:28", formatCinemaTime(showtime.endTime))
        assertEquals("20/12/2026", formatCinemaDate(LocalDate.of(2026, 12, 20)))
        assertNull(formatCinemaDateTime("not-a-timestamp"))
    }

    @Test
    fun cinemaZoneParsingAndNearMidnightComparisonsIgnoreDeviceDefaultZone() {
        val originalZone = TimeZone.getDefault()
        try {
            // Simulate an emulator configured to US Pacific Time (-08:00).
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))

            // 2026-12-20T18:00:00Z is 01:00 on 21 Dec in Ho Chi Minh City (+07:00),
            // even though it is still 10:00 on 20 Dec in Los Angeles.
            val fixedClock = Clock.fixed(Instant.parse("2026-12-20T18:00:00Z"), ZoneOffset.UTC)
            assertEquals(LocalDate.of(2026, 12, 21), currentCinemaDate(fixedClock))

            val now = Instant.parse("2026-12-20T17:00:00Z") // Exact midnight 21/12/2026 00:00 +07:00
            val previousEvening = ShowtimeDto(
                showtimeId = 1,
                movieId = 2,
                roomId = 1,
                startTime = "2026-12-20T23:45:00+07:00",
                endTime = "2026-12-21T02:00:00+07:00",
                standardPrice = 75_000L,
                vipPrice = 110_000L,
                status = ShowtimeStatus.SCHEDULED,
            )
            val exactBoundary = previousEvening.copy(
                showtimeId = 2,
                startTime = "2026-12-21T00:00:00+07:00",
            )
            val futureUtcEncoded = previousEvening.copy(
                showtimeId = 4,
                startTime = "2026-12-20T17:15:00Z", // 21/12/2026 00:15 +07:00
                endTime = "2026-12-20T19:43:00Z",
            )
            val futureMorning = previousEvening.copy(
                showtimeId = 3,
                startTime = "2026-12-21T09:30:00+07:00",
                endTime = "2026-12-21T11:58:00+07:00",
            )
            val cancelledFuture = futureMorning.copy(
                showtimeId = 5,
                status = ShowtimeStatus.CANCELLED,
            )

            assertEquals(LocalDate.of(2026, 12, 20), previousEvening.cinemaDate())
            assertEquals(LocalDate.of(2026, 12, 21), futureUtcEncoded.cinemaDate())
            assertEquals("21/12/2026 00:15", formatCinemaDateTime(futureUtcEncoded.startTime))

            assertFalse(previousEvening.isFutureScheduled(now))
            assertFalse(exactBoundary.isFutureScheduled(now))
            assertTrue(futureUtcEncoded.isFutureScheduled(now))
            assertFalse(cancelledFuture.isFutureScheduled(now))

            val filtered = listOf(
                futureMorning,
                cancelledFuture,
                previousEvening,
                exactBoundary,
                futureUtcEncoded,
            ).filterFutureScheduled(
                now = now,
                cinemaDate = LocalDate.of(2026, 12, 21),
            )
            assertEquals(listOf(4, 3), filtered.map { it.showtimeId })
        } finally {
            TimeZone.setDefault(originalZone)
        }
    }

    @Test
    fun repositoryReadsShowtimeArrayEmptyDayFutureFilterAndDetailAsGuest() = runBlocking {
        val lastQuery = AtomicReference<String?>()
        val sawCookie = AtomicReference<String?>()

        server.createContext("/api/showtimes") { ex ->
            sawCookie.set(ex.requestHeaders.getFirst("Cookie"))
            when (ex.requestURI.path) {
                "/api/showtimes/12" -> ex.reply(
                    200,
                    """
                    {
                        "showtimeId": 12,
                        "movieId": 2,
                        "roomId": 1,
                        "startTime": "2026-12-20T17:00:00+07:00",
                        "endTime": "2026-12-20T19:28:00+07:00",
                        "standardPrice": 75000,
                        "vipPrice": 110000,
                        "status": "SCHEDULED"
                    }
                    """.trimIndent(),
                )
                else -> {
                    lastQuery.set(ex.requestURI.rawQuery)
                    if (ex.requestURI.rawQuery?.contains("date=2026-12-25") == true) {
                        ex.reply(200, "[]")
                    } else {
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
                                }
                            ]
                            """.trimIndent(),
                        )
                    }
                }
            }
        }

        val allForDay = repository.showtimes(
            movieId = 2,
            date = LocalDate.of(2026, 12, 20),
        )
        assertEquals("movieId=2&date=2026-12-20&status=SCHEDULED", lastQuery.get())
        assertNull(sawCookie.get())
        assertEquals(listOf(11, 12), allForDay.map { it.showtimeId })

        val futureOnly = repository.futureScheduledShowtimes(
            movieId = 2,
            date = LocalDate.of(2026, 12, 20),
            now = Instant.parse("2026-12-20T05:00:00Z"), // 12:00 +07:00
        )
        assertEquals(listOf(12), futureOnly.map { it.showtimeId })

        val emptyDay = repository.showtimes(
            movieId = 2,
            date = LocalDate.of(2026, 12, 25),
        )
        assertTrue(emptyDay.isEmpty())

        val detail = repository.showtime(12)
        assertEquals(12, detail.showtimeId)
        assertEquals(110_000L, detail.vipPrice)
    }

    @Test
    fun repositoryClassifiesNotFoundValidationMalformedAndUnconfiguredErrors() = runBlocking {
        server.createContext("/api/showtimes/999") { ex ->
            ex.reply(404, """{"code":"SHOWTIME_NOT_FOUND","message":"db internal message"}""")
        }
        val notFound = captureFailure { repository.showtime(999) }.toCatalogError()
        assertTrue(notFound is CatalogError.NotFound)
        assertEquals("SHOWTIME_NOT_FOUND", (notFound as CatalogError.NotFound).code)
        assertEquals("This showtime is no longer available.", notFound.message)
        assertFalse(notFound.canRetry)

        server.createContext("/api/showtimes") { ex ->
            ex.reply(400, """{"code":"VALIDATION_ERROR","message":"bad filter"}""")
        }
        val invalid = captureFailure { repository.showtimes(movieId = -1) }.toCatalogError()
        assertTrue(invalid is CatalogError.InvalidQuery)
        assertFalse(invalid.canRetry)
        server.removeContext("/api/showtimes")

        server.createContext("/api/showtimes") { ex ->
            ex.reply(503, """{"code":"SERVICE_UNAVAILABLE","message":"down"}""")
        }
        val unavailable = captureFailure { repository.showtimes(movieId = 1) }.toCatalogError()
        assertTrue(unavailable is CatalogError.Transient)
        assertTrue(unavailable.canRetry)
        server.removeContext("/api/showtimes")

        server.createContext("/api/showtimes/55") { ex ->
            ex.reply(200, "{}")
        }
        val malformedFailure = captureFailure { repository.showtime(55) }
        assertEquals(NetworkError.InvalidResponse, malformedFailure.error)
        assertEquals(CatalogError.InvalidResponse, malformedFailure.toCatalogError())

        val unconfiguredRepo = ShowtimeRepository(SessionManager(ApiClient(null, moshi)))
        val unconfiguredFailure = captureFailure { unconfiguredRepo.showtime(12) }
        assertEquals(NetworkError.Unconfigured, unconfiguredFailure.error)
        assertEquals(CatalogError.Unconfigured, unconfiguredFailure.toCatalogError())
    }

    private suspend fun captureFailure(block: suspend () -> Any?): NetworkFailure {
        try {
            block()
        } catch (failure: NetworkFailure) {
            return failure
        }
        fail("Expected NetworkFailure")
        throw AssertionError("Unreachable")
    }
}
