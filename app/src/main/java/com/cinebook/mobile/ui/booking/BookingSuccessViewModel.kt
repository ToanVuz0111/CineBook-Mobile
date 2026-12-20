package com.cinebook.mobile.ui.booking

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cinebook.mobile.data.model.BookingDetailDto
import com.cinebook.mobile.data.remote.NetworkError
import com.cinebook.mobile.data.remote.NetworkFailure
import com.cinebook.mobile.data.repository.BookingDataSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface SuccessDetailState {
    data object Loading : SuccessDetailState
    data class Content(val detail: BookingDetailDto) : SuccessDetailState
    data class Failed(val message: String) : SuccessDetailState
}

data class BookingSuccessUiState(
    val bookingId: Int,
    val detail: SuccessDetailState = SuccessDetailState.Loading,
)

/**
 * The Success headline must reflect the server-observed state instead of assuming confirmation:
 * loading, denied/missing detail, cancelled and confirmed bookings each read differently.
 */
internal fun successHeadline(detail: SuccessDetailState): String = when (detail) {
    SuccessDetailState.Loading -> "Loading your booking"
    is SuccessDetailState.Failed -> "Booking unavailable"
    is SuccessDetailState.Content -> when (detail.detail.booking.status) {
        "CONFIRMED" -> "Booking confirmed"
        "CANCELLED" -> "Booking cancelled"
        else -> "Booking status"
    }
}

/**
 * Reads the server's own booking detail for the just-confirmed booking so ticket prices and the
 * total shown on Success are the server's final values, never a client-side recomputation.
 */
class BookingSuccessViewModel(
    savedStateHandle: SavedStateHandle,
    private val repository: BookingDataSource,
) : ViewModel() {
    val bookingId = requireNotNull(savedStateHandle.get<Int>(BOOKING_ID)) {
        "Booking success route must provide bookingId"
    }.also { require(it > 0) { "bookingId must be positive" } }

    private val mutableState = MutableStateFlow(BookingSuccessUiState(bookingId))
    val state = mutableState.asStateFlow()

    init {
        viewModelScope.launch { load() }
    }

    /** A detail read is repeatable, so an explicit retry is safe and never replays a write. */
    fun retry() = viewModelScope.launch { load() }

    private suspend fun load() {
        mutableState.value = mutableState.value.copy(detail = SuccessDetailState.Loading)
        try {
            val detail = repository.detail(bookingId)
            mutableState.value = mutableState.value.copy(detail = SuccessDetailState.Content(detail))
        } catch (failure: NetworkFailure) {
            mutableState.value = mutableState.value.copy(
                detail = SuccessDetailState.Failed(failure.error.toSuccessMessage())
            )
        }
    }

    private fun NetworkError.toSuccessMessage(): String = when (this) {
        is NetworkError.Http -> when (body?.code) {
            "ACCESS_DENIED", "BOOKING_NOT_FOUND" ->
                "This booking is not available for your account. Check My Tickets for your own bookings."
            "AUTHENTICATION_REQUIRED" -> "Your session has ended. Sign in again to view this booking."
            "VALIDATION_ERROR" -> "CineBook could not read this booking. Try again."
            else -> when (status) {
                403 -> "This booking is not available for your account."
                404 -> "This booking no longer exists."
                503 -> "CineBook is temporarily unavailable. Try again shortly."
                else -> "CineBook could not load this booking (HTTP $status)."
            }
        }
        NetworkError.Connection -> "Could not reach CineBook."
        NetworkError.Timeout -> "CineBook took too long to respond."
        NetworkError.Unconfigured -> "The server address is missing."
        NetworkError.InvalidResponse -> "CineBook returned an unexpected response for this booking."
    }

    private companion object {
        const val BOOKING_ID = "bookingId"
    }
}
