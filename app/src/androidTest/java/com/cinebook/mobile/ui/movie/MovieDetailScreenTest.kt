package com.cinebook.mobile.ui.movie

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

class MovieDetailScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun displaysMovieFieldsInDarkAndLightThemesAndEmitsMovieIdForShowtimes() {
        var themeMode by mutableStateOf(ThemeMode.Dark)
        var emittedMovieId: Int? = null
        var backClicked = false
        var uiState by mutableStateOf(
            MovieDetailUiState(
                movieId = 2,
                movie = MovieDto(
                    movieId = 2,
                    title = "Inception",
                    durationMinutes = 148,
                    releaseDate = "2010-07-16",
                    genres = listOf("Action", "Science Fiction"),
                    status = MovieStatus.ACTIVE,
                ),
                isLoading = false,
            ),
        )

        composeRule.setContent {
            CineBookTheme(mode = themeMode) {
                Surface {
                    MovieDetailScreen(
                        state = uiState,
                        onShowtimes = { emittedMovieId = it },
                        onBack = { backClicked = true },
                        onRetry = {},
                    )
                }
            }
        }

        composeRule.onNodeWithText("Inception").assertIsDisplayed()
        composeRule.onNodeWithText("148 min").assertIsDisplayed()
        composeRule.onNodeWithText("16/07/2010").assertIsDisplayed()
        composeRule.onNodeWithText("Action").assertIsDisplayed()
        composeRule.onNodeWithText("Science Fiction").assertIsDisplayed()

        themeMode = ThemeMode.Light
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Select Showtime").performClick()
        assertEquals(2, emittedMovieId)

        uiState = MovieDetailUiState(
            movieId = 999,
            movie = null,
            isLoading = false,
            error = CatalogError.NotFound(
                message = "This movie is no longer available.",
                code = "MOVIE_NOT_FOUND",
            ),
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Movie unavailable").assertIsDisplayed()
        composeRule.onNodeWithText("Back to movies").performClick()
        assertTrue(backClicked)
    }
}
