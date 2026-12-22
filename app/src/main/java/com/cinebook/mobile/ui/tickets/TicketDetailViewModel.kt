package com.cinebook.mobile.ui.tickets

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cinebook.mobile.data.model.BookingDetailDto
import com.cinebook.mobile.data.model.RefundDto
import com.cinebook.mobile.data.remote.NetworkError
import com.cinebook.mobile.data.remote.NetworkFailure
import com.cinebook.mobile.data.repository.BookingDataSource
import com.cinebook.mobile.ui.booking.parseServerInstant
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface TicketDetailLoadState {
    data object Loading : TicketDetailLoadState
    data class Content(val detail: BookingDetailDto) : TicketDetailLoadState
    data class Failed(val message: String) : TicketDetailLoadState
}

sealed interface CancelState {
    data object Idle : CancelState
    data object AwaitingConfirmation : CancelState
    data object Submitting : CancelState
    data class OutcomeUnknown(val message: String) : CancelState
    data class Rejected(val message: String) : CancelState
    data object Cancelled : CancelState
    data class Refunded(val refund: RefundDto) : CancelState
}

data class TicketDetailUiState(
    val bookingId: Int,
    val detail: TicketDetailLoadState = TicketDetailLoadState.Loading,
    val cancel: CancelState = CancelState.Idle,
    val cancelWindowOpen: Boolean = false,
) {
    val canNavigateBack: Boolean
        get() = cancel !is CancelState.Submitting && cancel !is CancelState.OutcomeUnknown

    val bookingStatus: String?
        get() = (detail as? TicketDetailLoadState.Content)?.detail?.booking?.status

    val canRequestCancel: Boolean
        get() = bookingStatus == "CONFIRMED" && cancelWindowOpen &&
            (cancel is CancelState.Idle || cancel is CancelState.Rejected)
}

/**
 * Reads the owned booking detail and, when the Customer deliberately confirms it, performs exactly
 * one cancellation write. The server decides ownership, the 30-minute cutoff, status and the refund
 * amount; this class never computes a refund or replays a lost cancellation request.
 */
