package com.cinebook.mobile.ui.home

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cinebook.mobile.data.local.ThemeMode
import com.cinebook.mobile.data.model.MovieDto
import com.cinebook.mobile.data.model.MovieStatus
import com.cinebook.mobile.data.repository.CatalogError
import com.cinebook.mobile.data.repository.MovieCatalogSource
import com.cinebook.mobile.data.repository.MovieRepository
import com.cinebook.mobile.ui.components.EmptyContent
import com.cinebook.mobile.ui.components.ErrorContent
import com.cinebook.mobile.ui.components.LoadingContent
import com.cinebook.mobile.ui.theme.CineBookTheme
import com.cinebook.mobile.ui.theme.CinemaSpacing

private const val PAGINATION_PREFETCH_THRESHOLD = 3

@Composable
fun HomeRoute(
    repository: MovieCatalogSource,
    onMovieSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel = viewModel<HomeViewModel>(
        factory = HomeViewModel.factory(repository),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    HomeScreen(
        state = state,
        onMovieSelected = onMovieSelected,
        onSearchQueryChange = viewModel::onSearchQueryChange,
        onClearSearch = viewModel::clearSearch,
        onSubmitSearch = viewModel::submitSearch,
        onRetry = viewModel::retry,
        onRefresh = viewModel::refresh,
        onLoadNextPage = viewModel::loadNextPage,
        onRetryNextPage = viewModel::retryNextPage,
        modifier = modifier,
    )
}

@Composable
fun HomeScreen(
    state: HomeUiState,
    onMovieSelected: (Int) -> Unit,
    onRetry: () -> Unit,
    onRefresh: () -> Unit,
    onLoadNextPage: () -> Unit,
    onRetryNextPage: () -> Unit,
    modifier: Modifier = Modifier,
    onSearchQueryChange: (String) -> Unit = {},
    onClearSearch: () -> Unit = {},
    onSubmitSearch: () -> Unit = {},
) {
    val focusManager = LocalFocusManager.current

    Column(modifier = modifier.fillMaxSize()) {
        MovieSearchBar(
            query = state.searchQuery,
            isLimitReached = state.isSearchLimitReached,
            queryError = (state.error as? CatalogError.InvalidQuery)?.message,
            onQueryChange = onSearchQueryChange,
            onClear = onClearSearch,
            onSubmit = {
                onSubmitSearch()
                focusManager.clearFocus()
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = CinemaSpacing.screen,
                    top = CinemaSpacing.group,
                    end = CinemaSpacing.screen,
                    bottom = CinemaSpacing.small,
                ),
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            when {
                state.isInitialLoading && state.movies.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(CinemaSpacing.screen),
                    ) {
                        LoadingContent(
                            if (state.isSearching) "Searching movies…" else "Loading active movies…",
                        )
                    }
                }

                state.error != null && state.movies.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(CinemaSpacing.screen),
                        verticalArrangement = Arrangement.spacedBy(CinemaSpacing.group),
                    ) {
                        Text(
                            text = if (state.isSearching) "Search Results" else "Now Showing",
                            style = MaterialTheme.typography.headlineMedium,
                        )
                        CatalogFailureContent(
                            error = state.error,
                            onRetry = onRetry,
                        )
                    }
                }

                state.isEmpty -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(CinemaSpacing.screen),
                        verticalArrangement = Arrangement.spacedBy(CinemaSpacing.group),
                    ) {
                        if (state.isSearching) {
                            EmptyContent(
                                title = "No movies found",
                                detail = "No active movies matched \"${state.appliedQuery}\".",
                            )
                            TextButton(
                                onClick = onClearSearch,
                                modifier = Modifier.heightIn(min = CinemaSpacing.touch),
                            ) {
                                Text("Clear search")
                            }
                        } else {
                            EmptyContent(
                                title = "No movies showing",
                                detail = "No active movies are available right now.",
                            )
                            TextButton(
                                onClick = onRefresh,
                                modifier = Modifier.heightIn(min = CinemaSpacing.touch),
                            ) {
                                Text("Refresh")
                            }
                        }
                    }
                }

                else -> {
                    val listState = rememberLazyListState()
                    LaunchedEffect(state.appliedQuery) {
                        listState.scrollToItem(0)
                    }

                    val nearListEnd by remember(listState, state.movies.size) {
                        derivedStateOf {
                            val lastVisibleIndex =
                                listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                            val totalItemsCount = listState.layoutInfo.totalItemsCount
                            totalItemsCount > 0 &&
                                lastVisibleIndex >= totalItemsCount - PAGINATION_PREFETCH_THRESHOLD
                        }
                    }

                    LaunchedEffect(
                        nearListEnd,
                        state.hasNextPage,
                        state.isLoadingMore,
                        state.isRefreshing,
                        state.appendError,
                    ) {
                        if (nearListEnd &&
                            state.hasNextPage &&
                            !state.isLoadingMore &&
                            !state.isRefreshing &&
                            state.appendError == null
                        ) {
                            onLoadNextPage()
                        }
                    }

                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = CinemaSpacing.screen,
                            top = CinemaSpacing.small,
                            end = CinemaSpacing.screen,
                            bottom = CinemaSpacing.screen,
                        ),
                        verticalArrangement = Arrangement.spacedBy(CinemaSpacing.group),
                    ) {
                        item(key = "header") {
                            Column(verticalArrangement = Arrangement.spacedBy(CinemaSpacing.small)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(CinemaSpacing.small),
                                    ) {
                                        Text(
                                            text = if (state.isSearching) "Search Results" else "Now Showing",
                                            style = MaterialTheme.typography.headlineMedium,
                                        )
                                        val countLabel = if (state.isSearching) {
                                            "${state.totalElements} ${if (state.totalElements == 1L) "match" else "matches"} for \"${state.appliedQuery}\""
                                        } else {
                                            "${state.totalElements} active ${if (state.totalElements == 1L) "film" else "films"}"
                                        }
                                        Text(
                                            text = countLabel,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    TextButton(
                                        onClick = onRefresh,
                                        enabled = !state.isRefreshing && !state.isLoadingMore,
                                        modifier = Modifier.heightIn(min = CinemaSpacing.touch),
                                    ) {
                                        Text("Refresh")
                                    }
                                }
                                if (state.isRefreshing) {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                                if (state.error != null) {
                                    CatalogFailureContent(
                                        error = state.error,
                                        onRetry = onRetry,
                                    )
                                }
                            }
                        }

                        items(
                            items = state.movies,
                            key = { it.movieId },
                        ) { movie ->
                            MovieCard(
                                movie = movie,
                                onClick = { onMovieSelected(movie.movieId) },
                            )
                        }

                        when {
                            state.isLoadingMore -> {
                                item(key = "loading-more") {
                                    LoadingContent("Loading more movies…")
                                }
                            }

                            state.appendError != null -> {
                                item(key = "append-error") {
                                    CatalogFailureContent(
                                        error = state.appendError,
                                        onRetry = onRetryNextPage,
                                    )
                                }
                            }

                            state.hasNextPage -> {
                                item(key = "load-more") {
                                    TextButton(
                                        onClick = onLoadNextPage,
                                        enabled = !state.isRefreshing,
                                        modifier = Modifier.heightIn(min = CinemaSpacing.touch),
                                    ) {
                                        Text("Load more")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MovieSearchBar(
    query: String,
    isLimitReached: Boolean,
    queryError: String?,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val supportingMessage = queryError
        ?: if (isLimitReached) {
            "Search is limited to ${MovieRepository.MAX_SEARCH_LENGTH} characters."
        } else {
            null
        }

    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier,
        singleLine = true,
        label = { Text("Search movies") },
        placeholder = { Text("Search by title") },
        isError = queryError != null,
        supportingText = supportingMessage?.let { text -> { Text(text) } },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
        trailingIcon = if (query.isNotEmpty()) {
            {
                TextButton(
                    onClick = onClear,
                    modifier = Modifier.heightIn(min = CinemaSpacing.touch),
                ) {
                    Text("Clear")
                }
            }
        } else {
            null
        },
    )
}

@Composable
internal fun CatalogFailureContent(
    error: CatalogError,
    onRetry: () -> Unit,
) {
    if (error.canRetry) {
        ErrorContent(
            message = error.message,
            onRetry = onRetry,
        )
    } else {
        Text(
            text = error.message,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenContentDarkPreview() {
    CineBookTheme(mode = ThemeMode.Dark) {
        Surface {
            HomeScreen(
                state = HomeUiState(
                    movies = listOf(
                        MovieDto(
                            movieId = 1,
                            title = "Interstellar",
                            durationMinutes = 169,
                            releaseDate = "2014-11-07",
                            genres = listOf("Adventure", "Science Fiction"),
                            status = MovieStatus.ACTIVE,
                        ),
                        MovieDto(
                            movieId = 2,
                            title = "Inception",
                            durationMinutes = 148,
                            releaseDate = "2010-07-16",
                            genres = listOf("Action", "Science Fiction"),
                            status = MovieStatus.ACTIVE,
                        ),
                    ),
                    page = 0,
                    totalElements = 9,
                    totalPages = 2,
                    isInitialLoading = false,
                ),
                onMovieSelected = {},
                onRetry = {},
                onRefresh = {},
                onLoadNextPage = {},
                onRetryNextPage = {},
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenSearchEmptyLightPreview() {
    CineBookTheme(mode = ThemeMode.Light) {
        Surface {
            HomeScreen(
                state = HomeUiState(
                    searchQuery = "Avatar",
                    appliedQuery = "Avatar",
                    movies = emptyList(),
                    isInitialLoading = false,
                ),
                onMovieSelected = {},
                onRetry = {},
                onRefresh = {},
                onLoadNextPage = {},
                onRetryNextPage = {},
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenErrorDarkPreview() {
    CineBookTheme(mode = ThemeMode.Dark) {
        Surface {
            HomeScreen(
                state = HomeUiState(
                    movies = emptyList(),
                    isInitialLoading = false,
                    error = CatalogError.Transient("Could not reach CineBook. Check your connection."),
                ),
                onMovieSelected = {},
                onRetry = {},
                onRefresh = {},
                onLoadNextPage = {},
                onRetryNextPage = {},
            )
        }
    }
}
