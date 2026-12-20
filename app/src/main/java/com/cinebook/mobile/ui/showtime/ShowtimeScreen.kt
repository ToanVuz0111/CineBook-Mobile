package com.cinebook.mobile.ui.showtime

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cinebook.mobile.data.local.ThemeMode
import com.cinebook.mobile.data.model.MovieDto
import com.cinebook.mobile.data.model.MovieStatus
import com.cinebook.mobile.data.model.ShowtimeDto
import com.cinebook.mobile.data.model.ShowtimeStatus
import com.cinebook.mobile.data.model.formatCinemaDate
import com.cinebook.mobile.data.model.formatCinemaDateTime
import com.cinebook.mobile.data.model.formatCinemaTime
import com.cinebook.mobile.data.model.formatVnd
import com.cinebook.mobile.data.repository.CatalogError
import com.cinebook.mobile.data.repository.MovieCatalogSource
import com.cinebook.mobile.data.repository.ShowtimeScheduleSource
import com.cinebook.mobile.ui.components.EmptyContent
import com.cinebook.mobile.ui.components.ErrorContent
import com.cinebook.mobile.ui.components.LoadingContent
import com.cinebook.mobile.ui.components.PrimaryButton
import com.cinebook.mobile.ui.home.formatDurationMinutes
import com.cinebook.mobile.ui.theme.CineBookTheme
import com.cinebook.mobile.ui.theme.CinemaSpacing
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val ChipDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("EEE dd/MM", Locale.ENGLISH)

internal fun formatDateChipLabel(date: LocalDate, firstDate: LocalDate?): String =
    when (date) {
        firstDate -> "Today · ${date.format(DateTimeFormatter.ofPattern("dd/MM", Locale.ROOT))}"
        firstDate?.plusDays(1) -> "Tomorrow · ${date.format(DateTimeFormatter.ofPattern("dd/MM", Locale.ROOT))}"
        else -> date.format(ChipDateFormatter)
    }

