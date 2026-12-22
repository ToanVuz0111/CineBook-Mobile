package com.cinebook.mobile.ui.booking

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.cinebook.mobile.data.model.PaymentOutcome
import com.cinebook.mobile.data.model.SeatDto
import com.cinebook.mobile.ui.components.EmptyContent
import com.cinebook.mobile.ui.components.ErrorContent
import com.cinebook.mobile.ui.components.LoadingContent
import com.cinebook.mobile.ui.components.PrimaryButton
import com.cinebook.mobile.ui.theme.CinemaSpacing

@Composable
fun SeatSelectionScreen(
    state: BookingUiState,
    onSeatToggled: (Int) -> Unit,
    onRefresh: () -> Unit,
    onContinue: () -> Unit,
) {
    val editable = state.submission is BookingSubmissionState.Ready ||
        state.submission is BookingSubmissionState.Rejected
    Column(
        modifier = Modifier.fillMaxSize().padding(CinemaSpacing.screen),
        verticalArrangement = Arrangement.spacedBy(CinemaSpacing.group),
    ) {
        Text("Select seats", style = MaterialTheme.typography.headlineMedium)
        Text("Showtime #${state.showtimeId}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        state.selectionMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        when (val inventory = state.inventory) {
            InventoryState.Loading -> LoadingContent("Loading seats…")
            InventoryState.Empty -> EmptyContent("No seats", "This showtime has no seat inventory.")
            is InventoryState.Failed -> ErrorContent(inventory.message, onRefresh)
            is InventoryState.Content -> {
                if (inventory.inventory.seats.none { it.available }) {
                    Text("No seats are currently available.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 132.dp),
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(CinemaSpacing.small),
                    horizontalArrangement = Arrangement.spacedBy(CinemaSpacing.small),
                ) {
                    items(inventory.inventory.seats, key = SeatDto::seatId) { seat ->
                        FilterChip(
                            selected = seat.seatId in state.selectedSeatIds,
                            enabled = seat.available && editable,
                            colors = FilterChipDefaults.filterChipColors(
                                disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                            onClick = { onSeatToggled(seat.seatId) },
                            label = {
                                Column {
                                    Text(seat.seatCode)
                                    Text(seat.seatType)
                                    Text(cinemaMoney(seat.price))
                                    Text(when {
                                        !seat.available -> "Unavailable"
                                        seat.seatId in state.selectedSeatIds -> "Selected"
                                        else -> "Available"
                                    })
                                }
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = CinemaSpacing.touch),
                        )
                    }
                }
                Text("Estimated total · ${cinemaMoney(state.estimatedTotal)}")
                PrimaryButton(
                    label = "Continue",
                    onClick = onContinue,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = editable && state.selectedSeatIds.isNotEmpty(),
                )
            }
        }
    }
}

@Composable
fun CheckoutScreen(
    state: BookingUiState,
    onPaymentOutcomeChanged: (PaymentOutcome) -> Unit,
    onConfirmBooking: () -> Unit,
    onCheckBookingStatus: () -> Unit,
    onBackToSeats: () -> Unit,
    onBookingConfirmed: (Int) -> Unit,
) {
    val inventory = (state.inventory as? InventoryState.Content)?.inventory
    val selectedSeats = inventory?.seats.orEmpty().filter { it.seatId in state.selectedSeatIds }
    val submission = state.submission

    LaunchedEffect(submission) {
        when (submission) {
            is BookingSubmissionState.Confirmed -> onBookingConfirmed(submission.booking.bookingId)
            is BookingSubmissionState.ConfirmedById -> onBookingConfirmed(submission.bookingId)
            else -> Unit
        }
    }

    Column(
        modifier = Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(CinemaSpacing.screen),
        verticalArrangement = Arrangement.spacedBy(CinemaSpacing.group),
    ) {
        Text("Checkout", style = MaterialTheme.typography.headlineMedium)
        Text("Showtime #${state.showtimeId}")
        if (selectedSeats.isEmpty()) {
            EmptyContent("No seats selected", "Return to seat selection and choose available seats.")
        } else {
            selectedSeats.forEach { seat ->
                Text("${seat.seatCode} · ${seat.seatType} · ${cinemaMoney(seat.price)}")
            }
            Text("${selectedSeats.size} ticket(s)")
            Text("Estimated total · ${cinemaMoney(state.estimatedTotal)}")
            Text("Simulated payment", style = MaterialTheme.typography.titleMedium)
            Column(Modifier.selectableGroup()) {
                PaymentOutcome.entries.forEach { outcome ->
                    val selected = state.paymentOutcome == outcome
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = CinemaSpacing.touch)
                            .selectable(selected, enabled = submission.isEditable(), role = Role.RadioButton,
                                onClick = { onPaymentOutcomeChanged(outcome) }),
                        horizontalArrangement = Arrangement.spacedBy(CinemaSpacing.group),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected, onClick = null, enabled = submission.isEditable())
                        Text(if (outcome == PaymentOutcome.SUCCESS) "Success" else "Failure")
                    }
                }
            }
        }
        when (submission) {
            BookingSubmissionState.Ready -> Unit
            BookingSubmissionState.Submitting -> LoadingContent("Checking recent bookings and submitting…")
            BookingSubmissionState.Reconciling -> LoadingContent("Checking booking history and seat availability…")
            is BookingSubmissionState.OutcomeUnknown -> {
                Text(submission.message, color = MaterialTheme.colorScheme.error)
                PrimaryButton(
                    label = "Check booking status",
                    onClick = onCheckBookingStatus,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            is BookingSubmissionState.Rejected ->
                Text(submission.message, color = MaterialTheme.colorScheme.error)
            is BookingSubmissionState.Confirmed ->
                Text(
                    "Booking #${submission.booking.bookingId} confirmed · ${cinemaMoney(submission.booking.totalAmount)}",
                    color = MaterialTheme.colorScheme.primary,
                )
            is BookingSubmissionState.ConfirmedById ->
                Text("Booking #${submission.bookingId} was confirmed.", color = MaterialTheme.colorScheme.primary)
        }
        if (submission.isEditable()) {
            PrimaryButton(
                label = "Confirm booking",
                onClick = onConfirmBooking,
                modifier = Modifier.fillMaxWidth(),
                enabled = selectedSeats.isNotEmpty() && selectedSeats.size == state.selectedSeatIds.size,
            )
        }
        TextButton(
            onClick = onBackToSeats,
            enabled = submission !is BookingSubmissionState.Submitting &&
                submission !is BookingSubmissionState.Reconciling &&
                submission !is BookingSubmissionState.OutcomeUnknown,
        ) {
            Text("Back to seats")
        }
    }
}

@Composable
fun BookingSuccessScreen(
    state: BookingSuccessUiState,
    onRetry: () -> Unit,
    onOpenTicketDetail: (Int) -> Unit,
    onOpenMyTickets: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(CinemaSpacing.screen),
        verticalArrangement = Arrangement.spacedBy(CinemaSpacing.group),
    ) {
        Text(successHeadline(state.detail), style = MaterialTheme.typography.headlineMedium)
        Text(
            "Booking #${state.bookingId}",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        when (val detail = state.detail) {
            SuccessDetailState.Loading -> LoadingContent("Loading your tickets…")
            is SuccessDetailState.Failed -> ErrorContent(detail.message, onRetry)
            is SuccessDetailState.Content -> {
                val booking = detail.detail.booking
                Text(booking.movieTitle, style = MaterialTheme.typography.titleMedium)
                Text("Showtime · ${formatCinemaDateTime(booking.startTime)}")
                Text("Status · ${bookingStatusText(booking.status)}")
                if (booking.status == "CANCELLED") {
                    Text(
                        "This booking was cancelled. Its tickets are no longer valid.",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                detail.detail.tickets.forEach { ticket ->
                    Text("${ticket.seatCode} · ${cinemaMoney(ticket.price)}")
                }
                Text(
                    "Total (server) · ${cinemaMoney(booking.totalAmount)}",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
        PrimaryButton(
            label = "View tickets",
            onClick = { onOpenTicketDetail(state.bookingId) },
            modifier = Modifier.fillMaxWidth(),
        )
        TextButton(onClick = onOpenMyTickets, modifier = Modifier.fillMaxWidth()) {
            Text("Go to My Tickets")
        }
    }
}

private fun BookingSubmissionState.isEditable(): Boolean =
    this is BookingSubmissionState.Ready || this is BookingSubmissionState.Rejected
