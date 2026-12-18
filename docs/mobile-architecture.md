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
| data/remote, data/repository | M1 owns shared errors and the future session client. Each feature owner supplies their own Retrofit interface and suspend repository functions. |
| data/local, di | M1 owns preferences and application-scoped dependency construction. |
| ui/auth, ui/profile, ui/components, ui/theme, navigation | M1 owns auth/profile, reusable UI, theme and the navigation graph. |
| ui/home, ui/movie, ui/showtime | M2 owns browsing, search, movie detail and showtime selection. |
| ui/booking, ui/tickets | M3 owns inventory, checkout, confirmation, history, detail and cancellation. |

The manifest registers CineBookApplication. Its lazy AppContainer owns the configured API base URL and one Moshi instance with KotlinJsonAdapterFactory. F04 can construct the Retrofit converter with this Moshi instance and share one session-aware client. At a navigation destination, use the Lifecycle `viewModelFactory { initializer { … } }` API to pass dependencies from the container into a ViewModel constructor. Give screen composables state and event callbacks. Keep Activity and View references out of the container and ViewModels.

Compose screen → ViewModel → feature repository → Retrofit → shared OkHttp client → Spring MVC → JDBC → SQL Server. Use suspend functions for requests. Each ViewModel launches work in viewModelScope and exposes immutable StateFlow for rendering with lifecycle-aware collection. Screen callbacks express user actions. The application container constructs shared dependencies once and supplies repositories through ViewModel factories.

Define a feature-specific immutable UiState data class. Represent initial loading, successful content, a successful empty list, and failure explicitly. A refresh can retain existing content and track progress separately. Keep MutableStateFlow private, expose asStateFlow(), launch work from event handlers in viewModelScope, and collect with collectAsStateWithLifecycle() at the route. Preserve coroutine cancellation when mapping failures. A retry is an explicit user event for operations that can safely be repeated.

Shared wire types mirror Java record names and JSON types: IdentityDto contains userId, username and roles. CsrfDto contains headerName and token and redacts its token in string output. ApiErrorDto accepts absent or null fieldErrors. PageDto uses Int for page/size and Long for counts, covering both cinema and booking responses. NetworkError distinguishes an HTTP status with an optional decoded error body, a connection failure and an invalid response. Map these to user-facing messages in the feature. Keep formatted times, selected seats, loading flags and image placeholders in presentation models. MovieResponse has no image URL, description or trailer.

Navigation Compose passes movieId, showtimeId or bookingId across feature boundaries. Keep chosen seat IDs in a checkout-scoped ViewModel. After state restoration, reload by ID and validate selection before submission. M1 registers routes. M2 emits the selected showtimeId. M3 reports the confirmed bookingId. A single auth state controls protected destinations and clears user-specific data at logout.

Declare dependency coordinates and versions in gradle/libs.versions.toml and consume aliases in app/build.gradle.kts. The existing BOM supplies Material 3 and Compose UI tests. The catalog also provides Navigation Compose, Lifecycle ViewModel/Runtime Compose, Android coroutines, Retrofit with its Moshi converter, OkHttp, Preferences DataStore and Coil Compose. Unit tests use JUnit 4. Use Coil when an image source exists. The starter greeting remains the entry screen through F03.

The main manifest grants INTERNET. Debug defaults to `http://10.0.2.2:8080/api/`. Override via the Gradle property `cinebook.debugApiUrl`, for example in the user's Gradle properties. Use a trailing slash. Debug permits HTTP only to the emulator host alias and loopback. For a USB device use `adb reverse tcp:8080 tcp:8080` and `http://127.0.0.1:8080/api/`. For LAN HTTP, add the specific development host to the debug XML and set the debug URL. Release uses the main cleartext-denying XML and accepts an optional HTTPS `cinebook.releaseApiUrl`. The release URL is null until an endpoint is supplied. F04 should handle an unconfigured endpoint before constructing Retrofit.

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