@Composable
fun ShowtimeRoute(
    movieId: Int,
    movieRepository: MovieCatalogSource,
    showtimeRepository: ShowtimeScheduleSource,
    onSelectShowtime: (Int) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel = viewModel<ShowtimeViewModel>(
        key = "showtimes-$movieId",
        factory = ShowtimeViewModel.factory(
            movieId = movieId,
            movieRepository = movieRepository,
            showtimeRepository = showtimeRepository,
        ),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    ShowtimeScreen(
        state = state,
        onSelectDate = viewModel::selectDate,
        onSelectShowtime = { showtimeId ->
            if (viewModel.validateSelection(showtimeId)) {
                onSelectShowtime(showtimeId)
            }
        },
        onRetry = viewModel::retry,
        onRefresh = viewModel::refresh,
        onBack = onBack,
        modifier = modifier,
    )
}

@Composable
fun ShowtimeScreen(
    state: ShowtimeUiState,
    onSelectDate: (LocalDate) -> Unit,
    onSelectShowtime: (Int) -> Unit,
    onRetry: () -> Unit,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state.isMovieUnavailable && state.showtimes.isEmpty()) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(CinemaSpacing.screen),
            verticalArrangement = Arrangement.spacedBy(CinemaSpacing.group),
        ) {
            val detailMessage = when {
                state.movie != null && state.movie.status != MovieStatus.ACTIVE ->
                    "${state.movie.title} is currently inactive and has no bookable showtimes."
                state.error != null -> state.error.message
                else -> "This movie is unavailable."
            }
            EmptyContent(
                title = "Showtimes unavailable",
                detail = detailMessage,
            )
            OutlinedButton(
                onClick = onBack,
                modifier = Modifier.heightIn(min = CinemaSpacing.touch),
            ) {
                Text("Back")
            }
        }
        return
    }

    val firstDate = state.availableDates.firstOrNull()

    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = CinemaSpacing.screen,
                    top = CinemaSpacing.group,
                    end = CinemaSpacing.screen,
                    bottom = CinemaSpacing.small,
                ),
            verticalArrangement = Arrangement.spacedBy(CinemaSpacing.small),
        ) {
            Text(
                text = state.movie?.title ?: "Loading movie…",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            val subtitle = buildList {
                state.movie?.let { add(formatDurationMinutes(it.durationMinutes)) }
                add("Cinema date ${formatCinemaDate(state.selectedDate)} (ICT)")
            }.joinToString(" · ")
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (state.availableDates.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = CinemaSpacing.screen),
                horizontalArrangement = Arrangement.spacedBy(CinemaSpacing.small),
                modifier = Modifier.fillMaxWidth(),
            ) {
                items(
                    items = state.availableDates,
                    key = { it.toString() },
                ) { date ->
                    FilterChip(
                        selected = date == state.selectedDate,
                        onClick = { onSelectDate(date) },
                        label = { Text(formatDateChipLabel(date, firstDate)) },
                        modifier = Modifier.heightIn(min = CinemaSpacing.touch),
                    )
                }
            }
        }

        state.selectionNotice?.let { notice ->
            Text(
                text = notice,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(
                    horizontal = CinemaSpacing.screen,
                    vertical = CinemaSpacing.small,
                ),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            when {
                state.isLoading && state.showtimes.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(CinemaSpacing.screen),
                    ) {
                        LoadingContent("Loading showtimes…")
                    }
                }

                state.error != null && state.showtimes.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(CinemaSpacing.screen),
                        verticalArrangement = Arrangement.spacedBy(CinemaSpacing.group),
                    ) {
                        if (state.error.canRetry) {
                            ErrorContent(
                                message = state.error.message,
                                onRetry = onRetry,
                            )
                        } else {
                            Text(
                                text = state.error.message,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                        TextButton(
                            onClick = onBack,
                            modifier = Modifier.heightIn(min = CinemaSpacing.touch),
                        ) {
                            Text("Back")
                        }
                    }
                }

                state.isEmptyForDate -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(CinemaSpacing.screen),
                        verticalArrangement = Arrangement.spacedBy(CinemaSpacing.group),
                    ) {
                        val formattedDate = formatCinemaDate(state.selectedDate)
                        if (state.startedOnDateCount > 0) {
                            EmptyContent(
                                title = "No upcoming showtimes",
                                detail = "Earlier screenings on $formattedDate have already started. Select another date above.",
                            )
                        } else {
                            EmptyContent(
                                title = "No showtimes scheduled",
                                detail = "No screenings are scheduled on $formattedDate. Select another date above.",
                            )
                        }
                        TextButton(
                            onClick = onRefresh,
                            modifier = Modifier.heightIn(min = CinemaSpacing.touch),
                        ) {
                            Text("Refresh")
                        }
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = CinemaSpacing.screen,
                            top = CinemaSpacing.group,
                            end = CinemaSpacing.screen,
                            bottom = CinemaSpacing.screen,
                        ),
                        verticalArrangement = Arrangement.spacedBy(CinemaSpacing.group),
                    ) {
                        item(key = "schedule-header") {
                            Column(verticalArrangement = Arrangement.spacedBy(CinemaSpacing.small)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${state.showtimes.size} upcoming ${if (state.showtimes.size == 1) "screening" else "screenings"}",
                                        style = MaterialTheme.typography.titleLarge,
                                    )
                                    TextButton(
                                        onClick = onRefresh,
                                        enabled = !state.isRefreshing,
                                        modifier = Modifier.heightIn(min = CinemaSpacing.touch),
                                    ) {
                                        Text("Refresh")
                                    }
                                }
                                if (state.isRefreshing) {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                                if (state.error != null) {
                                    if (state.error.canRetry) {
                                        ErrorContent(
                                            message = state.error.message,
                                            onRetry = onRetry,
                                        )
                                    } else {
                                        Text(
                                            text = state.error.message,
                                            color = MaterialTheme.colorScheme.error,
                                            style = MaterialTheme.typography.bodyLarge,
                                        )
                                    }
                                }
                            }
                        }

                        items(
                            items = state.showtimes,
                            key = { it.showtimeId },
                        ) { showtime ->
                            ShowtimeCard(
                                showtime = showtime,
                                onSelect = { onSelectShowtime(showtime.showtimeId) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ShowtimeCard(
    showtime: ShowtimeDto,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val startClock = formatCinemaTime(showtime.startTime) ?: showtime.startTime
    val endClock = formatCinemaTime(showtime.endTime) ?: showtime.endTime
    val startDateTime = formatCinemaDateTime(showtime.startTime) ?: showtime.startTime
    val endDateTime = formatCinemaDateTime(showtime.endTime) ?: showtime.endTime

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(CinemaSpacing.group),
            verticalArrangement = Arrangement.spacedBy(CinemaSpacing.group),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "$startClock – $endClock",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Text(
                        text = "Room ${showtime.roomId}",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(
                            horizontal = CinemaSpacing.group,
                            vertical = CinemaSpacing.small,
                        ),
                    )
                }
            }

            Text(
                text = "Start $startDateTime · End $endDateTime",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PriceColumn(
                    seatTier = "Standard",
                    priceVnd = showtime.standardPrice,
                )
                PriceColumn(
                    seatTier = "VIP",
                    priceVnd = showtime.vipPrice,
                    alignEnd = true,
                )
            }

            PrimaryButton(
                label = "Select Showtime",
                onClick = onSelect,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun PriceColumn(
    seatTier: String,
    priceVnd: Long,
    alignEnd: Boolean = false,
) {
    Column(
        horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(CinemaSpacing.small),
    ) {
        Text(
            text = seatTier,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = formatVnd(priceVnd),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun ShowtimeScreenDarkPreview() {
    val today = LocalDate.of(2026, 12, 20)
    CineBookTheme(mode = ThemeMode.Dark) {
        Surface {
            ShowtimeScreen(
                state = ShowtimeUiState(
                    movieId = 2,
                    movie = MovieDto(
                        movieId = 2,
                        title = "Inception",
                        durationMinutes = 148,
                        releaseDate = "2010-07-16",
                        genres = listOf("Action", "Science Fiction"),
                        status = MovieStatus.ACTIVE,
                    ),
                    availableDates = listOf(today, today.plusDays(1), today.plusDays(2)),
                    selectedDate = today,
                    showtimes = listOf(
                        ShowtimeDto(
                            showtimeId = 12,
                            movieId = 2,
                            roomId = 1,
                            startTime = "2026-12-20T17:00:00+07:00",
                            endTime = "2026-12-20T19:28:00+07:00",
                            standardPrice = 75_000L,
                            vipPrice = 110_000L,
                            status = ShowtimeStatus.SCHEDULED,
                        ),
                        ShowtimeDto(
                            showtimeId = 14,
                            movieId = 2,
                            roomId = 2,
                            startTime = "2026-12-20T20:15:00+07:00",
                            endTime = "2026-12-20T22:43:00+07:00",
                            standardPrice = 85_000L,
                            vipPrice = 125_000L,
                            status = ShowtimeStatus.SCHEDULED,
                        ),
                    ),
                    isLoading = false,
                ),
                onSelectDate = {},
                onSelectShowtime = {},
                onRetry = {},
                onRefresh = {},
                onBack = {},
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun ShowtimeScreenEmptyLightPreview() {
    val today = LocalDate.of(2026, 12, 20)
    CineBookTheme(mode = ThemeMode.Light) {
        Surface {
            ShowtimeScreen(
                state = ShowtimeUiState(
                    movieId = 2,
                    movie = MovieDto(
                        movieId = 2,
                        title = "Inception",
                        durationMinutes = 148,
                        releaseDate = "2010-07-16",
                        genres = listOf("Action", "Science Fiction"),
                        status = MovieStatus.ACTIVE,
                    ),
                    availableDates = listOf(today, today.plusDays(1)),
                    selectedDate = today.plusDays(1),
                    showtimes = emptyList(),
                    isLoading = false,
                ),
                onSelectDate = {},
                onSelectShowtime = {},
                onRetry = {},
                onRefresh = {},
                onBack = {},
            )
        }
    }
}
