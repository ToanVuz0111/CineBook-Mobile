package com.cinebook.mobile.ui.home

import com.cinebook.mobile.data.model.ApiErrorDto
import com.cinebook.mobile.data.model.GenreDto
import com.cinebook.mobile.data.model.MovieDto
import com.cinebook.mobile.data.model.MovieStatus
import com.cinebook.mobile.data.model.PageDto
import com.cinebook.mobile.data.remote.NetworkError
import com.cinebook.mobile.data.remote.NetworkFailure
import com.cinebook.mobile.data.repository.CatalogError
import com.cinebook.mobile.data.repository.MovieCatalogSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeMovieCatalogSource(
    var onMovies: suspend (page: Int, size: Int, search: String?, status: String?) -> PageDto<MovieDto>,
) : MovieCatalogSource {
    val requests = mutableListOf<MovieQuery>()

    data class MovieQuery(
        val page: Int,
        val size: Int,
        val search: String?,
        val status: String?,
    )

    override suspend fun movies(
        page: Int,
        size: Int,
        search: String?,
        status: String?,
    ): PageDto<MovieDto> {
        requests += MovieQuery(page, size, search, status)
        return onMovies(page, size, search, status)
    }

    override suspend fun movie(id: Int): MovieDto =
        throw UnsupportedOperationException("Unused in HomeViewModelTest")

    override suspend fun genres(): List<GenreDto> =
        throw UnsupportedOperationException("Unused in HomeViewModelTest")
}

