# Mobile architecture and integration findings

## Reuse map

Paths in this table are relative to [the Java source root](../backend/src/main/java/com/cinebook). Controllers define the wire routes, DTO records define field names and services/repositories enforce the behavior behind them.

| Slice | Existing implementation | Android use |
| --- | --- | --- |
| Auth | auth/AuthController and AuthDtos, RegistrationService, LoginSession, ActiveAccountFilter, repository/AccountRepository and config/SecurityConfig | Transactional BCrypt registration with Customer role, login, identity, logout and CSRF exchange. Active account checks can invalidate a session or return 503 during a DB outage. |
| Catalog | cinema/MovieController, MovieService, MovieRepository and CinemaDtos | Paged title search, genres and detail. Movie list and history both use items/page/size/totalElements/totalPages. |
| Schedule | cinema/ShowtimeController, ShowtimeService, ShowtimeRepository and ShowtimeDtos | Public showtime list/detail, cinema-local date filtering and prices. RoomController/Service/Repository support the management web UI. Customer access to room management reads is restricted. |
| Sales | booking/BookingController, BookingDtos, BookingService, BookingRepository and BookingErrors | Inventory joins the showtime seat snapshot to seat type, current activity and confirmed tickets. Booking/cancel call SQL procedures. History is scoped to the Customer and detail enforces ownership. |
| Operations | controller/HealthController, service/HealthService and repository/HealthRepository; reporting controller/service/repository | Use health checks for setup. Reporting and counter sales remain web responsibilities. |

## Database boundary

The 14 tables group into identity (Users, Roles, UserRoles), catalog and scheduling (Movies, Genres, MovieGenres, Rooms, SeatTypes, Seats, Showtimes, ShowtimeSeats), and sales (Bookings, Tickets, Payments). Relationships and checks enforce valid references and states. Unique usernames arbitrate competing registrations. A filtered unique index on confirmed showtime/seat pairs prevents double sales. Booking/payment-type uniqueness limits a booking to one payment and one refund. [Schema](../database/schema) · [Integrity indexes](../database/indexes)

CreateShowtime, UpdateShowtime and CancelShowtime control scheduling. The scheduling trigger enforces the 15-minute cleaning gap. CreateBooking serializes sales per showtime, validates active seats and start time, prices tickets and posts the payment atomically. Simulated failure rolls back the transaction. CancelBookingAndRefund checks owner, state and cutoff, cancels booking/tickets and posts the successful payment amount as a refund, releasing the seats. Keep these decisions in SQL. [Procedures](../database/procedures) · [Trigger](../database/triggers) · [Reporting view](../database/views)

The three seed scripts supply three roles/four demo accounts, nine films, three rooms, 120 seats and 18 scheduled screenings over two days. The showtime seed skips a populated Showtimes table. Use a fresh future screening from the management flow for a dated demo. Apply runtime grants for the intended database and keep concurrency/test fixtures on their designated test databases. [Setup order and test targets](../database/README.md)

## Android foundation (F03)

One activity and one Gradle module serve the app. Under `com.cinebook.mobile`, use the following package boundaries. Reserved packages carry a .gitkeep until the first implementation arrives.

| Package | Responsibility |
| --- | --- |
| data/model | Wire DTOs. M1 owns SharedDtos. M2 adds movie/showtime DTOs and M3 adds inventory/booking/ticket DTOs. |
| data/remote, data/repository | M1 owns shared errors and the session client. Each feature owner supplies their own Retrofit interface and suspend repository functions. |
| data/local, di | M1 owns preferences and application-scoped dependency construction. |
| ui/auth, ui/profile, ui/components, ui/theme, navigation | M1 owns auth/profile, reusable UI, theme and the navigation graph. |
| ui/home, ui/movie, ui/showtime | M2 owns browsing, search, movie detail and showtime selection. |
| ui/booking, ui/tickets | M3 owns inventory, checkout, confirmation, history, detail and cancellation. |

The manifest registers CineBookApplication. Its lazy AppContainer owns the configured API base URL and one Moshi instance with KotlinJsonAdapterFactory. ApiClient uses that Moshi instance for the Retrofit converter and shares its session-aware client across features. At a navigation destination, use the Lifecycle `viewModelFactory { initializer { … } }` API to pass dependencies from the container into a ViewModel constructor. Give screen composables state and event callbacks. Keep Activity and View references out of the container and ViewModels.

