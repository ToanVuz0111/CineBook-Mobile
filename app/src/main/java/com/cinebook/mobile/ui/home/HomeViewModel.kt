package com.cinebook.mobile.ui.home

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
import com.cinebook.mobile.data.repository.MovieRepository
import com.cinebook.mobile.data.repository.toCatalogError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class HomeUiState(
    val movies: List<MovieDto> = emptyList(),
    val page: Int = 0,
    val pageSize: Int = MovieRepository.DEFAULT_PAGE_SIZE,
    val totalElements: Long = 0L,
    val totalPages: Long = 0L,
    val isInitialLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val error: CatalogError? = null,
    val appendError: CatalogError? = null,
) {
    val isEmpty: Boolean
        get() = !isInitialLoading && error == null && movies.isEmpty()

    val hasNextPage: Boolean
        get() = movies.isNotEmpty() && (page + 1).toLong() < totalPages
}

class HomeViewModel(
    private val repository: MovieCatalogSource,
    private val pageSize: Int = MovieRepository.DEFAULT_PAGE_SIZE,
    coroutineScope: CoroutineScope? = null,
) : ViewModel() {
    private val scope: CoroutineScope = coroutineScope ?: viewModelScope
    private val mutableState = MutableStateFlow(HomeUiState(pageSize = pageSize))
    val state: StateFlow<HomeUiState> = mutableState.asStateFlow()

    private var firstPageJob: Job? = null
    private var nextPageJob: Job? = null
    private var inFlightNextPage: Int? = null

    init {
        loadFirstPage(isRefresh = false)
    }

    fun refresh() {
        val current = mutableState.value
        if (current.isInitialLoading || current.isRefreshing) return
        loadFirstPage(isRefresh = current.movies.isNotEmpty())
    }

    fun retry() {
        val current = mutableState.value
        val activeError = current.error ?: return
        if (!activeError.canRetry) return
        loadFirstPage(isRefresh = current.movies.isNotEmpty())
    }

    fun loadNextPage() {
        requestNextPage(allowErrorRetry = false)
    }

    fun retryNextPage() {
        val appendError = mutableState.value.appendError ?: return
        if (!appendError.canRetry) return
        requestNextPage(allowErrorRetry = true)
    }

    private fun loadFirstPage(isRefresh: Boolean) {
        if (firstPageJob?.isActive == true) return
        nextPageJob?.cancel()
        nextPageJob = null
        inFlightNextPage = null

        val current = mutableState.value
        mutableState.value = current.copy(
            isInitialLoading = !isRefresh,
            isRefreshing = isRefresh,
            isLoadingMore = false,
            error = null,
            appendError = null,
        )

        firstPageJob = scope.launch {
            try {
                val pageResult = repository.movies(
                    page = 0,
                    size = pageSize,
                    status = MovieStatus.ACTIVE,
                )
                mutableState.value = mutableState.value.copy(
                    movies = pageResult.items.distinctBy { it.movieId },
                    page = pageResult.page,
                    totalElements = pageResult.totalElements,
                    totalPages = pageResult.totalPages,
                    isInitialLoading = false,
                    isRefreshing = false,
                    isLoadingMore = false,
                    error = null,
                    appendError = null,
                )
            } catch (failure: NetworkFailure) {
                mutableState.value = mutableState.value.copy(
                    isInitialLoading = false,
                    isRefreshing = false,
                    error = failure.toCatalogError(),
                )
            }
        }
    }

    private fun requestNextPage(allowErrorRetry: Boolean) {
        val current = mutableState.value
        if (current.isInitialLoading || current.isRefreshing || current.isLoadingMore) return
        if (!current.hasNextPage) return
        if (!allowErrorRetry && current.appendError != null) return

        val targetPage = current.page + 1
        if (inFlightNextPage == targetPage || nextPageJob?.isActive == true) return

        inFlightNextPage = targetPage
        mutableState.value = current.copy(
            isLoadingMore = true,
            appendError = null,
        )

        nextPageJob = scope.launch {
            try {
                val pageResult = repository.movies(
                    page = targetPage,
                    size = pageSize,
                    status = MovieStatus.ACTIVE,
                )
                val latest = mutableState.value
                val merged = (latest.movies + pageResult.items).distinctBy { it.movieId }
                mutableState.value = latest.copy(
                    movies = merged,
                    page = pageResult.page,
                    totalElements = pageResult.totalElements,
                    totalPages = pageResult.totalPages,
                    isLoadingMore = false,
                    appendError = null,
                )
            } catch (failure: NetworkFailure) {
                mutableState.value = mutableState.value.copy(
                    isLoadingMore = false,
                    appendError = failure.toCatalogError(),
                )
            } finally {
                if (inFlightNextPage == targetPage) {
                    inFlightNextPage = null
                }
            }
        }
    }

    companion object {
        fun factory(repository: MovieCatalogSource): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { HomeViewModel(repository) }
            }
    }
}