class HomeViewModelTest {
    private fun sampleMovie(id: Int, title: String = "Movie $id", releaseDate: String? = "2026-12-01") =
        MovieDto(
            movieId = id,
            title = title,
            durationMinutes = 120 + id,
            releaseDate = releaseDate,
            genres = listOf("Action", "Drama"),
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
    fun formattersPreserveCalendarReleaseDatesAndInitials() {
        assertEquals("169 min", formatDurationMinutes(169))
        assertEquals("07/11/2014", formatMovieReleaseDate("2014-11-07"))
        assertNull(formatMovieReleaseDate(null))
        assertNull(formatMovieReleaseDate("   "))
        assertEquals("2026/99/99", formatMovieReleaseDate("2026/99/99"))
        assertEquals("IN", posterInitials("Inception"))
        assertEquals("TD", posterInitials("The Dark Knight"))
        assertEquals("CB", posterInitials("   "))
    }

    @Test
    fun initialLoadRequestsActiveMoviesAndExposesEmptyStateWhenNoActiveFilmsExist() = runBlocking {
        withTestScope { scope ->
            val gate = CompletableDeferred<PageDto<MovieDto>>()
            val source = FakeMovieCatalogSource { _, _, _, _ -> gate.await() }

            val viewModel = HomeViewModel(repository = source, pageSize = 2, coroutineScope = scope)
            assertTrue(viewModel.state.value.isInitialLoading)
            assertEquals(
                listOf(FakeMovieCatalogSource.MovieQuery(0, 2, null, MovieStatus.ACTIVE)),
                source.requests,
            )

            gate.complete(
                PageDto(
                    items = emptyList(),
                    page = 0,
                    size = 2,
                    totalElements = 0L,
                    totalPages = 0L,
                ),
            )
            yield()

            val state = viewModel.state.value
            assertFalse(state.isInitialLoading)
            assertTrue(state.isEmpty)
            assertFalse(state.hasNextPage)
            assertNull(state.error)
        }
    }

    @Test
    fun retryOnlyRepeatsTransientFailuresAndIgnoresNonRetryableErrors() = runBlocking {
        withTestScope { scope ->
            var shouldFailTransient = true
            val transientSource = FakeMovieCatalogSource { _, _, _, _ ->
                if (shouldFailTransient) {
                    throw NetworkFailure(
                        NetworkError.Http(503, ApiErrorDto("SERVICE_UNAVAILABLE", "db unavailable")),
                    )
                }
                PageDto(
                    items = listOf(sampleMovie(1, "Interstellar")),
                    page = 0,
                    size = 20,
                    totalElements = 1L,
                    totalPages = 1L,
                )
            }

            val transientVm = HomeViewModel(repository = transientSource, coroutineScope = scope)
            assertTrue(transientVm.state.value.error is CatalogError.Transient)
            assertTrue(transientVm.state.value.error?.canRetry == true)

            shouldFailTransient = false
            transientVm.retry()

            assertNull(transientVm.state.value.error)
            assertEquals(listOf("Interstellar"), transientVm.state.value.movies.map { it.title })
            assertEquals(2, transientSource.requests.size)

            val nonRetryableSource = FakeMovieCatalogSource { _, _, _, _ ->
                throw NetworkFailure(NetworkError.Unconfigured)
            }
            val nonRetryableVm = HomeViewModel(repository = nonRetryableSource, coroutineScope = scope)
            assertEquals(CatalogError.Unconfigured, nonRetryableVm.state.value.error)
            assertFalse(nonRetryableVm.state.value.error?.canRetry == true)

            nonRetryableVm.retry()
            assertEquals(1, nonRetryableSource.requests.size)
        }
    }

    @Test
    fun paginationPreventsDuplicateInFlightLoadsDeduplicatesMoviesAndStopsAtLastPage() = runBlocking {
        withTestScope { scope ->
            val page1Gate = CompletableDeferred<PageDto<MovieDto>>()
            val source = FakeMovieCatalogSource { page, size, _, _ ->
                when (page) {
                    0 -> PageDto(
                        items = listOf(sampleMovie(1), sampleMovie(2)),
                        page = 0,
                        size = size,
                        totalElements = 3L,
                        totalPages = 2L,
                    )
                    1 -> page1Gate.await()
                    else -> error("Unexpected page $page")
                }
            }

            val viewModel = HomeViewModel(repository = source, pageSize = 2, coroutineScope = scope)
            assertEquals(listOf(1, 2), viewModel.state.value.movies.map { it.movieId })
            assertTrue(viewModel.state.value.hasNextPage)

            viewModel.loadNextPage()
            viewModel.loadNextPage()
            assertTrue(viewModel.state.value.isLoadingMore)
            assertEquals(2, source.requests.size)

            page1Gate.complete(
                PageDto(
                    items = listOf(sampleMovie(2), sampleMovie(3, releaseDate = null)),
                    page = 1,
                    size = 2,
                    totalElements = 3L,
                    totalPages = 2L,
                ),
            )
            yield()

            val finalState = viewModel.state.value
            assertFalse(finalState.isLoadingMore)
            assertFalse(finalState.hasNextPage)
            assertEquals(listOf(1, 2, 3), finalState.movies.map { it.movieId })

            viewModel.loadNextPage()
            assertEquals(2, source.requests.size)
        }
    }

    @Test
    fun appendFailureBlocksAutomaticScrollReloadUntilExplicitRetryAndRefreshCancelsInFlightPage() = runBlocking {
        withTestScope { scope ->
            var failPage1 = true
            val source = FakeMovieCatalogSource { page, size, _, _ ->
                when (page) {
                    0 -> PageDto(
                        items = listOf(sampleMovie(10)),
                        page = 0,
                        size = size,
                        totalElements = 2L,
                        totalPages = 2L,
                    )
                    1 -> {
                        if (failPage1) throw NetworkFailure(NetworkError.Connection)
                        PageDto(
                            items = listOf(sampleMovie(11)),
                            page = 1,
                            size = size,
                            totalElements = 2L,
                            totalPages = 2L,
                        )
                    }
                    else -> error("Unexpected page $page")
                }
            }

            val viewModel = HomeViewModel(repository = source, pageSize = 1, coroutineScope = scope)
            viewModel.loadNextPage()
            assertEquals(listOf(10), viewModel.state.value.movies.map { it.movieId })
            assertTrue(viewModel.state.value.appendError is CatalogError.Transient)

            // Scroll auto-trigger should not re-fire while appendError is unresolved.
            viewModel.loadNextPage()
            assertEquals(2, source.requests.size)

            failPage1 = false
            viewModel.retryNextPage()
            assertNull(viewModel.state.value.appendError)
            assertEquals(listOf(10, 11), viewModel.state.value.movies.map { it.movieId })

            // Refresh replaces list cleanly from page 0 while retaining items during loading.
            val refreshGate = CompletableDeferred<PageDto<MovieDto>>()
            source.onMovies = { _, size, _, _ -> refreshGate.await().copy(size = size) }
            viewModel.refresh()
            assertTrue(viewModel.state.value.isRefreshing)
            assertEquals(listOf(10, 11), viewModel.state.value.movies.map { it.movieId })

            refreshGate.complete(
                PageDto(
                    items = listOf(sampleMovie(20, "Refreshed Film")),
                    page = 0,
                    size = 1,
                    totalElements = 1L,
                    totalPages = 1L,
                ),
            )
            yield()

            assertFalse(viewModel.state.value.isRefreshing)
            assertEquals(listOf(20), viewModel.state.value.movies.map { it.movieId })
        }
    }
}
