# Member 2 movie catalog handoff (C01–C07)

**20 December 2026 · Branch `feature/movie-catalog` · Pre-integration readiness: PASS (offline & emulator suites), BLOCKED (live SQL fixture re-query).**

This document records the Member 2 (`C01`–`C07`) delivery and pre-integration review fixes for `CineBook-Mobile`, including exact integration signatures for Member 1 (`I04`), verified test results from JVM and API 37 instrumentation runs, skipped opt-in live checks, and `movieId` / `showtimeId` fixture guidance for Member 3 (`B01`–`B09`).

No shared files (`CineBookApplication`, `di/AppContainer`, shared `data/remote`, `data/model/SharedDtos`, `navigation/`), backend sources, or database scripts were modified on `feature/movie-catalog`. No credentials, cookies, CSRF tokens, or unredacted HTTP payloads appear in code or evidence.

---

## Pre-integration review fixes (C04–C07)

1. **Blocked stale showtime selection during refresh and after unavailable/error responses** ([ShowtimeViewModel.kt](../app/src/main/java/com/cinebook/mobile/ui/showtime/ShowtimeViewModel.kt), [ShowtimeScreen.kt](../app/src/main/java/com/cinebook/mobile/ui/showtime/ShowtimeScreen.kt)):
   - Added `ShowtimeUiState.canSelectShowtimes` requiring `!isLoading && !isRefreshing && error == null && !isMovieUnavailable` with a valid `ACTIVE` `MovieDto` matching `movieId`.
   - `ShowtimeViewModel.refresh()` and `retry()` now revalidate `movieRepository.movie(movieId)` so a movie deactivated (`INACTIVE`) or removed (`404 MOVIE_NOT_FOUND`) after opening the screen is caught immediately.
   - Any `NetworkFailure` or invalid wire payload clears `showtimes` to `emptyList()` (and clears cached `movie` on `404` / `400` / `InvalidResponse`) so stale showtime cards cannot remain selectable after an error.
   - `ShowtimeCard` disables `"Select Showtime"` while `isRefreshing == true`, and `validateSelection(showtimeId)` rejects selection whenever `!canSelectShowtimes`, a load coroutine is active, wire fields are invalid, or `startInstant <= Instant.now(clock)`.
2. **Blocked `MovieDetailViewModel` showtime navigation from cached `ACTIVE` state after `404` or invalid responses** ([MovieDetailViewModel.kt](../app/src/main/java/com/cinebook/mobile/ui/movie/MovieDetailViewModel.kt), [MovieDetailScreen.kt](../app/src/main/java/com/cinebook/mobile/ui/movie/MovieDetailScreen.kt)):
   - `MovieDetailUiState.canSelectShowtime` now requires `!isLoading && !isRefreshing && error == null && !isNotFound && movie != null && movie.isValidForId(movieId) && movie.status == MovieStatus.ACTIVE`.
   - `MovieDetailViewModel` validates returned `MovieDto` fields (`movieId == expected`, nonblank `title`, `durationMinutes > 0`, `status` in `{ACTIVE, INACTIVE}`) and clears cached `movie = null` on `404 NotFound`, `400 InvalidQuery`, or `InvalidResponse`.
   - `MovieDetailRoute` additionally guards `onShowtimes` with `viewModel.validateShowtimeNavigation()`.
3. **Strengthened opt-in live guest catalog verification** ([ShowtimeScreenTest.kt](../app/src/androidTest/java/com/cinebook/mobile/ui/showtime/ShowtimeScreenTest.kt)):
   - `optInLiveGuestCatalogVerification` (`verifyLiveCatalog=true`) verifies guest state (`session.identity.value == null`), `GET /api/health`, and `GET /api/health/database` (`database == "CineBook_Mobile_Test"`), pages through all `ACTIVE` movies, checks `/api/genres` and title search (match + empty query), locates an `ACTIVE` movie with a strictly future `SCHEDULED` screening (`startInstant > now`) within the 14-day cinema window, verifies consistency across `GET /api/showtimes?movieId=...&date=...&status=SCHEDULED` and `GET /api/showtimes/{id}`, probes `GET /api/showtimes/{id}/seats` to confirm genuinely `available == true` seats exist (preferring screenings with both `STANDARD` and `VIP` seats free), and drives `ShowtimeRoute` in Compose to assert `onSelectShowtime` emits a live future `showtimeId`.

---

## Integration signatures for Member 1 (I04)

### 1. Repository construction (`di/AppContainer.kt`)

Both repositories accept the single shared `SessionManager` (`AppContainer.session`) and execute `GET` requests through `session.read { ... }`:

```kotlin
import com.cinebook.mobile.data.repository.MovieRepository
import com.cinebook.mobile.data.repository.ShowtimeRepository

// Inside AppContainer:
val movies = MovieRepository(session)
val showtimes = ShowtimeRepository(session)
```

### 2. Route composables and navigation callbacks (`navigation/CineBookShell.kt`)

All three catalog routes are public (guest-accessible), collect `StateFlow` via `collectAsStateWithLifecycle()`, construct Lifecycle ViewModels with `viewModelFactory`, and render inside `CineBookShell`'s existing `Scaffold` without duplicating `CineBookTopAppBar`:

