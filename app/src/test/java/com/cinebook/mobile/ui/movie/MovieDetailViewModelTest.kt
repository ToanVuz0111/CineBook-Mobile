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
            assertEquals(listOf(2), source.requestedIds)

            val inception = MovieDto(
                movieId = 2,
                title = "Inception",
                durationMinutes = 148,
                releaseDate = "2010-07-16",
                genres = listOf("Action", "Science Fiction"),
                status = MovieStatus.ACTIVE,
            )
            gate.complete(inception)
            yield()

            assertFalse(activeVm.state.value.isLoading)
            assertEquals(inception, activeVm.state.value.movie)
            assertTrue(activeVm.state.value.canSelectShowtime)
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
            assertTrue(source.requestedIds.isEmpty())

            val notFoundVm = MovieDetailViewModel(movieId = 404, repository = source, coroutineScope = scope)
            assertFalse(notFoundVm.state.value.isLoading)
            assertTrue(notFoundVm.state.value.isNotFound)
            assertTrue(notFoundVm.state.value.error is CatalogError.NotFound)
            assertFalse(notFoundVm.state.value.error?.canRetry == true)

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

            shouldFail = false
            viewModel.retry()
            assertEquals(initialMovie, viewModel.state.value.movie)
            assertNull(viewModel.state.value.error)

            val refreshGate = CompletableDeferred<MovieDto>()
            source.onMovie = { refreshGate.await() }
            viewModel.refresh()
            assertTrue(viewModel.state.value.isRefreshing)
            assertEquals(initialMovie, viewModel.state.value.movie)

            val updatedMovie = initialMovie.copy(durationMinutes = 170)
            refreshGate.complete(updatedMovie)
            yield()

            assertFalse(viewModel.state.value.isRefreshing)
            assertEquals(170, viewModel.state.value.movie?.durationMinutes)
        }
    }
}
