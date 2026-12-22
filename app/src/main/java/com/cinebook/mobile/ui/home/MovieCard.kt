package com.cinebook.mobile.ui.home

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import com.cinebook.mobile.data.local.ThemeMode
import com.cinebook.mobile.data.model.MovieDto
import com.cinebook.mobile.data.model.MovieStatus
import com.cinebook.mobile.ui.theme.CineBookTheme
import com.cinebook.mobile.ui.theme.CinemaSpacing
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

private val ReleaseDateDisplayFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")

fun formatDurationMinutes(durationMinutes: Int): String = "$durationMinutes min"

fun formatMovieReleaseDate(releaseDate: String?): String? {
    val trimmed = releaseDate?.trim()?.ifEmpty { null } ?: return null
    return try {
        LocalDate.parse(trimmed).format(ReleaseDateDisplayFormatter)
    } catch (_: DateTimeParseException) {
        trimmed
    }
}

internal fun posterInitials(title: String): String {
    val words = title.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return when {
        words.isEmpty() -> "CB"
        words.size == 1 -> words[0].take(2).uppercase()
        else -> "${words[0].first()}${words[1].first()}".uppercase()
    }
}

@Composable
fun MovieCard(
    movie: MovieDto,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val releaseText = formatMovieReleaseDate(movie.releaseDate)?.let { "Released $it" }
    val scheduleMeta = listOfNotNull(
        formatDurationMinutes(movie.durationMinutes),
        releaseText,
    ).joinToString(" · ")

    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = CinemaSpacing.touch),
    ) {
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
                    .width(72.dp)
                    .height(108.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(CinemaSpacing.small),
            ) {
                Text(
                    text = movie.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (movie.genres.isNotEmpty()) {
                    Text(
                        text = movie.genres.joinToString(" · "),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = scheduleMeta,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@DrawableRes
internal fun resolveMoviePosterRes(context: Context, movieId: Int): Int? {
    val resId = context.resources.getIdentifier(
        "poster_$movieId",
        "drawable",
        context.packageName,
    )
    return resId.takeIf { it != 0 }
}

@Composable
fun MoviePoster(
    movieId: Int,
    title: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val posterRes = remember(context, movieId) {
        resolveMoviePosterRes(context = context, movieId = movieId)
    }

    if (posterRes != null) {
        SubcomposeAsyncImage(
            model = posterRes,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            loading = {
                MoviePosterPlaceholder(
                    movieId = movieId,
                    title = title,
                    modifier = modifier,
                )
            },
            error = {
                MoviePosterPlaceholder(
                    movieId = movieId,
                    title = title,
                    modifier = modifier,
                )
            },
            modifier = modifier
                .clip(MaterialTheme.shapes.small)
                .clearAndSetSemantics { },
        )
    } else {
        MoviePosterPlaceholder(
            movieId = movieId,
            title = title,
            modifier = modifier,
        )
    }
}

@Composable
private fun MoviePosterPlaceholder(
    movieId: Int,
    title: String,
    modifier: Modifier = Modifier,
) {
    val usePrimaryAccent = movieId.mod(2) == 0
    val containerColor = if (usePrimaryAccent) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = if (usePrimaryAccent) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }

    Surface(
        shape = MaterialTheme.shapes.small,
        color = containerColor,
        contentColor = contentColor,
        modifier = modifier.clearAndSetSemantics { },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(CinemaSpacing.small),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = posterInitials(title),
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = "FILM",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun MovieCardDarkPreview() {
    CineBookTheme(mode = ThemeMode.Dark) {
        Surface {
            Column(
                modifier = Modifier.padding(CinemaSpacing.group),
                verticalArrangement = Arrangement.spacedBy(CinemaSpacing.group),
            ) {
                MovieCard(
                    movie = MovieDto(
                        movieId = 2,
                        title = "Inception",
                        durationMinutes = 148,
                        releaseDate = "2010-07-16",
                        genres = listOf("Action", "Science Fiction"),
                        status = MovieStatus.ACTIVE,
                    ),
                    onClick = {},
                )
                MovieCard(
                    movie = MovieDto(
                        movieId = 9,
                        title = "Mystery Screening",
                        durationMinutes = 112,
                        releaseDate = null,
                        genres = emptyList(),
                        status = MovieStatus.ACTIVE,
                    ),
                    onClick = {},
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun MovieCardLightPreview() {
    CineBookTheme(mode = ThemeMode.Light) {
        Surface {
            Box(modifier = Modifier.padding(CinemaSpacing.group)) {
                MovieCard(
                    movie = MovieDto(
                        movieId = 1,
                        title = "Interstellar",
                        durationMinutes = 169,
                        releaseDate = "2014-11-07",
                        genres = listOf("Adventure", "Science Fiction"),
                        status = MovieStatus.ACTIVE,
                    ),
                    onClick = {},
                )
            }
        }
    }
}
