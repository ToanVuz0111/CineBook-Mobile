package com.cinebook.mobile.ui.tickets

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.cinebook.mobile.ui.booking.bookingStatusText
import com.cinebook.mobile.ui.booking.cinemaMoney
import com.cinebook.mobile.ui.booking.formatCinemaDateTime
import com.cinebook.mobile.ui.components.CineBookFormField
import com.cinebook.mobile.ui.components.ConfirmDialog
import com.cinebook.mobile.ui.components.EmptyContent
import com.cinebook.mobile.ui.components.ErrorContent
import com.cinebook.mobile.ui.components.LoadingContent
import com.cinebook.mobile.ui.components.PrimaryButton
import com.cinebook.mobile.ui.theme.CinemaSpacing

@Composable
fun MyTicketsScreen(
    state: TicketsUiState,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: () -> Unit,
    onLoadMore: () -> Unit,
    onRefresh: () -> Unit,
    onBookingSelected: (Int) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(CinemaSpacing.screen),
        verticalArrangement = Arrangement.spacedBy(CinemaSpacing.group),
    ) {
        Text("My Tickets", style = MaterialTheme.typography.headlineMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(CinemaSpacing.small)) {
            CineBookFormField(
                label = "Search by movie title",
                value = state.query,
                onChange = onQueryChange,
                modifier = Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(CinemaSpacing.small)) {
            PrimaryButton(label = "Search", onClick = onSubmitSearch, modifier = Modifier.weight(1f))
            TextButton(onClick = onRefresh, modifier = Modifier.heightIn(min = CinemaSpacing.touch)) {
                Text("Refresh")
            }
        }
        when (val status = state.status) {
            TicketsLoadState.Loading -> LoadingContent("Loading your bookings…")
            is TicketsLoadState.Empty -> EmptyContent(
                title = "No bookings",
                detail = if (status.search == null) {
                    "You have no bookings yet. Book a movie to see it here."
                } else {
                    "No bookings match the title \"${status.search}\"."
                },
            )
            is TicketsLoadState.Failed -> ErrorContent(status.message, onRefresh)
            TicketsLoadState.Content -> {
                if (state.refreshing) LoadingContent("Refreshing…")
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(CinemaSpacing.small),
                ) {
                    items(state.items, key = { it.bookingId }) { booking ->
                        Column(
                            modifier = Modifier.fillMaxWidth().heightIn(min = CinemaSpacing.touch),
                            verticalArrangement = Arrangement.spacedBy(CinemaSpacing.small),
                        ) {
                            Text(booking.movieTitle, style = MaterialTheme.typography.titleMedium)
                            Text("Booking #${booking.bookingId} · ${bookingStatusText(booking.status)}")
                            Text("Showtime · ${formatCinemaDateTime(booking.startTime)}")
                            Text(cinemaMoney(booking.totalAmount))
                            TextButton(onClick = { onBookingSelected(booking.bookingId) }) {
                                Text("View tickets")
                            }
                        }
                    }
                    item {
                        when {
                            state.loadingMore -> LoadingContent("Loading more bookings…")
                            state.canLoadMore -> PrimaryButton(
                                label = "Load more",
                                onClick = onLoadMore,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            else -> Text(
                                "Showing ${state.items.size} of ${state.totalElements} booking(s)",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TicketDetailScreen(
    state: TicketDetailUiState,
    onBack: () -> Unit,
    onRetryDetail: () -> Unit,
    onRequestCancel: () -> Unit,
    onDismissCancel: () -> Unit,
    onConfirmCancel: () -> Unit,
    onCheckCancelStatus: () -> Unit,
) {
    if (state.cancel is CancelState.AwaitingConfirmation) {
        ConfirmDialog(
            title = "Cancel this booking",
            message = "The server decides eligibility and the refund amount, and a cancellation cannot be undone. Continue?",
            confirmLabel = "Cancel booking",
            onConfirm = onConfirmCancel,
            onDismiss = onDismissCancel,
        )
    }
    Column(
        modifier = Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(CinemaSpacing.screen),
        verticalArrangement = Arrangement.spacedBy(CinemaSpacing.group),
    ) {
        Text("Ticket Detail", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Booking #${state.bookingId}",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        when (val detail = state.detail) {
            TicketDetailLoadState.Loading -> LoadingContent("Loading your booking…")
            is TicketDetailLoadState.Failed -> ErrorContent(detail.message, onRetryDetail)
            is TicketDetailLoadState.Content -> {
                val booking = detail.detail.booking
                Text(booking.movieTitle, style = MaterialTheme.typography.titleMedium)
                Text("Showtime · ${formatCinemaDateTime(booking.startTime)}")
                Text("Status · ${bookingStatusText(booking.status)}")
                Text("Tickets (${detail.detail.tickets.size})", style = MaterialTheme.typography.titleMedium)
                detail.detail.tickets.forEach { ticket ->
                    Text("#${ticket.ticketId} · ${ticket.seatCode} · ${cinemaMoney(ticket.price)}")
                }
                Text("Payments and refunds (${detail.detail.payments.size})", style = MaterialTheme.typography.titleMedium)
                detail.detail.payments.forEach { posting ->
                    Text(
                        "${postingText(posting.paymentType)} (${posting.paymentType}) · " +
                            "${postingStatusText(posting.paymentStatus)} (${posting.paymentStatus}) · " +
                            "${cinemaMoney(posting.amount)} · ${formatCinemaDateTime(posting.transactionUtc)}"
                    )
                }
            }
        }
        when (val cancel = state.cancel) {
            CancelState.Idle -> Unit
            CancelState.AwaitingConfirmation -> Unit
            CancelState.Submitting -> LoadingContent("Cancelling this booking…")
            is CancelState.OutcomeUnknown -> {
                Text(cancel.message, color = MaterialTheme.colorScheme.error)
                PrimaryButton(
                    label = "Check cancellation status",
                    onClick = onCheckCancelStatus,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            is CancelState.Rejected -> Text(cancel.message, color = MaterialTheme.colorScheme.error)
            CancelState.Cancelled -> Text(
                "Booking cancelled. A successful refund has not been confirmed.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            is CancelState.Refunded -> Text(
                "Refund confirmed · ${cinemaMoney(cancel.refund.refundAmount)} · ${cancel.refund.status}",
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (state.canRequestCancel) {
            PrimaryButton(
                label = "Cancel this booking",
                onClick = onRequestCancel,
                modifier = Modifier.fillMaxWidth(),
            )
        } else if (state.bookingStatus == "CONFIRMED") {
            Text(
                "Cancellation is available until 30 minutes before the showtime starts.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onBack, enabled = state.canNavigateBack,
            modifier = Modifier.fillMaxWidth().heightIn(min = CinemaSpacing.touch)) {
            Text("Back")
        }
    }
}

private fun postingText(type: String): String = when (type) {
    "PAYMENT" -> "Payment"
    "REFUND" -> "Refund"
    else -> type
}

private fun postingStatusText(status: String): String = when (status) {
    "SUCCESS" -> "Successful"
    "FAILED" -> "Failed"
    else -> status
}
