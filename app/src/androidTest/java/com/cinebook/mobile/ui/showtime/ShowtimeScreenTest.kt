package com.cinebook.mobile.ui.showtime

import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.cinebook.mobile.CineBookApplication
import com.cinebook.mobile.LocalServerPermissionRule
import com.cinebook.mobile.data.local.ThemeMode
import com.cinebook.mobile.data.model.MovieDto
import com.cinebook.mobile.data.model.MovieStatus
import com.cinebook.mobile.data.model.ShowtimeDto
import com.cinebook.mobile.data.model.ShowtimeStatus
import com.cinebook.mobile.data.repository.MovieRepository
import com.cinebook.mobile.data.repository.ShowtimeRepository
import com.cinebook.mobile.ui.theme.CineBookTheme
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class ShowtimeScreenTest {
    @get:Rule(order = 0)
    val localServer = LocalServerPermissionRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Test
    fun rendersFutureShowtimesEmptyDatesAndEmitsShowtimeIdAcrossThemes() {
        val today = LocalDate.of(2026, 12, 20)
        val tomorrow = today.plusDays(1)
        var themeMode by mutableStateOf(ThemeMode.Dark)
        var selectedDate: LocalDate? = null
        var selectedShowtimeId: Int? = null
        var uiState by mutableStateOf(
            ShowtimeUiState(
                movieId = 2,
                movie = MovieDto(
                    movieId = 2,
                    title = "Inception",
                    durationMinutes = 148,
                    releaseDate = "2010-07-16",
                    genres = listOf("Action", "Science Fiction"),
                    status = MovieStatus.ACTIVE,
                ),
                availableDates = listOf(today, tomorrow),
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
                ),
                isLoading = false,
            ),
        )

        composeRule.setContent {
            CineBookTheme(mode = themeMode) {
                Surface {
                    ShowtimeScreen(
                        state = uiState,
                        onSelectDate = { selectedDate = it },
                        onSelectShowtime = { selectedShowtimeId = it },
                        onRetry = {},
                        onRefresh = {},
                        onBack = {},
                    )
                }
            }
        }

        composeRule.onNodeWithText("Inception").assertIsDisplayed()
        composeRule.onNodeWithText("17:00 – 19:28").assertIsDisplayed()
        composeRule.onNodeWithText("Room 1").assertIsDisplayed()
        composeRule.onNodeWithText("75.000 \u20AB").assertIsDisplayed()
        composeRule.onNodeWithText("110.000 \u20AB").assertIsDisplayed()

        // Switch to Light theme and verify date selection and showtimeId callback.
        themeMode = ThemeMode.Light
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Tomorrow · 21/12").performClick()
        assertEquals(tomorrow, selectedDate)

        composeRule.onNodeWithText("Select Showtime").performClick()
        assertEquals(12, selectedShowtimeId)

        // Empty date state
        uiState = uiState.copy(
            selectedDate = tomorrow,
            showtimes = emptyList(),
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText("No showtimes scheduled").assertIsDisplayed()
    }

    @Test
    fun optInLiveGuestCatalogVerification() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("verifyLiveCatalog") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as CineBookApplication
        val session = app.container.session
        assertNull(session.identity.value)

        val movies = MovieRepository(session)
        val showtimes = ShowtimeRepository(session)

        runBlocking {
            val activePage = movies.movies(page = 0, size = 20, status = MovieStatus.ACTIVE)
            assertTrue("Expected at least one ACTIVE movie in database", activePage.items.isNotEmpty())
            val firstMovie = activePage.items.first()
            val detail = movies.movie(firstMovie.movieId)
            assertEquals(firstMovie.movieId, detail.movieId)

            val genres = movies.genres()
            assertTrue("Expected seeded genres", genres.isNotEmpty())

            // Verify future scheduled showtimes lookup executes cleanly as guest.
            showtimes.futureScheduledShowtimes(
                movieId = firstMovie.movieId,
                now = Instant.now(),
            )
        }
    }
}
