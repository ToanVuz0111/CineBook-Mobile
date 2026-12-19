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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class HomeUiState(
    val searchQuery: String = "",
    val appliedQuery: String? = null,
    val isSearchLimitReached: Boolean = false,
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
    val isSearching: Boolean
        get() = !appliedQuery.isNullOrEmpty()

    val isEmpty: Boolean
        get() = !isInitialLoading && error == null && movies.isEmpty()

    val hasNextPage: Boolean
        get() = movies.isNotEmpty() && (page + 1).toLong() < totalPages
}

class HomeViewModel(
    private val repository: MovieCatalogSource,
    private val pageSize: Int = MovieRepository.DEFAULT_PAGE_SIZE,
    private val searchDebounceMs: Long = DEFAULT_SEARCH_DEBOUNCE_MS,
    coroutineScope: CoroutineScope? = null,
) : ViewModel() {
    private val scope: CoroutineScope = coroutineScope ?: viewModelScope
    private val mutableState = MutableStateFlow(HomeUiState(pageSize = pageSize))
    val state: StateFlow<HomeUiState> = mutableState.asStateFlow()

    private var debounceJob: Job? = null
    private var firstPageJob: Job? = null
    private var nextPageJob: Job? = null
    private var inFlightNextPage: Int? = null
    private var queryGeneration: Long = 0L

    init {
        val generation = ++queryGeneration
        launchFirstPageRequest(query = null, generation = generation)
    }

    fun onSearchQueryChange(rawQuery: String) {
        val overLimit = rawQuery.length > MovieRepository.MAX_SEARCH_LENGTH
        val capped = if (overLimit) {
            rawQuery.take(MovieRepository.MAX_SEARCH_LENGTH)
        } else {
            rawQuery
        }

        val current = mutableState.value
        if (capped == current.searchQuery) {
            if (overLimit != current.isSearchLimitReached) {
                mutableState.value = current.copy(isSearchLimitReached = overLimit)
            }
            return
        }

        val normalized = capped.trim().ifEmpty { null }
        debounceJob?.cancel()
        debounceJob = null

        // Whitespace-only edits that do not alter the already-loaded active query need no reload.
        if (normalized == current.appliedQuery &&
            firstPageJob?.isActive != true &&
            current.error == null &&
            !current.isInitialLoading
        ) {
            mutableState.value = current.copy(
                searchQuery = capped,
                isSearchLimitReached = overLimit,
            )
            return
        }

        cancelInFlightRequests()
        val generation = ++queryGeneration

        mutableState.value = current.copy(
            searchQuery = capped,
            appliedQuery = normalized,
            isSearchLimitReached = overLimit,
            movies = emptyList(),
            page = 0,
            totalElements = 0L,
            totalPages = 0L,
            isInitialLoading = true,
            isRefreshing = false,
            isLoadingMore = false,
            error = null,
            appendError = null,
        )

        debounceJob = scope.launch {
            if (searchDebounceMs > 0L) {
                delay(searchDebounceMs)
            }
            if (generation != queryGeneration) return@launch
            launchFirstPageRequest(query = normalized, generation = generation)
        }
    }

    fun submitSearch() {
        val pendingDebounce = debounceJob
        if (pendingDebounce?.isActive == true) {
            pendingDebounce.cancel()
            debounceJob = null
            launchFirstPageRequest(
                query = mutableState.value.appliedQuery,
                generation = queryGeneration,
            )
        }
    }

    fun clearSearch() {
        val current = mutableState.value
        if (current.searchQuery.isEmpty() &&
            current.appliedQuery == null &&
            !current.isInitialLoading &&
            current.error == null
        ) {
            return
        }

        debounceJob?.cancel()
        debounceJob = null
        cancelInFlightRequests()
        val generation = ++queryGeneration

        mutableState.value = current.copy(
            searchQuery = "",
            appliedQuery = null,
            isSearchLimitReached = false,
            movies = emptyList(),
            page = 0,
            totalElements = 0L,
            totalPages = 0L,
            isInitialLoading = true,
            isRefreshing = false,
            isLoadingMore = false,
            error = null,
            appendError = null,
        )
        launchFirstPageRequest(query = null, generation = generation)
    }

    fun refresh() {
        if (debounceJob?.isActive == true) {
            submitSearch()
            return
        }
        val current = mutableState.value
        if (current.isInitialLoading || current.isRefreshing) return
        reloadCurrentQuery(isRefresh = current.movies.isNotEmpty())
    }

    fun retry() {
        val current = mutableState.value
        val activeError = current.error ?: return
        if (!activeError.canRetry) return
        reloadCurrentQuery(isRefresh = current.movies.isNotEmpty())
    }

    fun loadNextPage() {
        requestNextPage(allowErrorRetry = false)
    }

    fun retryNextPage() {
        val appendError = mutableState.value.appendError ?: return
        if (!appendError.canRetry) return
        requestNextPage(allowErrorRetry = true)
    }

    private fun reloadCurrentQuery(isRefresh: Boolean) {
        if (firstPageJob?.isActive == true) return
        nextPageJob?.cancel()
        nextPageJob = null
        inFlightNextPage = null

        val current = mutableState.value
        val generation = ++queryGeneration
        mutableState.value = current.copy(
            isInitialLoading = !isRefresh,
            isRefreshing = isRefresh,
            isLoadingMore = false,
            error = null,
            appendError = null,
        )
        launchFirstPageRequest(query = current.appliedQuery, generation = generation)
    }

    private fun launchFirstPageRequest(query: String?, generation: Long) {
        firstPageJob = scope.launch {
            try {
                val pageResult = repository.movies(
                    page = 0,
                    size = pageSize,
                    search = query,
                    status = MovieStatus.ACTIVE,
                )
                if (generation != queryGeneration) return@launch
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
                if (generation != queryGeneration) return@launch
                mutableState.value = mutableState.value.copy(
                    isInitialLoading = false,
                    isRefreshing = false,
                    error = failure.toCatalogError(),
                )
            }
        }
    }

    private fun requestNextPage(allowErrorRetry: Boolean) {
        if (debounceJob?.isActive == true) return
        val current = mutableState.value
        if (current.isInitialLoading || current.isRefreshing || current.isLoadingMore) return
        if (!current.hasNextPage) return
        if (!allowErrorRetry && current.appendError != null) return

        val targetPage = current.page + 1
        if (inFlightNextPage == targetPage || nextPageJob?.isActive == true) return

        val generation = queryGeneration
        val activeQuery = current.appliedQuery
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
                    search = activeQuery,
                    status = MovieStatus.ACTIVE,
                )
                if (generation != queryGeneration) return@launch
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
                if (generation != queryGeneration) return@launch
                mutableState.value = mutableState.value.copy(
                    isLoadingMore = false,
                    appendError = failure.toCatalogError(),
                )
            } finally {
                if (generation == queryGeneration && inFlightNextPage == targetPage) {
                    inFlightNextPage = null
                }
            }
        }
    }

    private fun cancelInFlightRequests() {
        firstPageJob?.cancel()
        firstPageJob = null
        nextPageJob?.cancel()
        nextPageJob = null
        inFlightNextPage = null
    }

    companion object {
        const val DEFAULT_SEARCH_DEBOUNCE_MS = 350L

        fun factory(repository: MovieCatalogSource): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { HomeViewModel(repository) }
            }
    }
}
