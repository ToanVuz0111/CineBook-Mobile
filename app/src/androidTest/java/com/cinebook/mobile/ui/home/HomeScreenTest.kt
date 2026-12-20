package com.cinebook.mobile.ui.home

import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.cinebook.mobile.data.local.ThemeMode
import com.cinebook.mobile.data.model.MovieDto
import com.cinebook.mobile.data.model.MovieStatus
import com.cinebook.mobile.data.repository.CatalogError
import com.cinebook.mobile.ui.theme.CineBookTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HomeScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun rendersActiveMoviesAcrossThemesAndEmitsSelectedMovieId() {
        var themeMode by mutableStateOf(ThemeMode.Dark)
        var selectedMovieId: Int? = null
        var loadMoreClicked = false

        val state = HomeUiState(
            movies = listOf(
                MovieDto(
                    movieId = 2,
                    title = "Inception",
                    durationMinutes = 148,
                    releaseDate = "2010-07-16",
                    genres = listOf("Action", "Science Fiction"),
                    status = MovieStatus.ACTIVE,
                ),
                MovieDto(
                    movieId = 9,
                    title = "TBA Screening",
                    durationMinutes = 110,
                    releaseDate = null,
                    genres = emptyList(),
                    status = MovieStatus.ACTIVE,
                ),
            ),
            page = 0,
            totalElements = 3L,
            totalPages = 2L,
            isInitialLoading = false,
        )

        composeRule.setContent {
            CineBookTheme(mode = themeMode) {
                Surface {
                    HomeScreen(
                        state = state,
                        onMovieSelected = { selectedMovieId = it },
                        onRetry = {},
                        onRefresh = {},
                        onLoadNextPage = { loadMoreClicked = true },
                        onRetryNextPage = {},
                    )
                }
            }
        }

        composeRule.onNodeWithText("Inception").assertIsDisplayed()
        composeRule.onNodeWithText("Action · Science Fiction").assertIsDisplayed()
        composeRule.onNodeWithText("148 min · Released 16/07/2010").assertIsDisplayed()
        composeRule.onNodeWithText("110 min").assertIsDisplayed()

        // Switch to Light theme and verify click callback still emits movieId = 2.
        themeMode = ThemeMode.Light
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Inception").performClick()
        assertEquals(2, selectedMovieId)

        composeRule.onNodeWithText("Load more").performClick()
        assertTrue(loadMoreClicked)
    }

    @Test
    fun rendersEmptySearchAndRetryableOutageStates() {
        var cleared = false
        var retried = false
        var uiState by mutableStateOf(
            HomeUiState(
                searchQuery = "Avatar",
                appliedQuery = "Avatar",
                movies = emptyList(),
                isInitialLoading = false,
            ),
        )

        composeRule.setContent {
            CineBookTheme(mode = ThemeMode.Dark) {
                Surface {
                    HomeScreen(
                        state = uiState,
                        onMovieSelected = {},
                        onRetry = { retried = true },
                        onRefresh = {},
                        onLoadNextPage = {},
                        onRetryNextPage = {},
                        onClearSearch = { cleared = true },
                    )
                }
            }
        }

        composeRule.onNodeWithText("No movies found").assertIsDisplayed()
        composeRule.onNodeWithText("Clear search").performClick()
        assertTrue(cleared)

        uiState = HomeUiState(
            movies = emptyList(),
            isInitialLoading = false,
            error = CatalogError.Transient("Could not reach CineBook. Check your connection."),
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Could not reach CineBook. Check your connection.").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").performClick()
        assertTrue(retried)
    }
}
