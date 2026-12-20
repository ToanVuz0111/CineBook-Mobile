package com.cinebook.mobile.ui.tickets

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.cinebook.mobile.ui.booking.bookingStatusText
import com.cinebook.mobile.ui.booking.cinemaMoney
import com.cinebook.mobile.ui.booking.formatCinemaDateTime
import com.cinebook.mobile.ui.components.CineBookFormField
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
