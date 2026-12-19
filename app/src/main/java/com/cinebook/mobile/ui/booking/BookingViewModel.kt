package com.cinebook.mobile.ui.booking

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cinebook.mobile.data.model.BookingConfirmationDto
import com.cinebook.mobile.data.model.BookingRequestDto
import com.cinebook.mobile.data.model.PaymentOutcome
import com.cinebook.mobile.data.model.SeatDto
import com.cinebook.mobile.data.model.SeatInventoryDto
import com.cinebook.mobile.data.remote.NetworkError
import com.cinebook.mobile.data.remote.NetworkFailure
import com.cinebook.mobile.data.repository.BookingDataSource
import com.cinebook.mobile.navigation.BookingFlow
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface InventoryState {
    data object Loading : InventoryState
    data class Content(val inventory: SeatInventoryDto) : InventoryState
    data object Empty : InventoryState
    data class Failed(val message: String) : InventoryState
}

sealed interface BookingSubmissionState {
    data object Ready : BookingSubmissionState
    data object Submitting : BookingSubmissionState
    data object Reconciling : BookingSubmissionState
    data class OutcomeUnknown(val message: String) : BookingSubmissionState
    data class Rejected(val message: String) : BookingSubmissionState
    data class Confirmed(val booking: BookingConfirmationDto) : BookingSubmissionState
    data class ConfirmedById(val bookingId: Int) : BookingSubmissionState
}

data class BookingUiState(
    val showtimeId: Int,
    val inventory: InventoryState = InventoryState.Loading,
    val selectedSeatIds: Set<Int> = emptySet(),
    val estimatedTotal: Long = 0,
    val paymentOutcome: PaymentOutcome = PaymentOutcome.SUCCESS,
    val submission: BookingSubmissionState = BookingSubmissionState.Ready,
    val selectionMessage: String? = null,
)

class BookingViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val repository: BookingDataSource,
) : ViewModel() {
    private val showtimeId = requireNotNull(savedStateHandle.get<Int>(SHOWTIME_ID)) {
        "Booking graph must provide showtimeId"
    }.also { require(it > 0) { "showtimeId must be positive" } }
    private val restoredBookingId = savedStateHandle.get<Int>(CONFIRMED_BOOKING_ID)?.takeIf { it > 0 }
    private val restoredPaymentOutcome = savedStateHandle.get<String>(PAYMENT_OUTCOME)
        ?.let { saved -> PaymentOutcome.entries.firstOrNull { it.name == saved } }
        ?: PaymentOutcome.SUCCESS
    private val submitMutex = Mutex()
    private val mutableState = MutableStateFlow(
        BookingUiState(
            showtimeId = showtimeId,
            paymentOutcome = restoredPaymentOutcome,
            selectedSeatIds = (savedStateHandle.get<IntArray>(BookingFlow.selectedSeatIds) ?: intArrayOf())
                .filter { it > 0 }.toSet(),
            submission = when {
                savedStateHandle.get<Boolean>(UNRESOLVED_BOOKING) == true ->
                    BookingSubmissionState.OutcomeUnknown(
                        "The booking result was interrupted. Check its status before trying again."
                    )
                restoredBookingId != null ->
                    BookingSubmissionState.ConfirmedById(restoredBookingId)
                else -> BookingSubmissionState.Ready
            },
        )
    )
    val state = mutableState.asStateFlow()

    init {
        refreshInventory()
    }

    fun refreshInventory() = viewModelScope.launch {
        loadInventory()
    }

    fun toggleSeat(seatId: Int) {
        val current = mutableState.value
        if (!current.canEditDraft()) return
        val inventory = (current.inventory as? InventoryState.Content)?.inventory ?: return
        val seat = inventory.seats.firstOrNull { it.seatId == seatId && it.available } ?: return
        val selected = current.selectedSeatIds.toMutableSet()
        if (!selected.add(seat.seatId)) selected.remove(seat.seatId)
        persistSelection(selected)
        mutableState.value = current.copy(
            selectedSeatIds = selected,
            estimatedTotal = estimate(inventory.seats, selected),
            selectionMessage = null,
        )
    }

    fun setPaymentOutcome(outcome: PaymentOutcome) {
        val current = mutableState.value
        if (current.canEditDraft()) {
            savedStateHandle[PAYMENT_OUTCOME] = outcome.name
            mutableState.value = current.copy(paymentOutcome = outcome)
        }
    }

    fun submitBooking() = viewModelScope.launch {
        if (!mutableState.value.canEditDraft()) return@launch
        submitMutex.withLock {
            val current = mutableState.value
            if (!current.canEditDraft()) return@withLock
            val inventory = (current.inventory as? InventoryState.Content)?.inventory ?: return@withLock
            val selectedSeats = inventory.seats.filter { it.seatId in current.selectedSeatIds && it.available }
            if (selectedSeats.isEmpty() || selectedSeats.size != current.selectedSeatIds.size) {
                mutableState.value = current.copy(
                    submission = BookingSubmissionState.Rejected("Refresh seats and choose available seats before confirming.")
                )
                loadInventory()
                return@withLock
            }

            val seatIds = selectedSeats.map { it.seatId }.sorted()
            val seatCodes = selectedSeats.map { it.seatCode }.sorted()
            mutableState.value = current.copy(submission = BookingSubmissionState.Submitting)

            val snapshotStartedAt = Instant.now()
            val preSubmissionBookingIds = try {
                captureRecentBookingIds(snapshotStartedAt)
            } catch (failure: NetworkFailure) {
                mutableState.value = mutableState.value.copy(
                    submission = BookingSubmissionState.Rejected(
                        "${failure.error.toUserMessage()} No booking was sent because recent bookings could not be checked."
                    )
                )
                return@withLock
            } catch (failure: DateTimeParseException) {
                mutableState.value = mutableState.value.copy(
                    submission = BookingSubmissionState.Rejected(
                        "Booking history returned an invalid timestamp. No booking was sent; try again later."
                    )
                )
                return@withLock
            }

            savedStateHandle[BookingFlow.selectedSeatIds] = seatIds.toIntArray()
            savedStateHandle[PENDING_SEAT_CODES] = seatCodes.toTypedArray()
            savedStateHandle[ATTEMPT_STARTED_AT] = System.currentTimeMillis()
            savedStateHandle[PRE_SUBMISSION_BOOKING_IDS] = preSubmissionBookingIds
            savedStateHandle[PRE_SUBMISSION_SNAPSHOT_CAPTURED] = true
            savedStateHandle[UNRESOLVED_BOOKING] = true

            try {
                val booking = repository.create(
                    BookingRequestDto(showtimeId, seatIds, current.paymentOutcome)
                )
                persistConfirmation(booking)
                mutableState.value = mutableState.value.copy(
                    submission = BookingSubmissionState.Confirmed(booking),
                    selectionMessage = null,
                )
            } catch (failure: NetworkFailure) {
                val message = failure.error.toUserMessage()
                if (failure.error.isDefinitiveBookingRejection()) {
                    clearPendingSubmission()
                    mutableState.value = mutableState.value.copy(
                        submission = BookingSubmissionState.Rejected(message)
                    )
                    if (failure.error.code() in INVENTORY_REFRESH_ERRORS) loadInventory()
                } else {
                    mutableState.value = mutableState.value.copy(
                        submission = BookingSubmissionState.OutcomeUnknown(
                            "$message Check booking history and seat availability before deciding what to do next."
                        )
                    )
                }
            }
        }
    }

    fun reconcileUnknownOutcome() = viewModelScope.launch {
        submitMutex.withLock {
            if (mutableState.value.submission !is BookingSubmissionState.OutcomeUnknown) return@withLock
            mutableState.value = mutableState.value.copy(submission = BookingSubmissionState.Reconciling)

            try {
                val pendingCodes = savedStateHandle.get<Array<String>>(PENDING_SEAT_CODES)
                    ?.toSet().orEmpty()
                val startedAtMillis = savedStateHandle.get<Long>(ATTEMPT_STARTED_AT)
                val preSubmissionBookingIds =
                    savedStateHandle.get<IntArray>(PRE_SUBMISSION_BOOKING_IDS)?.toSet()
                if (pendingCodes.isEmpty() || startedAtMillis == null ||
                    savedStateHandle.get<Boolean>(PRE_SUBMISSION_SNAPSHOT_CAPTURED) != true ||
                    preSubmissionBookingIds == null
                ) {
                    remainUnknown("The saved booking details are incomplete. Do not submit another booking.")
                    return@withLock
                }

                val attemptStartedAt = Instant.ofEpochMilli(startedAtMillis)
                val candidateDetails = mutableListOf<com.cinebook.mobile.data.model.BookingDetailDto>()
                var page = 0
                var totalPages: Long
                do {
                    val history = repository.history(page, HISTORY_PAGE_SIZE)
                    totalPages = history.totalPages
                    history.items
                        .asSequence()
                        .filter { it.showtimeId == showtimeId }
                        .filter { it.bookingId !in preSubmissionBookingIds }
                        .filter { parseInstant(it.bookedUtc) >= attemptStartedAt.minus(CLOCK_SKEW_TOLERANCE) }
                        .forEach { candidate ->
                            if (candidate.status != CONFIRMED_STATUS) return@forEach
                            val detail = repository.detail(candidate.bookingId)
                            val ticketCodes = detail.tickets.map { it.seatCode }.sorted()
                            if (detail.booking.bookingId == candidate.bookingId &&
                                detail.booking.showtimeId == showtimeId &&
                                detail.booking.status == CONFIRMED_STATUS &&
                                ticketCodes.size == pendingCodes.size &&
                                ticketCodes.toSet() == pendingCodes
                            ) {
                                candidateDetails += detail
                            }
                        }
                    page++
                    if (page.toLong() >= totalPages) break
                } while (true)

                if (candidateDetails.size == 1) {
                    val detail = candidateDetails.single()
                    val booking = BookingConfirmationDto(
                        bookingId = detail.booking.bookingId,
                        showtimeId = detail.booking.showtimeId,
                        status = detail.booking.status,
                        totalAmount = detail.booking.totalAmount,
                        tickets = detail.tickets,
                    )
                    persistConfirmation(booking)
                    mutableState.value = mutableState.value.copy(
                        submission = BookingSubmissionState.Confirmed(booking),
                        selectionMessage = "The booking was found in your history.",
                    )
                    return@withLock
                }
                if (candidateDetails.size > 1) {
                    remainUnknown("More than one matching booking was found. Do not submit again; review booking history.")
                    return@withLock
                }

                val inventory = repository.inventory(showtimeId)
                applyInventory(inventory, revalidateSelection = false)
                val availableCodes = inventory.seats.filter { it.available }.map { it.seatCode }.toSet()
                if (pendingCodes.all { it in availableCodes }) {
                    remainUnknown(
                        "No new confirmed booking was found and the seats are currently available, but that does not prove the request has finished. Keep this booking unresolved and check again later; do not submit another booking."
                    )
                } else {
                    remainUnknown(
                        "No new confirmed booking was found and one or more seats are unavailable. Keep this booking unresolved and check again later; do not resubmit."
                    )
                }
            } catch (failure: NetworkFailure) {
                remainUnknown(
                    "${failure.error.toUserMessage()} The booking outcome is still unknown; retry this read-only check later."
                )
            } catch (failure: DateTimeParseException) {
                remainUnknown("Booking history returned an invalid timestamp. The outcome remains unknown.")
            }
        }
    }

    private suspend fun captureRecentBookingIds(before: Instant): IntArray {
        val cutoff = before.minus(CLOCK_SKEW_TOLERANCE)
        val ids = mutableSetOf<Int>()
        var page = 0
        do {
            val history = repository.history(page, HISTORY_PAGE_SIZE)
            var olderEntryFound = false
            history.items.forEach { booking ->
                val bookedAt = parseInstant(booking.bookedUtc)
                if (bookedAt.isBefore(cutoff)) {
                    olderEntryFound = true
                } else if (booking.showtimeId == showtimeId) {
                    ids += booking.bookingId
                }
            }
            page++
            if (olderEntryFound || page.toLong() >= history.totalPages) break
        } while (true)
        return ids.sorted().toIntArray()
    }

    private suspend fun loadInventory() {
        mutableState.value = mutableState.value.copy(inventory = InventoryState.Loading)
        try {
            val inventory = repository.inventory(showtimeId)
            applyInventory(inventory, revalidateSelection = mutableState.value.submission !is BookingSubmissionState.OutcomeUnknown)
        } catch (failure: NetworkFailure) {
            mutableState.value = mutableState.value.copy(
                inventory = InventoryState.Failed(failure.error.toUserMessage())
            )
        }
    }

    private fun applyInventory(inventory: SeatInventoryDto, revalidateSelection: Boolean) {
        val current = mutableState.value
        val availableIds = inventory.seats.filter { it.available }.map { it.seatId }.toSet()
        val selected = if (revalidateSelection) current.selectedSeatIds.intersect(availableIds)
            else current.selectedSeatIds
        val changed = selected != current.selectedSeatIds
        persistSelection(selected)
        mutableState.value = current.copy(
            inventory = if (inventory.seats.isEmpty()) InventoryState.Empty else InventoryState.Content(inventory),
            selectedSeatIds = selected,
            estimatedTotal = estimate(inventory.seats, selected),
            selectionMessage = if (changed) "Unavailable seats were removed from your selection." else current.selectionMessage,
        )
    }

    private fun persistConfirmation(booking: BookingConfirmationDto) {
        savedStateHandle[CONFIRMED_BOOKING_ID] = booking.bookingId
        savedStateHandle[UNRESOLVED_BOOKING] = false
        savedStateHandle.remove<Array<String>>(PENDING_SEAT_CODES)
        savedStateHandle.remove<Long>(ATTEMPT_STARTED_AT)
        savedStateHandle.remove<IntArray>(PRE_SUBMISSION_BOOKING_IDS)
        savedStateHandle.remove<Boolean>(PRE_SUBMISSION_SNAPSHOT_CAPTURED)
    }

    private fun clearPendingSubmission() {
        savedStateHandle[UNRESOLVED_BOOKING] = false
        savedStateHandle.remove<Array<String>>(PENDING_SEAT_CODES)
        savedStateHandle.remove<Long>(ATTEMPT_STARTED_AT)
        savedStateHandle.remove<IntArray>(PRE_SUBMISSION_BOOKING_IDS)
        savedStateHandle.remove<Boolean>(PRE_SUBMISSION_SNAPSHOT_CAPTURED)
    }

    private fun persistSelection(selected: Set<Int>) {
        savedStateHandle[BookingFlow.selectedSeatIds] = selected.sorted().toIntArray()
    }

    private fun remainUnknown(message: String) {
        mutableState.value = mutableState.value.copy(
            submission = BookingSubmissionState.OutcomeUnknown(message)
        )
    }

    private fun BookingUiState.canEditDraft(): Boolean =
        submission is BookingSubmissionState.Ready || submission is BookingSubmissionState.Rejected

    private fun estimate(seats: List<SeatDto>, selected: Set<Int>): Long =
        seats.filter { it.seatId in selected }.sumOf { it.price }

    private fun NetworkError.code(): String? = (this as? NetworkError.Http)?.body?.code

    private fun NetworkError.isDefinitiveBookingRejection(): Boolean = when (this) {
        is NetworkError.Http -> status in 400..499 && status !in AMBIGUOUS_CLIENT_STATUSES
        NetworkError.Unconfigured -> true
        NetworkError.Connection, NetworkError.Timeout, NetworkError.InvalidResponse -> false
    }

    private fun NetworkError.toUserMessage(): String = when (this) {
        is NetworkError.Http -> when (body?.code) {
            "PAYMENT_FAILED" -> "The simulated payment was declined. No booking was confirmed."
            "SEAT_UNAVAILABLE" -> "A selected seat is no longer available. Refresh seats and choose again."
            "INVALID_SEAT_SELECTION" -> "The seat selection is no longer valid. Refresh seats and choose again."
            "SHOWTIME_STARTED" -> "This showtime has already started."
            "SHOWTIME_CANCELLED" -> "This showtime has been cancelled."
            "SHOWTIME_NOT_FOUND" -> "This showtime is no longer available."
            "AUTHENTICATION_REQUIRED" -> "Your session has ended. Sign in again."
            else -> when (status) {
                403 -> "The server denied this request."
                503 -> "CineBook is temporarily unavailable."
                else -> "CineBook could not complete the request (HTTP $status)."
            }
        }
        NetworkError.Connection -> "Could not reach CineBook."
        NetworkError.Timeout -> "CineBook took too long to respond."
        NetworkError.Unconfigured -> "The server address is missing."
        NetworkError.InvalidResponse -> "CineBook returned an unexpected response."
    }

    private fun parseInstant(value: String): Instant = try {
        Instant.parse(value)
    } catch (_: DateTimeParseException) {
        OffsetDateTime.parse(value).toInstant()
    }

    private companion object {
        const val SHOWTIME_ID = "showtimeId"
        const val UNRESOLVED_BOOKING = "bookingSubmissionUnresolved"
        const val PENDING_SEAT_CODES = "pendingBookingSeatCodes"
        const val ATTEMPT_STARTED_AT = "pendingBookingAttemptStartedAt"
        const val CONFIRMED_BOOKING_ID = "confirmedBookingId"
        const val PAYMENT_OUTCOME = "bookingPaymentOutcome"
        const val PRE_SUBMISSION_BOOKING_IDS = "preSubmissionBookingIds"
        const val PRE_SUBMISSION_SNAPSHOT_CAPTURED = "preSubmissionSnapshotCaptured"
        const val CONFIRMED_STATUS = "CONFIRMED"
        const val HISTORY_PAGE_SIZE = 100
        val CLOCK_SKEW_TOLERANCE: Duration = Duration.ofMinutes(5)
        val AMBIGUOUS_CLIENT_STATUSES = setOf(408, 425, 429, 499)
        val INVENTORY_REFRESH_ERRORS = setOf(
            "PAYMENT_FAILED",
            "SEAT_UNAVAILABLE",
            "INVALID_SEAT_SELECTION",
            "SHOWTIME_STARTED",
            "SHOWTIME_CANCELLED",
        )
    }
}
