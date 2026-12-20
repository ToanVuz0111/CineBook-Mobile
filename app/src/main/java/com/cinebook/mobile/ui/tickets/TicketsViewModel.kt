package com.cinebook.mobile.ui.tickets

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cinebook.mobile.data.model.BookingSummaryDto
import com.cinebook.mobile.data.remote.NetworkError
import com.cinebook.mobile.data.remote.NetworkFailure
import com.cinebook.mobile.data.repository.BookingDataSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface TicketsLoadState {
    data object Loading : TicketsLoadState
    data object Content : TicketsLoadState
    data class Empty(val search: String?) : TicketsLoadState
    data class Failed(val message: String) : TicketsLoadState
}

data class TicketsUiState(
    val query: String = "",
    val status: TicketsLoadState = TicketsLoadState.Loading,
    val items: List<BookingSummaryDto> = emptyList(),
    val page: Int = 0,
    val totalPages: Long = 0,
    val totalElements: Long = 0,
    val loadingMore: Boolean = false,
    val refreshing: Boolean = false,
) {
    val canLoadMore: Boolean
        get() = status is TicketsLoadState.Content && page + 1L < totalPages
}

/**
 * Owns the signed-in Customer's paged booking history. The server decides ordering (newest first)
 * and ownership; this class only pages, searches and discards stale responses. A newer request
 * cancels the previous read so pagination flags never stay stuck on an abandoned attempt.
 */
class TicketsViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val repository: BookingDataSource,
) : ViewModel() {
    private var activeLoad: Job? = null
    private var requestSeq = 0
    private var submittedSearch: String? = savedStateHandle.get<String>(SAVED_QUERY)
        ?.take(MAX_QUERY_LENGTH)?.trim().takeIf { it?.isNotEmpty() == true }

    private val mutableState = MutableStateFlow(
        TicketsUiState(query = submittedSearch.orEmpty())
    )
    val state = mutableState.asStateFlow()

    init {
        reload()
    }

    /** Edits the draft query only; no request is sent until the Customer submits the search. */
    fun setQuery(value: String) {
        val trimmed = if (value.length > MAX_QUERY_LENGTH) value.take(MAX_QUERY_LENGTH) else value
        mutableState.value = mutableState.value.copy(query = trimmed)
    }

    /** A submitted query resets paging to page 0 and supersedes any earlier in-flight read. */
    fun submitSearch() {
        val raw = mutableState.value.query
        submittedSearch = raw.trim().takeIf { it.isNotEmpty() }?.take(MAX_QUERY_LENGTH)
        savedStateHandle[SAVED_QUERY] = raw.take(MAX_QUERY_LENGTH)
        reload()
    }

    /** Loads the next server page and appends it; duplicate taps are ignored while one load runs. */
    fun loadMore() {
        val current = mutableState.value
        if (!current.canLoadMore || current.loadingMore || current.refreshing) return
        val nextPage = current.page + 1
        val search = submittedSearch
        val seq = beginRequest()
        viewModelScope.launch {
            try {
                mutableState.value = mutableState.value.copy(loadingMore = true, refreshing = false)
                val page = repository.history(nextPage, PAGE_SIZE, search)
                applyIfLatest(seq) {
                    copy(
                        loadingMore = false,
                        refreshing = false,
                        // Server pages can shift while new bookings arrive; keep one row per bookingId.
                        items = (items + page.items).distinctBy { it.bookingId },
                        page = page.page,
                        totalPages = page.totalPages,
                        totalElements = page.totalElements,
                    )
                }
            } catch (failure: NetworkFailure) {
                applyIfLatest(seq) {
                    copy(
                        loadingMore = false,
                        refreshing = false,
                        status = TicketsLoadState.Failed(failure.error.toHistoryMessage()),
                    )
                }
            }
        }.also { activeLoad = it }
    }

    /** Refresh/retry of a read is safe and always returns to page 0 of the current search. */
    fun refresh() = reload(keepContent = mutableState.value.status is TicketsLoadState.Content)

    private fun reload(keepContent: Boolean = false) {
        val search = submittedSearch
        val seq = beginRequest()
        viewModelScope.launch {
            try {
                mutableState.value = mutableState.value.copy(loadingMore = false, refreshing = keepContent)
                if (!keepContent) {
                    mutableState.value = mutableState.value.copy(status = TicketsLoadState.Loading)
                }
                val page = repository.history(0, PAGE_SIZE, search)
                applyIfLatest(seq) {
                    copy(
                        refreshing = false,
                        status = if (page.items.isEmpty()) {
                            TicketsLoadState.Empty(search)
                        } else {
                            TicketsLoadState.Content
                        },
                        items = page.items,
                        page = page.page,
                        totalPages = page.totalPages,
                        totalElements = page.totalElements,
                    )
                }
            } catch (failure: NetworkFailure) {
                applyIfLatest(seq) {
                    copy(
                        refreshing = false,
                        status = TicketsLoadState.Failed(failure.error.toHistoryMessage()),
                    )
                }
            }
        }.also { activeLoad = it }
    }

    /** Cancels an abandoned older read, records the newest intent and returns its sequence. */
    private fun beginRequest(): Int {
        activeLoad?.cancel()
        return ++requestSeq
    }

    /**
     * Responses are applied only while they still represent the newest request. A slower earlier
     * search or page read is discarded instead of overwriting newer results.
     */
    private inline fun applyIfLatest(seq: Int, transform: TicketsUiState.() -> TicketsUiState) {
        if (seq == requestSeq) {
            mutableState.value = mutableState.value.transform()
        }
    }

    private fun NetworkError.toHistoryMessage(): String = when (this) {
        is NetworkError.Http -> when (body?.code) {
            "AUTHENTICATION_REQUIRED" -> "Your session has ended. Sign in again to see your bookings."
            "VALIDATION_ERROR" -> "CineBook could not run that search. Adjust the title and try again."
            else -> when (status) {
                403 -> "Your session could not read this history. Sign in again."
                503 -> "CineBook is temporarily unavailable. Try again shortly."
                else -> "CineBook could not load your bookings (HTTP $status)."
            }
        }
        NetworkError.Connection -> "Could not reach CineBook."
        NetworkError.Timeout -> "CineBook took too long to respond."
        NetworkError.Unconfigured -> "The server address is missing."
        NetworkError.InvalidResponse -> "CineBook returned an unexpected booking list."
    }

    private companion object {
        const val SAVED_QUERY = "ticketsSearchQuery"
        const val MAX_QUERY_LENGTH = 200
        const val PAGE_SIZE = 20
    }
}