| Destination | Composable signature | Handoff callback wiring |
| --- | --- | --- |
| `Destination.Home` (`home`) | `HomeRoute(repository: MovieCatalogSource, onMovieSelected: (Int) -> Unit, modifier: Modifier = Modifier)` | `onMovieSelected = { movieId -> nav.navigate(Destination.Movie.withId(movieId)) }` |
| `Destination.Movie` (`movies/{movieId}`) | `MovieDetailRoute(movieId: Int, repository: MovieCatalogSource, onShowtimes: (Int) -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier)` | `onShowtimes = { id -> nav.navigate(Destination.Showtimes.withId(id)) }`, `onBack = { nav.navigateUp() }` |
| `Destination.Showtimes` (`movies/{movieId}/showtimes`) | `ShowtimeRoute(movieId: Int, movieRepository: MovieCatalogSource, showtimeRepository: ShowtimeScheduleSource, onSelectShowtime: (Int) -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier)` | `onSelectShowtime = { showtimeId -> nav.navigate(BookingFlow.start(showtimeId)) }`, `onBack = { nav.navigateUp() }` |

---

## Verification results (20 December 2026)

Command executed on Windows host with JDK 25, Android SDK 37, and booted `Medium_Phone_API_37.0` AVD (Android 17 / API 37.0):

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:connectedDebugAndroidTest
```

### Summary by Gradle task

| Task | Result | Details |
| --- | --- | --- |
| `:app:assembleDebug` | **PASS** | Debug APK compiled and packaged cleanly. |
| `:app:testDebugUnitTest` | **PASS** | **42 tests run: 42 passed, 0 failed, 0 errors, 0 skipped** (17 foundation/auth baseline + 25 Member 2 catalog tests). |
| `:app:lintDebug` | **PASS** | **0 errors**, 0 warnings in Member 2 files (20 unchanged baseline warnings in `AndroidManifest.xml`, `gradle/libs.versions.toml`, and `colors.xml`). |
| `:app:connectedDebugAndroidTest` | **PASS** | **11 tests discovered on `Medium_Phone_API_37.0(AVD) - 17`: 8 passed, 0 failed, 0 errors, 3 skipped** (all 3 skipped are opt-in live-backend tests). |

### JVM unit & integration test suites (`:app:testDebugUnitTest`)

| Suite | Owner | Tests | Result | Coverage highlights |
| --- | --- | ---: | --- | --- |
| `MovieRepositoryTest` | M2 (`C01`) | 4 | PASS | `MovieDto` / `GenreDto` / `PageDto<MovieDto>` decoding, nullable `releaseDate`, guest reads via `SessionManager`, `CatalogError` mapping, mutex cancellation |
| `ShowtimeRepositoryTest` | M2 (`C05`) | 4 | PASS | `ShowtimeDto` `Long` VND decoding & `vi-VN` formatting (`75.000 ₫`), `Asia/Ho_Chi_Minh` cross-timezone midnight boundaries (`America/Los_Angeles` host simulation), empty day arrays, error mapping |
| `HomeViewModelTest` | M2 (`C02`–`C03`) | 7 | PASS | Initial `ACTIVE` load, empty state, pagination deduplication & duplicate-flight guard, 350 ms search debounce, 200-char cap, page reset, out-of-order stale response discarding |
| `MovieDetailViewModelTest` | M2 (`C04`) | 4 | PASS | Active/inactive detail, nullable `releaseDate`, `404` non-retryable state, transient retry, and regression blocking `canSelectShowtime` during refresh and after `404` / invalid responses |
| `ShowtimeViewModelTest` | M2 (`C06`) | 5 | PASS | Cinema-today selection, past/cancelled filtering, date switching & stale cancellation, tap-time start instant expiry, and regression blocking stale selection during refresh and after `404` / `INACTIVE` / `503` / invalid responses |
| `CatalogHandoffIntegrationTest` | M2 (`C07`) | 1 | PASS | Full guest flow over `HttpServer` + `SessionManager`: Home paging → Search/Empty/Clear → `503` outage retry → Movie Detail (`movieId = 2`) → Showtime Selection (`showtimeId = 12`) |
| Foundation & Auth baseline suites | M1 (`F03`–`F05`) | 17 | PASS | `ExampleUnitTest` (1), `PreferencesRepositoryTest` (1), `SharedDtosTest` (2), `AuthFormsTest` (4), `SessionManagerTest` (9) |

### Connected instrumentation tests (`:app:connectedDebugAndroidTest` on `Medium_Phone_API_37.0(AVD) - 17`)

| Test case | Owner | Result | Notes |
| --- | --- | --- | --- |
| `HomeScreenTest#rendersActiveMoviesAcrossThemesAndEmitsSelectedMovieId` | M2 | **PASS** | Verifies Dark & Light rendering, nullable/present release dates, `"Load more"`, and `onMovieSelected` emitting `movieId = 2` |
| `HomeScreenTest#rendersEmptySearchAndRetryableOutageStates` | M2 | **PASS** | Verifies `"No movies found"`, `"Clear search"`, and transient `"Retry"` |
| `MovieDetailScreenTest#displaysMovieFieldsInDarkAndLightThemesAndEmitsMovieIdForShowtimes` | M2 | **PASS** | Verifies Dark & Light rendering, `"Select Showtime"` emitting `movieId = 2`, disabled button during refresh/error, and `404` `"Movie unavailable"` recovery |
| `ShowtimeScreenTest#rendersFutureShowtimesBlocksStaleRefreshSelectionAndEmitsShowtimeIdAcrossThemes` | M2 | **PASS** | Verifies `17:00 – 19:28`, `Room 1`, `75.000 ₫` / `110.000 ₫`, Dark & Light themes, `onSelectShowtime` emitting `showtimeId = 12`, disabled selection during `isRefreshing`, cleared cards on error, and empty-date state |
| `ExampleInstrumentedTest#useAppContext` | M1 | **PASS** | Package context verification |
| `ShellTest#guestTicketsOpenLoginAndBackReturnsHome` | M1 | **PASS** | Protected tab guest guard |
| `ShellTest#appearanceSupportsConsecutiveChangesAndRecreation` | M1 | **PASS** | Dark/Light/System DataStore theme persistence |
| `CustomerAuthenticationTest#loginValidatesBeforeSubmitting` | M1 | **PASS** | Form validation & password visibility toggle |
| `ShellTest#readOnlyBackendHealth` | M1 | **SKIPPED** | Opt-in flag `checkHealth=true` not set (local Spring Boot on `localhost:8080` not running) |
| `CustomerAuthenticationTest#isolatedCustomerJourney` | M1 | **SKIPPED** | Opt-in flag `verifyIsolatedAuth=true` not set (local `CineBook_Mobile_Test` backend not running) |
| `ShowtimeScreenTest#optInLiveGuestCatalogVerification` | M2 | **SKIPPED** | Opt-in flag `verifyLiveCatalog=true` not set; live execution **BLOCKED** in this session because `localhost:8080` and local SQL Server `CineBook_Mobile_Test` were offline |