Compose screen → ViewModel → feature repository → Retrofit → shared OkHttp client → Spring MVC → JDBC → SQL Server. Use suspend functions for requests. Each ViewModel launches work in viewModelScope and exposes immutable StateFlow for rendering with lifecycle-aware collection. Screen callbacks express user actions. The application container constructs shared dependencies once and supplies repositories through ViewModel factories.

Define a feature-specific immutable UiState data class. Represent initial loading, successful content, a successful empty list, and failure explicitly. A refresh can retain existing content and track progress separately. Keep MutableStateFlow private, expose asStateFlow(), launch work from event handlers in viewModelScope, and collect with collectAsStateWithLifecycle() at the route. Preserve coroutine cancellation when mapping failures. A retry is an explicit user event for operations that can safely be repeated.

Shared wire types mirror Java record names and JSON types: IdentityDto contains userId, username and roles. CsrfDto contains headerName and token and redacts its token in string output. ApiErrorDto accepts absent or null fieldErrors. PageDto uses Int for page/size and Long for counts, covering both cinema and booking responses. NetworkError distinguishes an HTTP status with an optional decoded error body, a connection failure and an invalid response. Map these to user-facing messages in the feature. Keep formatted times, selected seats, loading flags and image placeholders in presentation models. MovieResponse has no image URL, description or trailer.

Navigation Compose passes movieId, showtimeId or bookingId across feature boundaries. Keep chosen seat IDs in a checkout-scoped ViewModel. After state restoration, reload by ID and validate selection before submission. M1 registers routes. M2 emits the selected showtimeId. M3 reports the confirmed bookingId. A single auth state controls protected destinations and clears user-specific data at logout.

Declare dependency coordinates and versions in gradle/libs.versions.toml and consume aliases in app/build.gradle.kts. The existing BOM supplies Material 3 and Compose UI tests. The catalog also provides Navigation Compose, Lifecycle ViewModel/Runtime Compose, Android coroutines, Retrofit with its Moshi converter, OkHttp, Preferences DataStore and Coil Compose. Unit tests use JUnit 4. Use Coil when an image source exists. MainActivity now hosts CineBookShell.

The main manifest grants INTERNET. Debug defaults to `http://10.0.2.2:8080/api/`. Override via the Gradle property `cinebook.debugApiUrl`, for example in the user's Gradle properties. Use a trailing slash. Debug permits HTTP only to the emulator host alias and loopback. For a USB device use `adb reverse tcp:8080 tcp:8080` and `http://127.0.0.1:8080/api/`. For LAN HTTP, add the specific development host to the debug XML and set the debug URL. Release uses the main cleartext-denying XML and accepts an optional HTTPS `cinebook.releaseApiUrl`. The release URL is null until an endpoint is supplied. ApiClient defers the missing endpoint error to the first network operation.

## Session lifecycle

1. Use one origin-scoped, in-memory cookie jar shared by auth and feature APIs. GET `/api/auth/csrf`. Keep its session cookie and the returned headerName/token pair together. Attach that dynamic header to writes, including anonymous registration and login.
2. Login changes the session ID and invalidates the old token. Accept replacement cookies, discard cached CSRF, fetch a fresh token and gate Customer routes by roles. Registration alone does not create an authenticated identity.
3. Read identity via `/auth/me` under the API prefix. A protected 401 clears identity and routes to Login. Treat a login credential error as form feedback. For a 403 on a write, discard stale CSRF, check session via me, then obtain fresh CSRF if necessary. A valid session can still lack access. Present errors using HTTP status and the response's code/message.
4. POST logout with the active cookie/header, handle the empty 204, clear cookie/token/private state and fetch anonymous CSRF before the next write. Report a connection failure separately from confirmed server logout. With in-memory cookies process death requires another login. Only the theme belongs in DataStore. Redact secrets and auth bodies from diagnostics.

