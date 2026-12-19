package com.cinebook.mobile.data

import com.cinebook.mobile.data.model.GenreDto
import com.cinebook.mobile.data.model.MovieDto
import com.cinebook.mobile.data.model.MovieStatus
import com.cinebook.mobile.data.model.PageDto
import com.cinebook.mobile.data.model.releaseLocalDate
import com.cinebook.mobile.data.remote.ApiClient
import com.cinebook.mobile.data.remote.NetworkError
import com.cinebook.mobile.data.remote.NetworkFailure
import com.cinebook.mobile.data.remote.SessionManager
import com.cinebook.mobile.data.repository.CatalogError
import com.cinebook.mobile.data.repository.MovieRepository
import com.cinebook.mobile.data.repository.toCatalogError
import com.cinebook.mobile.di.AppContainer
import com.squareup.moshi.Types
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class MovieRepositoryTest {
    private val moshi = AppContainer.createMoshi()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private lateinit var session: SessionManager
    private lateinit var repository: MovieRepository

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
        repository = MovieRepository(session)
    }

    @After
    fun stop() {
        server.stop(0)
    }

    @Test
    fun movieDtosDecodeFullNullableAndPagedPayloads() {
        val movieAdapter = moshi.adapter(MovieDto::class.java)
        val full = requireNotNull(
            movieAdapter.fromJson(
                """
                {
                    "movieId": 1,
                    "title": "Interstellar",
                    "durationMinutes": 169,
                    "releaseDate": "2014-11-07",
                    "genres": ["Adventure", "Science Fiction"],
                    "status": "ACTIVE"
                }
                """.trimIndent(),
            ),
        )
        assertEquals(1, full.movieId)
        assertEquals("Interstellar", full.title)
        assertEquals(169, full.durationMinutes)
        assertEquals("2014-11-07", full.releaseDate)
        assertEquals(LocalDate.of(2014, 11, 7), full.releaseLocalDate())
        assertEquals(listOf("Adventure", "Science Fiction"), full.genres)
        assertEquals(MovieStatus.ACTIVE, full.status)

        val explicitNull = requireNotNull(
            movieAdapter.fromJson(
                """{"movieId":2,"title":"Untitled","durationMinutes":95,"releaseDate":null,"genres":[],"status":"INACTIVE"}""",
            ),
        )
        assertNull(explicitNull.releaseDate)
        assertNull(explicitNull.releaseLocalDate())
        assertTrue(explicitNull.genres.isEmpty())
        assertEquals(MovieStatus.INACTIVE, explicitNull.status)

        val omittedDate = requireNotNull(
            movieAdapter.fromJson(
                """{"movieId":3,"title":"Draft","durationMinutes":100,"genres":["Drama"],"status":"ACTIVE"}""",
            ),
        )
        assertNull(omittedDate.releaseDate)
        assertNull(omittedDate.releaseLocalDate())

        val invalidDate = omittedDate.copy(releaseDate = "not-a-date")
        assertNull(invalidDate.releaseLocalDate())

        val pageType = Types.newParameterizedType(PageDto::class.java, MovieDto::class.java)
        val page = requireNotNull(
            moshi.adapter<PageDto<MovieDto>>(pageType).fromJson(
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
                    "size": 20,
                    "totalElements": 9,
                    "totalPages": 1
                }
                """.trimIndent(),
            ),
        )
        assertEquals(0, page.page)
        assertEquals(20, page.size)
        assertEquals(9L, page.totalElements)
        assertEquals(1L, page.totalPages)
        assertEquals("Inception", page.items.single().title)

        val genreListType = Types.newParameterizedType(List::class.java, GenreDto::class.java)
        val genres = requireNotNull(
            moshi.adapter<List<GenreDto>>(genreListType).fromJson(
                """[{"genreId":1,"genreName":"Action"},{"genreId":2,"genreName":"Adventure"}]""",
            ),
        )
        assertEquals(listOf(GenreDto(1, "Action"), GenreDto(2, "Adventure")), genres)
    }

    @Test
    fun repositoryReadsActiveMoviesTrimmedSearchDetailAndGenresAsGuest() = runBlocking {
        val lastQuery = AtomicReference<String?>()
        val sawCookie = AtomicReference<String?>()
        server.createContext("/api/movies") { ex ->
            sawCookie.set(ex.requestHeaders.getFirst("Cookie"))
            if (ex.requestURI.path == "/api/movies/2") {
                ex.reply(
                    200,
                    """{"movieId":2,"title":"Inception","durationMinutes":148,"releaseDate":"2010-07-16","genres":["Action","Science Fiction"],"status":"ACTIVE"}""",
                )
            } else {
                lastQuery.set(ex.requestURI.rawQuery)
                ex.reply(
                    200,
                    """
                    {
                        "items": [
                            {"movieId":2,"title":"Inception","durationMinutes":148,"releaseDate":"2010-07-16","genres":["Action"],"status":"ACTIVE"},
                            {"movieId":9,"title":"TBA Film","durationMinutes":110,"releaseDate":null,"genres":[],"status":"ACTIVE"}
                        ],
                        "page": 0,
                        "size": 20,
                        "totalElements": 2,
                        "totalPages": 1
                    }
                    """.trimIndent(),
                )
            }
        }
        server.createContext("/api/genres") { ex ->
            ex.reply(
                200,
                """[{"genreId":1,"genreName":"Action"},{"genreId":6,"genreName":"Science Fiction"}]""",
            )
        }

        val defaultPage = repository.movies()
        assertEquals("page=0&size=20&status=ACTIVE", lastQuery.get())
        assertNull(sawCookie.get())
        assertEquals(2, defaultPage.items.size)
        assertNull(defaultPage.items[1].releaseDate)

        repository.movies(page = 1, size = 10, search = "  Inception  ", status = null)
        assertEquals("page=1&size=10&search=Inception", lastQuery.get())

        repository.movies(page = 0, size = 5, search = "   ", status = "  ")
        assertEquals("page=0&size=5", lastQuery.get())

        val detail = repository.movie(2)
        assertEquals(2, detail.movieId)
        assertEquals("Inception", detail.title)

        val genres = repository.genres()
        assertEquals(2, genres.size)
        assertEquals("Science Fiction", genres[1].genreName)
    }

    @Test
    fun repositoryAndErrorMapperClassifyHttpMalformedConnectionAndUnconfiguredFailures() = runBlocking {
        server.createContext("/api/movies/404") { ex ->
            ex.reply(404, """{"code":"MOVIE_NOT_FOUND","message":"internal sql detail"}""")
        }
        val notFoundFailure = captureFailure { repository.movie(404) }
        val notFound = notFoundFailure.toCatalogError()
        assertTrue(notFound is CatalogError.NotFound)
        assertEquals("MOVIE_NOT_FOUND", (notFound as CatalogError.NotFound).code)
        assertFalse(notFound.canRetry)
        assertFalse(notFound.message.contains("internal"))

        server.createContext("/api/movies") { ex ->
            ex.reply(
                400,
                """{"code":"VALIDATION_ERROR","message":"bad query","fieldErrors":{"search":"too long"}}""",
            )
        }
        val validation = captureFailure { repository.movies(page = -1) }.toCatalogError()
        assertTrue(validation is CatalogError.InvalidQuery)
        assertFalse(validation.canRetry)
        assertEquals("Invalid value", (validation as CatalogError.InvalidQuery).fieldErrors["search"])
        server.removeContext("/api/movies")

        server.createContext("/api/genres") { ex ->
            ex.reply(503, """{"code":"SERVICE_UNAVAILABLE","message":"db down"}""")
        }
        val unavailable = captureFailure { repository.genres() }.toCatalogError()
        assertTrue(unavailable is CatalogError.Transient)
        assertTrue(unavailable.canRetry)
        server.removeContext("/api/genres")

        server.createContext("/api/genres") { ex ->
            ex.reply(500, """{"code":"INTERNAL_ERROR","message":"boom"}""")
        }
        val serverError = captureFailure { repository.genres() }.toCatalogError()
        assertTrue(serverError is CatalogError.OperationFailed)
        assertEquals(500, (serverError as CatalogError.OperationFailed).status)
        assertFalse(serverError.canRetry)
        server.removeContext("/api/genres")

        server.createContext("/api/movies/99") { ex ->
            ex.reply(200, "{}")
        }
        val malformedFailure = captureFailure { repository.movie(99) }
        assertEquals(NetworkError.InvalidResponse, malformedFailure.error)
        val malformed = malformedFailure.toCatalogError()
        assertEquals(CatalogError.InvalidResponse, malformed)
        assertFalse(malformed.canRetry)

        server.createContext("/api/genres") { ex ->
            ex.close()
        }
        val disconnectedFailure = captureFailure { repository.genres() }
        assertEquals(NetworkError.Connection, disconnectedFailure.error)
        val disconnected = disconnectedFailure.toCatalogError()
        assertTrue(disconnected is CatalogError.Transient)
        assertTrue(disconnected.canRetry)

        val unconfiguredRepo = MovieRepository(SessionManager(ApiClient(null, moshi)))
        val unconfiguredFailure = captureFailure { unconfiguredRepo.movies() }
        assertEquals(NetworkError.Unconfigured, unconfiguredFailure.error)
        val unconfigured = unconfiguredFailure.toCatalogError()
        assertEquals(CatalogError.Unconfigured, unconfigured)
        assertFalse(unconfigured.canRetry)

        assertEquals(true, NetworkError.Timeout.toCatalogError().canRetry)
    }

    @Test
    fun cancellationWhileWaitingForSessionMutexPropagatesWithoutDispatch() = runBlocking {
        val firstEntered = CompletableDeferred<Unit>()
        val releaseFirst = CountDownLatch(1)
        val genreHits = AtomicInteger()

        server.createContext("/api/movies/1") { ex ->
            firstEntered.complete(Unit)
            releaseFirst.await(5, TimeUnit.SECONDS)
            ex.reply(
                200,
                """{"movieId":1,"title":"Interstellar","durationMinutes":169,"releaseDate":"2014-11-07","genres":["Adventure"],"status":"ACTIVE"}""",
            )
        }
        server.createContext("/api/genres") { ex ->
            genreHits.incrementAndGet()
            ex.reply(200, "[]")
        }

        val first = launch { repository.movie(1) }
        firstEntered.await()

        var cancelled = false
        val second = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                repository.genres()
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            }
        }
        second.cancel()
        second.join()

        releaseFirst.countDown()
        first.join()

        assertTrue(cancelled)
        assertEquals(0, genreHits.get())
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