---

## Verified `movieId` / `showtimeId` fixtures & renewal note for M1 and M3

### Scripted & seeded catalog fixtures (verified across JVM integration and Compose UI tests)

Matching [02_seed_cinema_catalog.sql](../database/seed/02_seed_cinema_catalog.sql), [03_seed_demo_showtimes.sql](../database/seed/03_seed_demo_showtimes.sql), and [mobile-team-onboarding.md](mobile-team-onboarding.md):

| Fixture item | ID / Value | Details |
| --- | --- | --- |
| Primary test movie | `movieId = 2` | **Inception**, `148` min, `releaseDate = "2010-07-16"`, genres `["Action", "Science Fiction"]`, `status = "ACTIVE"` |
| Secondary test movie | `movieId = 1` | **Interstellar**, `169` min, `releaseDate = "2014-11-07"`, genres `["Adventure", "Drama", "Science Fiction"]`, `status = "ACTIVE"` |
| Reference screening | `showtimeId = 12` | `movieId = 2`, `roomId = 1`, `standardPrice = 75000` VND (`75.000 ₫`), `vipPrice = 110000` VND (`110.000 ₫`), `status = "SCHEDULED"` (seeded with 40 seats: `A01`–`B10` `STANDARD`, `C01`–`D10` `VIP`) |

### Live `CineBook_Mobile_Test` fixture status (as of `2026-12-20 22:46 +07:00`)

- **Current live status: BLOCKED (requires fresh future showtime fixture on `CineBook_Mobile_Test`).**
- During the `19 December 2026 13:38 +07:00` onboarding observation ([mobile-team-onboarding.md](mobile-team-onboarding.md#verified-fixtures-and-renewal)), `showtimeId = 12` (`movieId = 2`, `roomId = 1`) was scheduled for `2026-12-20T17:00:00+07:00` with available seats `seatId = 1` (`A01`, `STANDARD`, `75000` VND) and `seatId = 21` (`C01`, `VIP`, `110000` VND).
- As of `2026-12-20 22:46 +07:00`, `2026-12-20T17:00:00+07:00` is in the past, and both `http://localhost:8080/api/health` and local SQL Server were offline during this verification session (the database was left unmodified).
- **Before running live M1/M3 checkout or live catalog verification**:
  1. Start local SQL Server and Spring Boot pointing `DB_URL` at `CineBook_Mobile_Test` ([mobile-team-onboarding.md](mobile-team-onboarding.md#prepare-the-isolated-database-and-start-the-api)).
  2. Create a fresh future screening (comfortably > 1 hour ahead, e.g. for `movieId = 2` in `roomId = 1` at `75000` / `110000` VND) via the Admin web schedule flow or `EXEC dbo.CreateShowtime` on `CineBook_Mobile_Test`.
  3. Run the strengthened live guest catalog verification on an API 26+ emulator:

```powershell
.\gradlew.bat :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.checkHealth=true" "-Pandroid.testInstrumentationRunnerArguments.verifyLiveCatalog=true"
```