Use the [web client's CSRF flow](../web/js/api.js) and [security configuration](../backend/src/main/java/com/cinebook/config/SecurityConfig.java) as references.

## Integration decisions to verify

- A scheduled show can already have started. Parse showtime offsets and booking UTC instants, compare instants, and format both in Asia/Ho_Chi_Minh. Make the server's final decision visible after a race or clock difference.
- Use Kotlin Long for integer VND. List prices are estimates until the server confirms. Inventory supplies seat codes and flags, with no coordinates or holds. Use an accessible labeled seat layout.
- Profile has no persistent full name/email read API. Showtime supplies roomId only. Use the available values instead of invoking management endpoints. Use booking detail for ticket details.
- Booking creation has no idempotency key. Disable repeat taps and automatic replay of checkout/cancellation. After a lost response, check history/detail and inventory before inviting another attempt.
- F02 verified the host Customer flow against CineBook_Mobile_Test. In F04 check the database health response from the emulator before any test write. [F02 evidence](mobile-backend-verification.md)

## F04 feature integration

Verified on Pixel 6, Android 17 (API 37), using the default debug URL. Chrome reached GET /api/health. On cold launch the app displayed the system permission dialog for local network access. After selecting Allow, the shared Android client received UP. All four instrumentation tests passed, including guest navigation and theme changes across Activity recreation. The host database health check returned 503 without runtime SQL credentials. F05 subsequently verified live Android authentication against CineBook_Mobile_Test. [F05 evidence](mobile-test-plan.md#f05-customer-authentication-checkpoint)

CineBookApplication owns the application-scoped AppContainer, PreferencesRepository and SessionManager. The session owns one ApiClient backed by the F03 Moshi instance, build-specific URL, Retrofit, OkHttp and origin-scoped memory cookie jar. An unset release URL yields NetworkError.Unconfigured on a request. Home and appearance work offline.

M2 and M3 declare relative paths and Retrofit Call response types on their own interfaces. M1 wires repositories to the container's session. For example, given a catalog API and a booking API, repository entry points look like this:

```kotlin
suspend fun movie(id: Int) = session.read { service(MovieApi::class.java).detail(id) }
suspend fun purchase(request: BookingRequest) =
    session.write { service(BookingApi::class.java).create(request) }
```

Return a new Call from each lambda. The session executes it on Dispatchers.IO under a coroutine mutex. This serializes reads and writes for the MVP so late responses cannot restore a previous user's cookie. Cancellation while waiting prevents dispatch. An already submitted operation finishes its cookie and identity transition before releasing the lock. Keep checkout disabled while submitting. Reconcile ambiguous purchases and cancellations from history, ticket detail and inventory. The client disables connection retry and redirects and marks write bodies one-shot.

Use session.register, login, me and logout for identity changes and session.health for the public status check. Login stores the returned identity and drops the anonymous token. The next write obtains its own header name and token under the same lock. Logout accepts an empty success and drops all session data. A confirmed AUTHENTICATION_REQUIRED clears identity. INVALID_CREDENTIALS remains form feedback. A failed write discards cached CSRF. For an authenticated write returning 403, a read-only identity check can confirm expiry. The caller receives the original write error. No HTTP request or response logger is installed.

Catch NetworkFailure in the repository or ViewModel. Branch on error type and Http.status / Http.body?.code for field validation, payment failure, unauthorized access, conflicts and availability. The client replaces server prose with neutral messages. Field names support local validation feedback. A malformed error envelope still carries its HTTP status. Connection, timeout, invalid success payload and missing endpoint are distinct states. Allow coroutine cancellation to propagate.

### Destination contracts

| Route | Access and handoff |
| --- | --- |
| home | Public Home and entry to M2 browsing |
| login, register | Public M1 authentication screens |
| movies/{movieId}, movies/{movieId}/showtimes | Public M2 screens, built with Destination.Movie.withId or Destination.Showtimes.withId |
| booking/{showtimeId} | Customer graph entered through BookingFlow.start(showtimeId) from M2 |
| seats, checkout | M3 children of the booking graph. Seats is its start destination |
| success/{bookingId}, tickets/{bookingId} | Customer M3 screens, built with Destination.Success.withId or Destination.Ticket.withId |
| tickets, profile | Customer tabs for M3 history and M1 profile |

Use positive Int IDs and NavType.IntType arguments. The existing build has no serialization compiler plugin. All route templates and builders live in navigation/Destination.kt. M1 replaces each placeholder with the owner's route composable and passes navigation callbacks. Owners inject dependencies with Lifecycle ViewModel factories and collect state at the route.

Both booking screens use the parent entry from nav.getBackStackEntry(BookingFlow.route). Its arguments supply showtimeId. M3 stores the selected IDs as an IntArray under BookingFlow.selectedSeatIds in that entry's SavedStateHandle. Revalidate restored IDs against inventory, derive totals from current data and replace the draft graph with Success after confirmation. Leaving the graph discards the draft. Only bookingId travels to Success and Detail.

M3's graph-scoped ViewModel owns the simulated payment choice and checkout state (editing, submitting, confirmed with bookingId, rejected, or outcome unknown). Set submitting before dispatch and accept one submission at a time. Persist an unresolved-submission flag in the parent SavedStateHandle before sending. On restoration or a lost response, enter outcome unknown and reconcile with history and inventory. Clear the flag on a definitive result. Restoring the screen never triggers a purchase.

The shell guards every Customer destination and redirects a guest to Login. It recreates the controller at Customer identity changes, returning to Home and discarding private back stacks and drafts. The server remains responsible for authorization. Only Home, My Tickets and Profile display bottom navigation. Tabs use single-top navigation and save/restore their stacks. F05 supplies login and role feedback, including ending mobile sessions for web-only roles.

### F05 authentication and profile

The container injects its single SessionManager into AuthRepository. Login, Register and Profile use destination-scoped Lifecycle ViewModels. The shell observes the repository's session identity and rebuilds its navigation controller when the Customer changes. Registration returns to Login with a success message. Password fields keep their contents in composition memory and are cleared when the form leaves composition or the Activity is recreated.

SessionManager checks the returned roles while it still owns the session mutex. A web-only identity is never published. The manager attempts logout with fresh CSRF and clears local cookies and identity even if the server cannot confirm logout. An ambiguous login discards local credentials. An unconfirmed Customer logout reports an error and offers a read-only session check through me. A confirmed expiry clears private navigation. Profile displays only the verified userId, username and roles, and writes appearance changes through PreferencesRepository.

### Appearance and controls

PreferencesRepository stores one appearance selection in Preferences DataStore. Dark is the initial and unknown-value fallback. System follows the device. Appearance in the shell applies the choice across all routes. Use MaterialTheme.colorScheme, typography and shapes, with CinemaSpacing for 8 dp gaps, 16 dp groups, 24 dp screen padding and 48 dp touch targets. The shared ui/components package supplies CineBookTopAppBar, PrimaryButton, LoadingContent, ErrorContent, EmptyContent, ConfirmDialog and CineBookFormField with a masked password option. Wire retry only to repeatable reads.

## I04.1 production navigation

AppContainer constructs MovieRepository, ShowtimeRepository and BookingRepository with its existing SessionManager. Home, Movie Detail and Showtime Selection use the reviewed catalog routes and their destination-scoped factories. Guests can browse and select a screening. Entering Seats without a CUSTOMER identity opens Login before any inventory request. Login, registration, Profile, appearance, logout and the identity-keyed shell retain their F05 behavior.

The booking graph carries a positive Int showtimeId. Both child destinations resolve BookingViewModel from the same parent back-stack entry and use its savedStateHandle, including the graph arguments. Seat IDs, payment choice and recovery markers belong to that draft. Checkout and the toolbar consult the same model. Back is available while editing or after a definitive rejection. During submission, reconciliation or an unknown outcome, system Back, toolbar Back and Back to seats leave checkout in place. Bottom tabs are absent there. **Check booking status** invokes the existing read-only reconciliation. Restoring the screen never submits a purchase.

On confirmation, only the current checkout entry can forward the server bookingId to Success. The navigation operation removes the entire draft graph. Success reads the owned booking by ID and opens My Tickets or Ticket Detail. My Tickets has its own destination ViewModel with search, pagination and refresh. Returning to a previously visited history entry refreshes its submitted query. Ticket Detail uses the destination's bookingId and SavedStateHandle for cancellation. Toolbar, system and screen Back keep the entry active during submission and while its outcome is unknown. The status check reads the booking and refund postings. Entering the seat map again creates a new graph and reads inventory for the selected screening.

Expiry or logout discards the private stack and saved tabs. After process death the in-memory session is lost too. An interrupted purchase can still have succeeded on the server even when its local reconciliation markers are gone. Sign in as the **same Customer**, open My Tickets, refresh and compare the movie, screening time and recent booking IDs. If history is inconclusive, check again later and seek confirmation before making another purchase. There is no idempotency key or automatic replacement submission.
