package com.cinebook.mobile.ui.movie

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

private class FakeDetailCatalogSource(
    var onMovie: suspend (id: Int) -> MovieDto,
) : MovieCatalogSource {
    val requestedIds = mutableListOf<Int>()

    override suspend fun movie(id: Int): MovieDto {
        requestedIds += id
        return onMovie(id)
    }

    override suspend fun movies(
        page: Int,
        size: Int,
        search: String?,
        status: String?,
    ): PageDto<MovieDto> = throw UnsupportedOperationException("Unused in MovieDetailViewModelTest")

    override suspend fun genres(): List<GenreDto> =
        throw UnsupportedOperationException("Unused in MovieDetailViewModelTest")
}

class MovieDetailViewModelTest {
    private val activeInception = MovieDto(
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
    fun loadsActiveMovieAndHandlesNullableReleaseDateAndInactiveStatus() = runBlocking {
        withTestScope { scope ->
            val gate = CompletableDeferred<MovieDto>()
            val source = FakeDetailCatalogSource { gate.await() }

            val activeVm = MovieDetailViewModel(movieId = 2, repository = source, coroutineScope = scope)
            assertTrue(activeVm.state.value.isLoading)
            assertFalse(activeVm.state.value.canSelectShowtime)
            assertFalse(activeVm.validateShowtimeNavigation())
            assertEquals(listOf(2), source.requestedIds)

            gate.complete(activeInception)
            yield()

            assertFalse(activeVm.state.value.isLoading)
            assertEquals(activeInception, activeVm.state.value.movie)
            assertTrue(activeVm.state.value.canSelectShowtime)
            assertTrue(activeVm.validateShowtimeNavigation())
            assertNull(activeVm.state.value.error)

            val inactiveMovie = MovieDto(
                movieId = 9,
                title = "Archived Feature",
                durationMinutes = 102,
                releaseDate = null,
                genres = emptyList(),
                status = MovieStatus.INACTIVE,
            )
            val inactiveSource = FakeDetailCatalogSource { inactiveMovie }
            val inactiveVm = MovieDetailViewModel(
                movieId = 9,
                repository = inactiveSource,
                coroutineScope = scope,
            )

            assertEquals(inactiveMovie, inactiveVm.state.value.movie)
            assertNull(inactiveVm.state.value.movie?.releaseDate)
            assertFalse(inactiveVm.state.value.canSelectShowtime)
            assertFalse(inactiveVm.validateShowtimeNavigation())
        }
    }

    @Test
    fun rejectsNonPositiveIdAndMaps404ToNonRetryableNotFound() = runBlocking {
        withTestScope { scope ->
            val source = FakeDetailCatalogSource {
                throw NetworkFailure(
                    NetworkError.Http(404, ApiErrorDto("MOVIE_NOT_FOUND", "not found")),
                )
            }

            val invalidIdVm = MovieDetailViewModel(movieId = 0, repository = source, coroutineScope = scope)
            assertFalse(invalidIdVm.state.value.isLoading)
            assertTrue(invalidIdVm.state.value.isNotFound)
            assertFalse(invalidIdVm.state.value.canSelectShowtime)
            assertTrue(source.requestedIds.isEmpty())

            val notFoundVm = MovieDetailViewModel(movieId = 404, repository = source, coroutineScope = scope)
            assertFalse(notFoundVm.state.value.isLoading)
            assertTrue(notFoundVm.state.value.isNotFound)
            assertTrue(notFoundVm.state.value.error is CatalogError.NotFound)
            assertFalse(notFoundVm.state.value.error?.canRetry == true)
            assertFalse(notFoundVm.state.value.canSelectShowtime)

            notFoundVm.retry()
            assertEquals(listOf(404), source.requestedIds)
        }
    }

    @Test
    fun retriesTransientFailureAndRetainsContentDuringRefresh() = runBlocking {
        withTestScope { scope ->
            var shouldFail = true
            val initialMovie = MovieDto(
                movieId = 1,
                title = "Interstellar",
                durationMinutes = 169,
                releaseDate = "2014-11-07",
                genres = listOf("Adventure", "Science Fiction"),
                status = MovieStatus.ACTIVE,
            )
            val source = FakeDetailCatalogSource {
                if (shouldFail) throw NetworkFailure(NetworkError.Timeout)
                initialMovie
            }

            val viewModel = MovieDetailViewModel(movieId = 1, repository = source, coroutineScope = scope)
            assertTrue(viewModel.state.value.error is CatalogError.Transient)
            assertTrue(viewModel.state.value.error?.canRetry == true)
            assertFalse(viewModel.state.value.canSelectShowtime)

            shouldFail = false
            viewModel.retry()
            assertEquals(initialMovie, viewModel.state.value.movie)
            assertNull(viewModel.state.value.error)
            assertTrue(viewModel.state.value.canSelectShowtime)

            val refreshGate = CompletableDeferred<MovieDto>()
            source.onMovie = { refreshGate.await() }
            viewModel.refresh()
            assertTrue(viewModel.state.value.isRefreshing)
            assertEquals(initialMovie, viewModel.state.value.movie)
            assertFalse(viewModel.state.value.canSelectShowtime)
            assertFalse(viewModel.validateShowtimeNavigation())

            val updatedMovie = initialMovie.copy(durationMinutes = 170)
            refreshGate.complete(updatedMovie)
            yield()

            assertFalse(viewModel.state.value.isRefreshing)
            assertEquals(170, viewModel.state.value.movie?.durationMinutes)
            assertTrue(viewModel.state.value.canSelectShowtime)
            assertTrue(viewModel.validateShowtimeNavigation())
        }
    }

    @Test
    fun cachedActiveMovieCannotNavigateToShowtimesAfter404InvalidResponseOrRefreshFailure() = runBlocking {
        withTestScope { scope ->
            // 1. Cached ACTIVE movie -> refresh returns 404 MOVIE_NOT_FOUND
            val source404 = FakeDetailCatalogSource { activeInception }
            val vm404 = MovieDetailViewModel(movieId = 2, repository = source404, coroutineScope = scope)
            assertTrue(vm404.state.value.canSelectShowtime)
            assertTrue(vm404.validateShowtimeNavigation())

            source404.onMovie = {
                throw NetworkFailure(
                    NetworkError.Http(404, ApiErrorDto("MOVIE_NOT_FOUND", "deleted")),
                )
            }
            vm404.refresh()
            assertNull(vm404.state.value.movie)
            assertTrue(vm404.state.value.isNotFound)
            assertFalse(vm404.state.value.canSelectShowtime)
            assertFalse(vm404.validateShowtimeNavigation())

            // 2. Cached ACTIVE movie -> refresh returns NetworkError.InvalidResponse (malformed JSON)
            val sourceMalformed = FakeDetailCatalogSource { activeInception }
            val vmMalformed = MovieDetailViewModel(
                movieId = 2,
                repository = sourceMalformed,
                coroutineScope = scope,
            )
            assertTrue(vmMalformed.state.value.canSelectShowtime)

            sourceMalformed.onMovie = { throw NetworkFailure(NetworkError.InvalidResponse) }
            vmMalformed.refresh()
            assertNull(vmMalformed.state.value.movie)
            assertEquals(CatalogError.InvalidResponse, vmMalformed.state.value.error)
            assertFalse(vmMalformed.state.value.canSelectShowtime)
            assertFalse(vmMalformed.validateShowtimeNavigation())

            // 3. Cached ACTIVE movie -> refresh returns semantically invalid MovieDto (unknown status / mismatched ID)
            val sourceSemanticInvalid = FakeDetailCatalogSource { activeInception }
            val vmSemanticInvalid = MovieDetailViewModel(
                movieId = 2,
                repository = sourceSemanticInvalid,
                coroutineScope = scope,
            )
            assertTrue(vmSemanticInvalid.state.value.canSelectShowtime)

            sourceSemanticInvalid.onMovie = { activeInception.copy(status = "ARCHIVED_UNKNOWN") }
            vmSemanticInvalid.refresh()
            assertNull(vmSemanticInvalid.state.value.movie)
            assertEquals(CatalogError.InvalidResponse, vmSemanticInvalid.state.value.error)
            assertFalse(vmSemanticInvalid.state.value.canSelectShowtime)
            assertFalse(vmSemanticInvalid.validateShowtimeNavigation())

            // 4. Cached ACTIVE movie -> refresh fails transiently (503): cached movie stays visible,
            //    but canSelectShowtime must be false while error is unresolved.
            var failTransient = true
            val sourceTransient = FakeDetailCatalogSource { activeInception }
            val vmTransient = MovieDetailViewModel(
                movieId = 2,
                repository = sourceTransient,
                coroutineScope = scope,
            )
            sourceTransient.onMovie = {
                if (failTransient) {
                    throw NetworkFailure(
                        NetworkError.Http(503, ApiErrorDto("SERVICE_UNAVAILABLE", "down")),
                    )
                }
                activeInception
            }
            vmTransient.refresh()
            assertEquals(activeInception, vmTransient.state.value.movie)
            assertTrue(vmTransient.state.value.error is CatalogError.Transient)
            assertFalse(vmTransient.state.value.canSelectShowtime)
            assertFalse(vmTransient.validateShowtimeNavigation())

            failTransient = false
            vmTransient.retry()
            assertTrue(vmTransient.state.value.canSelectShowtime)
            assertTrue(vmTransient.validateShowtimeNavigation())

            // 5. Direct UiState invariant checks even when constructed with cached ACTIVE movie + error
            assertFalse(
                MovieDetailUiState(
                    movieId = 2,
                    movie = activeInception,
                    isLoading = false,
                    error = CatalogError.NotFound("Missing", "MOVIE_NOT_FOUND"),
                ).canSelectShowtime,
            )
            assertFalse(
                MovieDetailUiState(
                    movieId = 2,
                    movie = activeInception,
                    isLoading = false,
                    error = CatalogError.InvalidResponse,
                ).canSelectShowtime,
            )
            assertFalse(
                MovieDetailUiState(
                    movieId = 2,
                    movie = activeInception.copy(movieId = 99),
                    isLoading = false,
                ).canSelectShowtime,
            )
        }
    }
}
