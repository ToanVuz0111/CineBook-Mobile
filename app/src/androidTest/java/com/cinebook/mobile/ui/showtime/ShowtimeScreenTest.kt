package com.cinebook.mobile.ui.showtime

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.cinebook.mobile.BuildConfig
import com.cinebook.mobile.CineBookApplication
import com.cinebook.mobile.LocalServerPermissionRule
import com.cinebook.mobile.data.local.ThemeMode
import com.cinebook.mobile.data.model.MovieDto
import com.cinebook.mobile.data.model.MovieStatus
import com.cinebook.mobile.data.model.ShowtimeDto
import com.cinebook.mobile.data.model.ShowtimeStatus
import com.cinebook.mobile.data.model.cinemaDate
import com.cinebook.mobile.data.model.currentCinemaDate
import com.cinebook.mobile.data.model.isFutureScheduled
import com.cinebook.mobile.data.repository.CatalogError
import com.cinebook.mobile.data.repository.MovieRepository
import com.cinebook.mobile.data.repository.ShowtimeRepository
import com.cinebook.mobile.ui.theme.CineBookTheme
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import retrofit2.Call
import retrofit2.http.GET
import retrofit2.http.Path

private data class LiveDatabaseHealthDto(
    val connected: Boolean,
    val database: String?,
    val status: String,
)

private data class LiveSeatProbeDto(
    val seatId: Int,
    val seatCode: String,
    val seatType: String,
    val price: Long,
    val available: Boolean,
)

private data class LiveInventoryProbeDto(
    val showtimeId: Int,
    val seats: List<LiveSeatProbeDto>,
)

private interface LiveCatalogProbeApi {
    @GET("health/database")
    fun databaseHealth(): Call<LiveDatabaseHealthDto>

    @GET("showtimes/{id}/seats")
    fun seats(@Path("id") showtimeId: Int): Call<LiveInventoryProbeDto>
}

class ShowtimeScreenTest {
    @get:Rule(order = 0)
    val localServer = LocalServerPermissionRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Test
    fun rendersFutureShowtimesBlocksStaleRefreshSelectionAndEmitsShowtimeIdAcrossThemes() {
        val today = LocalDate.of(2026, 12, 20)
        val tomorrow = today.plusDays(1)
        var themeMode by mutableStateOf(ThemeMode.Dark)
        var selectedDate: LocalDate? = null
        var selectedShowtimeId: Int? = null
        val screening12 = ShowtimeDto(
            showtimeId = 12,
            movieId = 2,
            roomId = 1,
            startTime = "2026-12-20T17:00:00+07:00",
            endTime = "2026-12-20T19:28:00+07:00",
            standardPrice = 75_000L,
            vipPrice = 110_000L,
            status = ShowtimeStatus.SCHEDULED,
        )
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
                showtimes = listOf(screening12),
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
        composeRule.onNodeWithText("Select Showtime").assertIsEnabled()

        // Switch to Light theme and verify date selection and showtimeId callback.
        themeMode = ThemeMode.Light
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Tomorrow · 21/12").performClick()
        assertEquals(tomorrow, selectedDate)

        composeRule.onNodeWithText("Select Showtime").performClick()
        assertEquals(12, selectedShowtimeId)

        // While refreshing, stale showtimes must not be selectable.
        selectedShowtimeId = null
        uiState = uiState.copy(isRefreshing = true)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Select Showtime").assertIsNotEnabled()
        assertNull(selectedShowtimeId)

        // After an error or unavailable response, stale cards must not be selectable.
        uiState = uiState.copy(
            isRefreshing = false,
            error = CatalogError.Transient("CineBook is temporarily unavailable."),
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText("CineBook is temporarily unavailable.").assertIsDisplayed()
        composeRule.onNodeWithText("Select Showtime").assertDoesNotExist()

        // Empty date state
        uiState = uiState.copy(
            selectedDate = tomorrow,
            showtimes = emptyList(),
            error = null,
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText("No showtimes scheduled").assertIsDisplayed()
    }

    @Test
    fun optInLiveGuestCatalogVerification() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("verifyLiveCatalog") == "true")
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        if (Build.VERSION.SDK_INT >= 37 && URI(BuildConfig.API_BASE_URL).host == "10.0.2.2") {
            assertEquals(
                PackageManager.PERMISSION_GRANTED,
                targetContext.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK),
            )
        }

        val app = targetContext.applicationContext as CineBookApplication
        val session = app.container.session
        assertNull("Catalog verification must run as a signed-out guest", session.identity.value)

        val movies = MovieRepository(session)
        val showtimes = ShowtimeRepository(session)

        data class VerifiedFixture(
            val movie: MovieDto,
            val showtime: ShowtimeDto,
            val cinemaDate: LocalDate,
            val availableSeatCount: Int,
        )

