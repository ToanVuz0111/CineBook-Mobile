package com.cinebook.mobile.ui.movie

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import com.cinebook.mobile.data.repository.CatalogError
import com.cinebook.mobile.data.repository.MovieCatalogSource
import com.cinebook.mobile.ui.components.EmptyContent
import com.cinebook.mobile.ui.components.ErrorContent
import com.cinebook.mobile.ui.components.LoadingContent
import com.cinebook.mobile.ui.components.PrimaryButton
import com.cinebook.mobile.ui.home.MoviePoster
import com.cinebook.mobile.ui.home.formatDurationMinutes
import com.cinebook.mobile.ui.home.formatMovieReleaseDate
import com.cinebook.mobile.ui.theme.CineBookTheme
import com.cinebook.mobile.ui.theme.CinemaSpacing

@Composable
fun MovieDetailRoute(
    movieId: Int,
    repository: MovieCatalogSource,
    onShowtimes: (Int) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel = viewModel<MovieDetailViewModel>(
        key = "movie-$movieId",
        factory = MovieDetailViewModel.factory(movieId = movieId, repository = repository),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    MovieDetailScreen(
        state = state,
        onShowtimes = { targetMovieId ->
            if (viewModel.validateShowtimeNavigation()) {
                onShowtimes(targetMovieId)
            }
        },
        onBack = onBack,
        onRetry = viewModel::retry,
        onRefresh = viewModel::refresh,
        modifier = modifier,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MovieDetailScreen(
    state: MovieDetailUiState,
    onShowtimes: (Int) -> Unit,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onRefresh: () -> Unit = {},
) {
    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(CinemaSpacing.screen),
            verticalArrangement = Arrangement.spacedBy(CinemaSpacing.group),
        ) {
        when {
            state.isLoading && state.movie == null -> {
                LoadingContent("Loading movie details…")
            }

            state.error != null && state.movie == null -> {
                if (state.isNotFound) {
                    EmptyContent(
                        title = "Movie unavailable",
                        detail = state.error.message,
                    )
                    OutlinedButton(
                        onClick = onBack,
                        modifier = Modifier.heightIn(min = CinemaSpacing.touch),
                    ) {
                        Text("Back to movies")
                    }
                } else {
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
                        Text("Back to movies")
                    }
                }
            }

            state.movie != null -> {
                val movie = state.movie
                val formattedReleaseDate = formatMovieReleaseDate(movie.releaseDate)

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

                val bgColor = MaterialTheme.colorScheme.background
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.large),
                ) {
                    MoviePoster(
                        movieId = movie.movieId,
                        title = movie.title,
                        modifier = Modifier
                            .matchParentSize()
                            .blur(20.dp),
                    )
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        bgColor.copy(alpha = 0.45f),
                                        bgColor.copy(alpha = 0.85f),
                                        bgColor,
                                    ),
                                ),
                            ),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(CinemaSpacing.group),
                        horizontalArrangement = Arrangement.spacedBy(CinemaSpacing.group),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MoviePoster(
                            movieId = movie.movieId,
                            title = movie.title,
                            modifier = Modifier
                                .width(108.dp)
                                .height(162.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(CinemaSpacing.small),
                        ) {
                            MovieStatusBadge(status = movie.status)
                            Text(
                                text = movie.title,
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                        }
                    }
                }

                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(CinemaSpacing.group),
                        verticalArrangement = Arrangement.spacedBy(CinemaSpacing.group),
                    ) {
                        DetailRow(
                            label = "Duration",
                            value = formatDurationMinutes(movie.durationMinutes),
                        )

                        if (formattedReleaseDate != null) {
                            HorizontalDivider()
                            DetailRow(
                                label = "Release date",
                                value = formattedReleaseDate,
                            )
                        }

                        HorizontalDivider()

                        Column(verticalArrangement = Arrangement.spacedBy(CinemaSpacing.small)) {
                            Text(
                                text = "Genres",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (movie.genres.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(CinemaSpacing.small),
                                    verticalArrangement = Arrangement.spacedBy(CinemaSpacing.small),
                                ) {
                                    movie.genres.forEach { genre ->
                                        GenreChip(name = genre)
                                    }
                                }
                            } else {
                                Text(
                                    text = "Not specified",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        HorizontalDivider()

                        DetailRow(
                            label = "Status",
                            value = movie.status,
                        )
                    }
                }

                when {
                    movie.status != MovieStatus.ACTIVE -> {
                        Text(
                            text = "This movie is currently inactive and unavailable for booking.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    state.error != null -> {
                        Text(
                            text = "Refresh movie details before selecting a showtime.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                TextButton(
                    onClick = onRefresh,
                    enabled = !state.isRefreshing,
                    modifier = Modifier.heightIn(min = CinemaSpacing.touch),
                ) {
                    Text("Refresh details")
                }
            }
        }
        }

        val loadedMovie = state.movie
        if (loadedMovie != null) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 3.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider()
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = CinemaSpacing.screen, vertical = CinemaSpacing.group),
                    ) {
                        PrimaryButton(
                            label = "Select Showtime",
                            onClick = {
                                if (state.canSelectShowtime) {
                                    onShowtimes(loadedMovie.movieId)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = state.canSelectShowtime,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MovieStatusBadge(
    status: String,
    modifier: Modifier = Modifier,
) {
    val isActive = status == MovieStatus.ACTIVE
    val containerColor = if (isActive) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = if (isActive) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }

    Surface(
        shape = MaterialTheme.shapes.small,
        color = containerColor,
        contentColor = contentColor,
        modifier = modifier,
    ) {
        Text(
            text = if (isActive) "Now Showing · ACTIVE" else "Archived · $status",
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(
                horizontal = CinemaSpacing.group,
                vertical = CinemaSpacing.small,
            ),
        )
    }
}

@Composable
private fun GenreChip(
    name: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier,
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(
                horizontal = CinemaSpacing.group,
                vertical = CinemaSpacing.small,
            ),
        )
    }
}

@Composable
private fun DetailRow(
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun MovieDetailActiveDarkPreview() {
    CineBookTheme(mode = ThemeMode.Dark) {
        Surface {
            MovieDetailScreen(
                state = MovieDetailUiState(
                    movieId = 1,
                    movie = MovieDto(
                        movieId = 1,
                        title = "Interstellar",
                        durationMinutes = 169,
                        releaseDate = "2014-11-07",
                        genres = listOf("Adventure", "Science Fiction"),
                        status = MovieStatus.ACTIVE,
                    ),
                    isLoading = false,
                ),
                onShowtimes = {},
                onBack = {},
                onRetry = {},
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun MovieDetailNullDateLightPreview() {
    CineBookTheme(mode = ThemeMode.Light) {
        Surface {
            MovieDetailScreen(
                state = MovieDetailUiState(
                    movieId = 9,
                    movie = MovieDto(
                        movieId = 9,
                        title = "Upcoming Premiere",
                        durationMinutes = 115,
                        releaseDate = null,
                        genres = listOf("Drama"),
                        status = MovieStatus.INACTIVE,
                    ),
                    isLoading = false,
                ),
                onShowtimes = {},
                onBack = {},
                onRetry = {},
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun MovieDetailNotFoundDarkPreview() {
    CineBookTheme(mode = ThemeMode.Dark) {
        Surface {
            MovieDetailScreen(
                state = MovieDetailUiState(
                    movieId = 999,
                    movie = null,
                    isLoading = false,
                    error = CatalogError.NotFound(
                        message = "This movie is no longer available.",
                        code = "MOVIE_NOT_FOUND",
                    ),
                ),
                onShowtimes = {},
                onBack = {},
                onRetry = {},
            )
        }
    }
}
