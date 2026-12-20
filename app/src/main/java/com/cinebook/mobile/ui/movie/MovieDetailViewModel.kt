package com.cinebook.mobile.ui.movie

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.cinebook.mobile.data.model.MovieDto
import com.cinebook.mobile.data.model.MovieStatus
import com.cinebook.mobile.data.remote.NetworkFailure
import com.cinebook.mobile.data.repository.CatalogError
import com.cinebook.mobile.data.repository.MovieCatalogSource
import com.cinebook.mobile.data.repository.toCatalogError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal fun MovieDto.isValidForId(expectedMovieId: Int): Boolean =
    expectedMovieId > 0 &&
        movieId == expectedMovieId &&
        title.isNotBlank() &&
        durationMinutes > 0 &&
        (status == MovieStatus.ACTIVE || status == MovieStatus.INACTIVE)

data class MovieDetailUiState(
    val movieId: Int,
    val movie: MovieDto? = null,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val error: CatalogError? = null,
) {
    val isNotFound: Boolean
        get() = movieId <= 0 ||
            error is CatalogError.NotFound ||
            error is CatalogError.InvalidQuery

    val canSelectShowtime: Boolean
        get() = !isLoading &&
            !isRefreshing &&
            error == null &&
            !isNotFound &&
            movie != null &&
            movie.isValidForId(movieId) &&
            movie.status == MovieStatus.ACTIVE
}

class MovieDetailViewModel(
    private val movieId: Int,
    private val repository: MovieCatalogSource,
    coroutineScope: CoroutineScope? = null,
) : ViewModel() {
    private val scope: CoroutineScope = coroutineScope ?: viewModelScope
    private val mutableState = MutableStateFlow(MovieDetailUiState(movieId = movieId))
    val state: StateFlow<MovieDetailUiState> = mutableState.asStateFlow()

    private var loadJob: Job? = null

    init {
        if (movieId <= 0) {
            mutableState.value = MovieDetailUiState(
                movieId = movieId,
                isLoading = false,
                error = CatalogError.InvalidQuery("Invalid movie selection."),
            )
        } else {
            fetchDetail(isRefresh = false)
        }
    }

    fun refresh() {
        if (movieId <= 0) return
        val current = mutableState.value
        if (current.isLoading || current.isRefreshing) return
        fetchDetail(isRefresh = current.movie != null)
    }

    fun retry() {
        if (movieId <= 0) return
        val current = mutableState.value
        val activeError = current.error ?: return
        if (!activeError.canRetry) return
        fetchDetail(isRefresh = current.movie != null)
    }

    fun validateShowtimeNavigation(): Boolean =
        loadJob?.isActive != true && mutableState.value.canSelectShowtime

    private fun fetchDetail(isRefresh: Boolean) {
        if (loadJob?.isActive == true) return
        val current = mutableState.value
        mutableState.value = current.copy(
            isLoading = !isRefresh,
            isRefreshing = isRefresh,
            error = null,
        )

        loadJob = scope.launch {
            try {
                val detail = repository.movie(movieId)
                if (!detail.isValidForId(movieId)) {
                    mutableState.value = mutableState.value.copy(
                        movie = null,
                        isLoading = false,
                        isRefreshing = false,
                        error = CatalogError.InvalidResponse,
                    )
                    return@launch
                }
                mutableState.value = mutableState.value.copy(
                    movie = detail,
                    isLoading = false,
                    isRefreshing = false,
                    error = null,
                )
            } catch (failure: NetworkFailure) {
                val catalogError = failure.toCatalogError()
                val clearCachedMovie = catalogError is CatalogError.NotFound ||
                    catalogError is CatalogError.InvalidQuery ||
                    catalogError is CatalogError.InvalidResponse
                mutableState.value = mutableState.value.copy(
                    movie = if (clearCachedMovie) null else mutableState.value.movie,
                    isLoading = false,
                    isRefreshing = false,
                    error = catalogError,
                )
            }
        }
    }

    companion object {
        fun factory(
            movieId: Int,
            repository: MovieCatalogSource,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { MovieDetailViewModel(movieId = movieId, repository = repository) }
        }
    }
}