        val verified = runBlocking {
            val health = session.health()
            assertEquals("UP", health.status)
            val dbHealth = session.read { service(LiveCatalogProbeApi::class.java).databaseHealth() }
            assertTrue("Expected connected isolated database", dbHealth.connected && dbHealth.status == "UP")
            assertEquals("CineBook_Mobile_Test", dbHealth.database)

            val genres = movies.genres()
            assertTrue("Expected seeded genres from /api/genres", genres.isNotEmpty())

            val allActiveMovies = mutableListOf<MovieDto>()
            var pageIndex = 0
            while (true) {
                val page = movies.movies(page = pageIndex, size = 20, status = MovieStatus.ACTIVE)
                allActiveMovies += page.items
                pageIndex++
                if (pageIndex.toLong() >= page.totalPages || page.items.isEmpty()) break
            }
            assertTrue("Expected at least one ACTIVE movie in CineBook_Mobile_Test", allActiveMovies.isNotEmpty())

            val sampleMovie = allActiveMovies.first()
            val searchHit = movies.movies(
                page = 0,
                size = 20,
                search = sampleMovie.title,
                status = MovieStatus.ACTIVE,
            )
            assertTrue(
                "Expected title search to return movieId=${sampleMovie.movieId}",
                searchHit.items.any { it.movieId == sampleMovie.movieId },
            )
            val emptySearch = movies.movies(
                page = 0,
                size = 20,
                search = "zz_nonexistent_cinebook_probe_9999",
                status = MovieStatus.ACTIVE,
            )
            assertTrue("Expected empty search result for unmatched title", emptySearch.items.isEmpty())

            val now = Instant.now()
            val todayCinema = currentCinemaDate()
            val maxWindowDate = todayCinema.plusDays(ShowtimeViewModel.DEFAULT_DATE_WINDOW_DAYS.toLong() - 1L)
            var fallbackCandidate: VerifiedFixture? = null
            var dualTierCandidate: VerifiedFixture? = null

            for (movie in allActiveMovies) {
                val detail = movies.movie(movie.movieId)
                assertEquals(MovieStatus.ACTIVE, detail.status)

                val futureForMovie = showtimes.futureScheduledShowtimes(
                    movieId = movie.movieId,
                    now = now,
                )
                for (candidate in futureForMovie) {
                    val date = candidate.cinemaDate() ?: continue
                    if (date.isBefore(todayCinema) || date.isAfter(maxWindowDate)) continue

                    val dayList = showtimes.showtimes(
                        movieId = movie.movieId,
                        date = date,
                        status = ShowtimeStatus.SCHEDULED,
                    )
                    if (dayList.none { it.showtimeId == candidate.showtimeId }) continue

                    val singleDetail = showtimes.showtime(candidate.showtimeId)
                    if (!singleDetail.isFutureScheduled(Instant.now())) continue
                    assertEquals(movie.movieId, singleDetail.movieId)
                    assertTrue(singleDetail.standardPrice > 0L && singleDetail.vipPrice > 0L)

                    val inventory = session.read {
                        service(LiveCatalogProbeApi::class.java).seats(singleDetail.showtimeId)
                    }
                    val availableSeats = inventory.seats.filter { it.available }
                    if (availableSeats.isEmpty()) continue

                    val fixture = VerifiedFixture(
                        movie = detail,
                        showtime = singleDetail,
                        cinemaDate = date,
                        availableSeatCount = availableSeats.size,
                    )
                    if (fallbackCandidate == null) {
                        fallbackCandidate = fixture
                    }
                    val hasStandard = availableSeats.any { it.seatType == "STANDARD" }
                    val hasVip = availableSeats.any { it.seatType == "VIP" }
                    if (hasStandard && hasVip) {
                        dualTierCandidate = fixture
                        break
                    }
                }
                if (dualTierCandidate != null) break
            }

            val chosen = dualTierCandidate ?: fallbackCandidate
            assertNotNull(
                "No future SCHEDULED showtime within ${ShowtimeViewModel.DEFAULT_DATE_WINDOW_DAYS} cinema days " +
                    "with available seats was found across ${allActiveMovies.size} active movies at $now. " +
                    "Renew fresh screenings on CineBook_Mobile_Test via dbo.CreateShowtime before live verification.",
                chosen,
            )
            requireNotNull(chosen)
        }

        // Drive ShowtimeRoute UI end-to-end against the live repositories and assert a valid future showtimeId emits.
        var emittedShowtimeId: Int? = null
        composeRule.setContent {
            CineBookTheme(mode = ThemeMode.Dark) {
                Surface {
                    ShowtimeRoute(
                        movieId = verified.movie.movieId,
                        movieRepository = movies,
                        showtimeRepository = showtimes,
                        onSelectShowtime = { emittedShowtimeId = it },
                        onBack = {},
                    )
                }
            }
        }

        val todayCinema = currentCinemaDate()
        composeRule.waitUntil(15_000L) {
            composeRule.onAllNodesWithText(verified.movie.title).fetchSemanticsNodes().isNotEmpty()
        }
        if (verified.cinemaDate != todayCinema) {
            val chipLabel = formatDateChipLabel(verified.cinemaDate, todayCinema)
            composeRule.onNodeWithText(chipLabel).performClick()
        }
        composeRule.waitUntil(15_000L) {
            composeRule.onAllNodesWithText("Select Showtime").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText("Select Showtime").onFirst().performClick()

        val selectedId = requireNotNull(emittedShowtimeId)
        val emittedDetail = runBlocking { showtimes.showtime(selectedId) }
        assertEquals(verified.movie.movieId, emittedDetail.movieId)
        assertTrue(
            "Emitted showtimeId=$selectedId must be a future SCHEDULED screening",
            emittedDetail.isFutureScheduled(Instant.now()),
        )
        assertNull("Guest catalog verification must not sign in", session.identity.value)
    }
}
