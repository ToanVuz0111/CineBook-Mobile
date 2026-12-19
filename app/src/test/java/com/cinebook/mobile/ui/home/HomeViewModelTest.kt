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
import com.cinebook.mobile.data.repository.MovieRepository
import java.util.Collections
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeMovieCatalogSource(
    @Volatile var onMovies: suspend (page: Int, size: Int, search: String?, status: String?) -> PageDto<MovieDto>,
) : MovieCatalogSource {
    val requests: MutableList<MovieQuery> = Collections.synchronizedList(mutableListOf())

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

            val viewModel = HomeViewModel(
                repository = source,
                pageSize = 2,
                searchDebounceMs = 0L,
                coroutineScope = scope,
            )
            assertTrue(viewModel.state.value.isInitialLoading)
            assertEquals(
                listOf(FakeMovieCatalogSource.MovieQuery(0, 2, null, MovieStatus.ACTIVE)),
                source.requests.toList(),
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
            assertFalse(state.isSearching)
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

            val transientVm = HomeViewModel(
                repository = transientSource,
                searchDebounceMs = 0L,
                coroutineScope = scope,
            )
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
            val nonRetryableVm = HomeViewModel(
                repository = nonRetryableSource,
                searchDebounceMs = 0L,
                coroutineScope = scope,
            )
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

            val viewModel = HomeViewModel(
                repository = source,
                pageSize = 2,
                searchDebounceMs = 0L,
                coroutineScope = scope,
            )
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

            val viewModel = HomeViewModel(
                repository = source,
                pageSize = 1,
                searchDebounceMs = 0L,
                coroutineScope = scope,
            )
            viewModel.loadNextPage()
            assertEquals(listOf(10), viewModel.state.value.movies.map { it.movieId })
            assertTrue(viewModel.state.value.appendError is CatalogError.Transient)

            viewModel.loadNextPage()
            assertEquals(2, source.requests.size)

            failPage1 = false
            viewModel.retryNextPage()
            assertNull(viewModel.state.value.appendError)
            assertEquals(listOf(10, 11), viewModel.state.value.movies.map { it.movieId })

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

    @Test
    fun searchDebouncesRapidTypingCapsAt200CharsResetsPaginationAndSupportsClear() = runBlocking {
        assertTrue(HomeViewModel.DEFAULT_SEARCH_DEBOUNCE_MS in 300L..500L)

        val job = SupervisorJob()
        val scope = CoroutineScope(Dispatchers.Default + job)
        try {
            val initialDone = CompletableDeferred<Unit>()
            val searchDone = CompletableDeferred<Unit>()
            val source = FakeMovieCatalogSource { page, size, search, _ ->
                val result = when {
                    search == null && page == 0 -> PageDto(
                        items = listOf(sampleMovie(1, "Interstellar"), sampleMovie(2, "Inception")),
                        page = 0,
                        size = size,
                        totalElements = 4L,
                        totalPages = 2L,
                    )
                    search == null && page == 1 -> PageDto(
                        items = listOf(sampleMovie(3, "Dunkirk"), sampleMovie(4, "Tenet")),
                        page = 1,
                        size = size,
                        totalElements = 4L,
                        totalPages = 2L,
                    )
                    search == "avatar" -> PageDto(
                        items = listOf(sampleMovie(7, "Avatar")),
                        page = 0,
                        size = size,
                        totalElements = 2L,
                        totalPages = 2L,
                    )
                    search == "zzzz" -> PageDto(
                        items = emptyList(),
                        page = 0,
                        size = size,
                        totalElements = 0L,
                        totalPages = 0L,
                    )
                    else -> PageDto(
                        items = emptyList(),
                        page = page,
                        size = size,
                        totalElements = 0L,
                        totalPages = 0L,
                    )
                }
                if (search == null && page == 0 && !initialDone.isCompleted) initialDone.complete(Unit)
                if (search == "avatar" && !searchDone.isCompleted) searchDone.complete(Unit)
                result
            }

            val viewModel = HomeViewModel(
                repository = source,
                pageSize = 2,
                searchDebounceMs = 60L,
                coroutineScope = scope,
            )
            initialDone.await()
            delay(20L)

            // Advance to page 1 before searching so we can verify pagination resets to page 0.
            viewModel.loadNextPage()
            delay(30L)
            assertEquals(1, viewModel.state.value.page)
            assertEquals(4, viewModel.state.value.movies.size)

            val requestsBeforeTyping = source.requests.size
            viewModel.onSearchQueryChange("a")
            viewModel.onSearchQueryChange("av")
            viewModel.onSearchQueryChange("ava")
            viewModel.onSearchQueryChange("  avatar  ")

            // Immediately resets page to 0 while debouncing.
            assertEquals(0, viewModel.state.value.page)
            assertEquals("  avatar  ", viewModel.state.value.searchQuery)
            assertEquals("avatar", viewModel.state.value.appliedQuery)

            searchDone.await()
            delay(20L)

            // Rapid intermediate keystrokes coalesced into a single search request at page 0.
            assertEquals(requestsBeforeTyping + 1, source.requests.size)
            assertEquals(
                FakeMovieCatalogSource.MovieQuery(0, 2, "avatar", MovieStatus.ACTIVE),
                source.requests.last(),
            )
            assertEquals(listOf("Avatar"), viewModel.state.value.movies.map { it.title })

            // Enforces 200-character cap.
            val overlong = "x".repeat(MovieRepository.MAX_SEARCH_LENGTH + 25)
            viewModel.onSearchQueryChange(overlong)
            assertEquals(MovieRepository.MAX_SEARCH_LENGTH, viewModel.state.value.searchQuery.length)
            assertTrue(viewModel.state.value.isSearchLimitReached)

            // Empty search match state via immediate submitSearch().
            viewModel.onSearchQueryChange("zzzz")
            assertFalse(viewModel.state.value.isSearchLimitReached)
            viewModel.submitSearch()
            delay(30L)
            assertTrue(viewModel.state.value.isSearching)
            assertTrue(viewModel.state.value.isEmpty)
            assertEquals("zzzz", viewModel.state.value.appliedQuery)

            // Clearing search immediately restores full active list at page 0.
            viewModel.clearSearch()
            delay(30L)
            assertFalse(viewModel.state.value.isSearching)
            assertEquals("", viewModel.state.value.searchQuery)
            assertNull(viewModel.state.value.appliedQuery)
            assertEquals(0, viewModel.state.value.page)
            assertEquals(listOf("Interstellar", "Inception"), viewModel.state.value.movies.map { it.title })
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun staleOutOfOrderSearchResponsesNeverOverwriteNewerQueryResults() = runBlocking {
        withTestScope { scope ->
            val staleAvaGate = CompletableDeferred<PageDto<MovieDto>>()
            val freshAvatarGate = CompletableDeferred<PageDto<MovieDto>>()

            val source = FakeMovieCatalogSource { page, size, search, _ ->
                when (search) {
                    null -> PageDto(
                        items = listOf(sampleMovie(1, "Interstellar")),
                        page = page,
                        size = size,
                        totalElements = 1L,
                        totalPages = 1L,
                    )
                    // NonCancellable simulates an already-dispatched SessionManager read finishing late.
                    "ava" -> withContext(NonCancellable) { staleAvaGate.await() }
                    "avatar" -> freshAvatarGate.await()
                    else -> error("Unexpected search $search")
                }
            }

            val viewModel = HomeViewModel(
                repository = source,
                pageSize = 20,
                searchDebounceMs = 0L,
                coroutineScope = scope,
            )
            assertEquals(listOf("Interstellar"), viewModel.state.value.movies.map { it.title })

            // Dispatch query 1 ("ava"), then supersede with query 2 ("avatar") before query 1 completes.
            viewModel.onSearchQueryChange("ava")
            viewModel.onSearchQueryChange("avatar")

            // Complete newer query ("avatar") first.
            freshAvatarGate.complete(
                PageDto(
                    items = listOf(sampleMovie(7, "Avatar: The Way of Water")),
                    page = 0,
                    size = 20,
                    totalElements = 1L,
                    totalPages = 1L,
                ),
            )
            yield()
            assertEquals(listOf("Avatar: The Way of Water"), viewModel.state.value.movies.map { it.title })

            // Now complete older query ("ava") late — must be discarded!
            staleAvaGate.complete(
                PageDto(
                    items = listOf(sampleMovie(99, "Stale Ava Match")),
                    page = 0,
                    size = 20,
                    totalElements = 1L,
                    totalPages = 1L,
                ),
            )
            yield()

            assertEquals("avatar", viewModel.state.value.appliedQuery)
            assertEquals(listOf("Avatar: The Way of Water"), viewModel.state.value.movies.map { it.title })
            assertFalse(viewModel.state.value.isInitialLoading)
        }
    }
}