class TicketDetailViewModel(
    savedStateHandle: SavedStateHandle,
    private val repository: BookingDataSource,
    private val clock: () -> Instant = { Instant.now() },
) : ViewModel() {
    val bookingId = requireNotNull(savedStateHandle.get<Int>(BOOKING_ID)) {
        "Ticket detail route must provide bookingId"
    }.also { require(it > 0) { "bookingId must be positive" } }
    private val handle = savedStateHandle

    private val mutableState = MutableStateFlow(
        TicketDetailUiState(
            bookingId = bookingId,
            cancel = restoredCancelState(savedStateHandle),
        )
    )
    val state = mutableState.asStateFlow()

    init {
        viewModelScope.launch { load() }
    }

    fun retryDetail() = viewModelScope.launch { load() }

    fun promptCancel() {
        val current = mutableState.value
        if (current.bookingStatus != "CONFIRMED" ||
            (current.cancel !is CancelState.Idle && current.cancel !is CancelState.Rejected)
        ) {
            return
        }
        val detail = (current.detail as? TicketDetailLoadState.Content)?.detail ?: return
        val windowOpen = isCancellationWindowOpen(detail)
        mutableState.value = current.copy(
            cancelWindowOpen = windowOpen,
            cancel = if (windowOpen) {
                CancelState.AwaitingConfirmation
            } else {
                CancelState.Rejected("The cancellation window has closed.")
            },
        )
    }

    fun dismissCancel() {
        if (mutableState.value.cancel is CancelState.AwaitingConfirmation) {
            mutableState.value = mutableState.value.copy(cancel = CancelState.Idle)
        }
    }

    /** Sends at most one POST per confirmed intent; a lost response stays unresolved. */
    fun confirmCancel() = viewModelScope.launch {
        if (mutableState.value.cancel !is CancelState.AwaitingConfirmation) return@launch
        val current = mutableState.value
        val detail = (current.detail as? TicketDetailLoadState.Content)?.detail
        if (detail == null || !isCancellationWindowOpen(detail)) {
            mutableState.value = current.copy(
                cancel = CancelState.Rejected("The cancellation window has closed."),
                cancelWindowOpen = false,
            )
            return@launch
        }
        mutableState.value = mutableState.value.copy(cancel = CancelState.Submitting)
        handle[CANCEL_UNRESOLVED] = true
        handle[CANCEL_CONFIRMED] = false
        handle[REFUND_AMOUNT] = null
        handle[REFUND_STATUS] = null
        try {
            val refund = repository.cancel(bookingId)
            persistRefund(refund)
            mutableState.value = mutableState.value.copy(cancel = CancelState.Refunded(refund))
            load()
        } catch (failure: NetworkFailure) {
            val message = failure.error.toCancelMessage()
            if (failure.error.isDefinitiveCancelRejection()) {
                handle[CANCEL_UNRESOLVED] = false
                if (failure.error.isAccessDenied()) {
                    mutableState.value = mutableState.value.copy(
                        detail = TicketDetailLoadState.Failed(failure.error.toDetailMessage()),
                        cancel = CancelState.Rejected(message),
                        cancelWindowOpen = false,
                    )
                } else {
                    mutableState.value = mutableState.value.copy(cancel = CancelState.Rejected(message))
                }
                if (!failure.error.isAccessDenied() && (failure.error.code() in DETAIL_REFRESH_CODES ||
                    (failure.error as? NetworkError.Http)?.status == 404
                )) {
                    load()
                }
            } else {
                mutableState.value = mutableState.value.copy(
                    cancel = CancelState.OutcomeUnknown(
                        "$message The cancellation outcome is unknown; check this booking's status before deciding what to do next."
                    )
                )
            }
        }
    }

    /** Read-only reconciliation for a lost cancellation response; never repeats the write. */
    fun reconcileUnknownCancel() = viewModelScope.launch {
        if (mutableState.value.cancel !is CancelState.OutcomeUnknown) return@launch
        try {
            val detail = repository.detail(bookingId)
            applyDetail(detail)
            if (detail.booking.status == "CANCELLED") {
                val successfulRefund = detail.successfulRefund()
                if (successfulRefund != null) {
                    val refund = RefundDto(bookingId, "CANCELLED", successfulRefund.amount)
                    persistRefund(refund)
                    mutableState.value = mutableState.value.copy(cancel = CancelState.Refunded(refund))
                } else {
                    persistCancellationWithoutRefund()
                    mutableState.value = mutableState.value.copy(cancel = CancelState.Cancelled)
                }
            } else {
                mutableState.value = mutableState.value.copy(
                    cancel = CancelState.OutcomeUnknown(
                        "The booking is still shown as confirmed. That does not prove the cancellation request finished; keep it unresolved and check again later."
                    )
                )
            }
        } catch (failure: NetworkFailure) {
            val current = mutableState.value
            mutableState.value = current.copy(
                detail = if (failure.error.isAccessDenied()) {
                    TicketDetailLoadState.Failed(failure.error.toDetailMessage())
                } else {
                    current.detail
                },
                cancelWindowOpen = if (failure.error.isAccessDenied()) false else current.cancelWindowOpen,
                cancel = CancelState.OutcomeUnknown(
                    "${failure.error.toCancelMessage()} The cancellation outcome is still unknown; retry this read-only check later."
                ),
            )
        }
    }

    private suspend fun load() {
        mutableState.value = mutableState.value.copy(detail = TicketDetailLoadState.Loading)
        try {
            applyDetail(repository.detail(bookingId))
        } catch (failure: NetworkFailure) {
            mutableState.value = mutableState.value.copy(
                detail = TicketDetailLoadState.Failed(failure.error.toDetailMessage())
            )
        }
    }

    private fun applyDetail(detail: BookingDetailDto) {
        val current = mutableState.value
        val successfulRefund = if (
            current.cancel is CancelState.Cancelled && detail.booking.status == "CANCELLED"
        ) {
            detail.successfulRefund()
        } else {
            null
        }
        val refund = successfulRefund?.let {
            RefundDto(bookingId, "CANCELLED", it.amount)
        }
        if (refund != null) persistRefund(refund)
        mutableState.value = current.copy(
            detail = TicketDetailLoadState.Content(detail),
            cancelWindowOpen = isCancellationWindowOpen(detail),
            cancel = refund?.let { CancelState.Refunded(it) } ?: current.cancel,
        )
    }

    private fun BookingDetailDto.successfulRefund() = payments.firstOrNull {
        it.paymentType == "REFUND" && it.paymentStatus == SUCCESS_STATUS
    }

    private fun isCancellationWindowOpen(detail: BookingDetailDto): Boolean {
        val startAt = try {
            parseServerInstant(detail.booking.startTime)
        } catch (_: RuntimeException) {
            null
        }
        return detail.booking.status == "CONFIRMED" &&
            startAt != null && Duration.between(clock(), startAt) >= CANCELLATION_CUTOFF
    }

    private fun restoredCancelState(handle: SavedStateHandle): CancelState {
        val refundAmount = handle.get<Long>(REFUND_AMOUNT)?.takeIf { it >= 0 }
        val refundStatus = handle.get<String>(REFUND_STATUS)
        return when {
            handle.get<Boolean>(CANCEL_UNRESOLVED) == true -> CancelState.OutcomeUnknown(
                "The cancellation result was interrupted. Check its status before trying again."
            )
            refundAmount != null && refundStatus != null ->
                CancelState.Refunded(RefundDto(bookingId, refundStatus, refundAmount))
            handle.get<Boolean>(CANCEL_CONFIRMED) == true -> CancelState.Cancelled
            else -> CancelState.Idle
        }
    }

    private fun persistRefund(refund: RefundDto) {
        handle[CANCEL_UNRESOLVED] = false
        handle[CANCEL_CONFIRMED] = true
        handle[REFUND_AMOUNT] = refund.refundAmount
        handle[REFUND_STATUS] = refund.status
    }

    private fun persistCancellationWithoutRefund() {
        handle[CANCEL_UNRESOLVED] = false
        handle[CANCEL_CONFIRMED] = true
        handle.remove<Long>(REFUND_AMOUNT)
        handle.remove<String>(REFUND_STATUS)
    }

    private fun NetworkError.code(): String? = (this as? NetworkError.Http)?.body?.code

    private fun NetworkError.isAccessDenied(): Boolean =
        code() == "ACCESS_DENIED" || (this as? NetworkError.Http)?.status == 403

    private fun NetworkError.isDefinitiveCancelRejection(): Boolean = when (this) {
        is NetworkError.Http -> status in 400..499 && status !in AMBIGUOUS_CLIENT_STATUSES
        NetworkError.Unconfigured -> true
        NetworkError.Connection, NetworkError.Timeout, NetworkError.InvalidResponse -> false
    }

    private fun NetworkError.toCancelMessage(): String = when (this) {
        is NetworkError.Http -> when (body?.code) {
            "BOOKING_ALREADY_CANCELLED" -> "This booking is already cancelled."
            "CANCELLATION_DEADLINE_PASSED" -> "The cancellation deadline for this showtime has passed."
            "ACCESS_DENIED" -> "This booking is not available for your account."
            "BOOKING_NOT_FOUND" -> "This booking no longer exists."
            "AUTHENTICATION_REQUIRED" -> "Your session has ended. Sign in again."
            else -> when (status) {
                403 -> "This booking is not available for your account."
                404 -> "This booking no longer exists."
                503 -> "CineBook is temporarily unavailable."
                else -> "CineBook could not cancel this booking (HTTP $status)."
            }
        }
        NetworkError.Connection -> "Could not reach CineBook."
        NetworkError.Timeout -> "CineBook took too long to respond."
        NetworkError.Unconfigured -> "The server address is missing."
        NetworkError.InvalidResponse -> "CineBook returned an unexpected response."
    }

    private fun NetworkError.toDetailMessage(): String = when (this) {
        is NetworkError.Http -> when (body?.code) {
            "ACCESS_DENIED", "BOOKING_NOT_FOUND" ->
                "This booking is not available for your account. Return to My Tickets."
            "AUTHENTICATION_REQUIRED" -> "Your session has ended. Sign in again to view this booking."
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
        const val CANCEL_UNRESOLVED = "cancelUnresolved"
        const val CANCEL_CONFIRMED = "cancelConfirmed"
        const val REFUND_AMOUNT = "cancelRefundAmount"
        const val REFUND_STATUS = "cancelRefundStatus"
        const val SUCCESS_STATUS = "SUCCESS"
        val CANCELLATION_CUTOFF: Duration = Duration.ofMinutes(30)
        val AMBIGUOUS_CLIENT_STATUSES = setOf(408, 425, 429, 499)
        val DETAIL_REFRESH_CODES = setOf("BOOKING_ALREADY_CANCELLED", "CANCELLATION_DEADLINE_PASSED")
    }
}
