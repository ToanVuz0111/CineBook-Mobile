# Customer feature integration contracts

F01–F05 supply the session, auth screens, shell, route templates, preferences and shared controls. The feature routes, ViewModels and repositories below are **delivery contracts for C01–C07 and B01–B09**. M1 wires them into the existing shell after review.

## Ownership and independent development

Paths below are relative to `com.cinebook.mobile`. Mirror feature packages under test and androidTest.

| Owner | Files to own | Deliverable |
| --- | --- | --- |
| M1 · feature/integration | CineBookApplication, di/AppContainer, shared data/remote (SessionManager, ApiClient, cookie jar, NetworkError), data/model/SharedDtos, data/local, navigation/{CineBookShell,Destination}, ui/{auth,profile,components,theme}, auth repository, Gradle and manifest | I01–I08, session lifecycle, shared controls, factories and final wiring |
| M2 · feature/movie-catalog | Separate movie/showtime files in data/{model,remote,repository}, ui/{home,movie,showtime} and matching tests | C01–C07, guest Home/search, movie detail and screening selection |
| M3 · feature/booking-tickets | Separate inventory, booking and ticket files in data/{model,remote,repository}, ui/{booking,tickets} and matching tests | B01–B09, seat selection, checkout, confirmation, history, ticket detail and cancellation |

Keep owner-specific DTOs and APIs in separate files. Request shared routes, dependencies, server changes and container construction from M1 with the required signature and acceptance case. To develop in parallel, render a state-and-callback screen with sample state in a feature Preview, or use a Compose test rule with `setContent { CineBookTheme { … } }` and assert which ID the callback emits. Inject a fake repository for ViewModel tests. M3 can additionally load the [verified screening](mobile-team-onboarding.md#verified-fixtures-and-renewal) by ID in a feature test. Keep test hosts out of the production shell.

## Wire contract

Use Retrofit paths relative to a base ending in `/api/`. IDs are positive JSON Ints. GETs have no body. Only the queries shown are accepted by these mobile contracts. Success is 200 unless indicated. This table maps the existing wire records to Customer behavior. [Movie controller](../backend/src/main/java/com/cinebook/cinema/MovieController.java) · [Showtime controller](../backend/src/main/java/com/cinebook/cinema/ShowtimeController.java) · [Booking controller](../backend/src/main/java/com/cinebook/booking/BookingController.java) · [Access rules](../backend/src/main/java/com/cinebook/config/SecurityConfig.java)

| Method and relative path | Access | Optional query / body | Success | Specific failure handling |
| --- | --- | --- | --- | --- |
| GET movies | Public | page, size, search (title), status ACTIVE or INACTIVE. Send ACTIVE for Home. Omitted status includes both. | `Page<Movie>` | 400 invalid query, correct filters |
| GET movies/{id} | Public | — | Movie | 404 MOVIE_NOT_FOUND, return to browse |
| GET genres | Public | — | Genre[] | Service failure, offer read retry |
| GET showtimes | Public | movieId, roomId, date (YYYY-MM-DD cinema day), status SCHEDULED (default), CANCELLED or ALL | Showtime[] in start order | 400 invalid filters. Empty array is a successful day search. |
| GET showtimes/{id} | Public | — | Showtime | 404 SHOWTIME_NOT_FOUND, choose another screening |
| GET showtimes/{id}/seats | Public API, Customer route | — | Inventory | 404 missing show, 409 SHOWTIME_CANCELLED. Started shows can return all seats unavailable. |
| POST bookings | CUSTOMER, CSRF | JSON showtimeId Int, seatIds nonempty array of distinct positive Ints, paymentOutcome string SUCCESS or FAILURE | 201 Confirmation | 400 INVALID_SEAT_SELECTION or PAYMENT_FAILED, show rejection. 409 SEAT_UNAVAILABLE, refresh inventory. SHOWTIME_STARTED/CANCELLED (409) or SHOWTIME_NOT_FOUND (404), choose another show. |
| GET bookings/me | CUSTOMER | page, size, search (movie title) | `Page<Summary>`, newest first | 400 invalid query, correct inputs |
| GET bookings/{id} | Owning Customer (backend also permits staff/admin) | — | Detail | 403 ACCESS_DENIED or 404 BOOKING_NOT_FOUND, leave private detail |
| POST bookings/{id}/cancel | Owning Customer, CSRF | No body | Refund | 403 foreign, 404 missing. For 409 BOOKING_ALREADY_CANCELLED or CANCELLATION_DEADLINE_PASSED, refresh detail/history and explain current eligibility. |

Both page formats carry items array, page and size Int, totalElements Long and totalPages (Java int for movies, long for history). Decode both with `PageDto<T>`. Page starts at 0, size defaults to 20 (1–100), search is optional up to 200 characters. Reset page on query changes and discard stale search responses.

| Record | JSON fields and types |
| --- | --- |
| Genre | genreId Int, genreName String |
| Movie | movieId Int, title String, durationMinutes Int, releaseDate nullable ISO date string, genres String[], status String |
| Showtime | showtimeId, movieId, roomId Int; startTime, endTime ISO offset strings; standardPrice, vipPrice Long; status String |
| Inventory / Seat | showtimeId Int, seats Seat[]; each seat has seatId Int, seatCode String, seatType String, price Long, available Boolean |
| Ticket | ticketId Int, seatCode String, price Long |
| Confirmation | bookingId Int, showtimeId Int, status String, totalAmount Long, tickets Ticket[] |
| Summary | bookingId Int, showtimeId Int, movieTitle String, startTime and bookedUtc ISO instant strings, status String, totalAmount Long |
| Detail / Posting | booking Summary, tickets Ticket[], payments Posting[]; each posting has paymentType String, paymentStatus String, amount Long, transactionUtc ISO instant string |
| Refund | bookingId Int, status String, refundAmount Long |

Use the record names and JSON examples in the existing backend sources. The mobile wire types only need the fields above. [Cinema records](../backend/src/main/java/com/cinebook/cinema/CinemaDtos.java) · [Showtime records](../backend/src/main/java/com/cinebook/cinema/ShowtimeDtos.java) · [Booking records](../backend/src/main/java/com/cinebook/booking/BookingDtos.java) · [REST examples and error codes](api-contract.md)

## Session and presentation state

Accept the application-scoped SessionManager in each repository constructor. Each Retrofit interface returns a **fresh Call<T>** from inside the session lambda. M1 constructs repositories with AppContainer.session and injects them into Lifecycle ViewModel factories.

```kotlin
suspend fun movie(id: Int) = session.read { service(MovieApi::class.java).detail(id) }
suspend fun book(input: BookingRequest) = session.write { service(BookingApi::class.java).create(input) }
```

Use session.write for cancellation too. SessionManager owns Retrofit, cookies, CSRF and identity. Catch NetworkFailure, inspect NetworkError, propagate coroutine cancellation. ViewModels expose immutable StateFlow with loading, content, empty and error states. Collect with collectAsStateWithLifecycle at the route. Provide explicit safe read retry on connection failure, timeout or HTTP 503 SERVICE_UNAVAILABLE. Keep Unconfigured and InvalidResponse distinguishable. For HTTP 500 show an operation failure. Render neutral local text from status and optional body.code/fieldErrors. For 400 VALIDATION_ERROR correct input, for protected 401 AUTHENTICATION_REQUIRED allow the shared session reset, and for 403 preserve a valid session. The session may check identity after a rejected write. Never replay purchase or cancellation automatically, including after CSRF refresh. [Session lifecycle](mobile-architecture.md#session-lifecycle)

## Navigation and booking draft

These proposed composable parameter lists omit the injected ViewModel for brevity. Use `() -> Unit` for actions and `(Int) -> Unit` for ID events. The shell supplies callbacks and retains its NavController.

| Feature route | Callback consumed by M1 |
| --- | --- |
| HomeRoute(onMovieSelected) including search | movieId → Destination.Movie.withId(movieId) |
| MovieDetailRoute(movieId, onShowtimes, onBack) | movieId → Destination.Showtimes.withId(movieId) |
| ShowtimeRoute(movieId, onSelectShowtime, onBack) | showtimeId → BookingFlow.start(showtimeId) |
| SeatRoute(bookingViewModel, onContinueCheckout, onBack) | () → Destination.Checkout, same graph entry |
| CheckoutRoute(bookingViewModel, onBookingConfirmed, onBack) | confirmed bookingId → Destination.Success.withId(bookingId), remove draft graph |
| BookingSuccessRoute(bookingId, onTicketSelected, onMyTickets) | bookingId → Destination.Ticket.withId(bookingId), or () → Tickets |
| MyTicketsRoute(onTicketSelected) / TicketDetailRoute(bookingId, onBack) | bookingId → Destination.Ticket.withId(bookingId); onBack pops |

Browsing stays public. Seats, checkout, success, tickets and Profile require a Customer. Keep Home/My Tickets/Profile tab behavior, F05 Login/Register/Profile, and the existing shell reset on identity changes. Drop account-specific data and drafts on reset. [Implemented destination templates](../app/src/main/java/com/cinebook/mobile/navigation/Destination.kt)

M1 supplies both booking routes the same M3 ViewModel scoped to the parent `nav.getBackStackEntry(BookingFlow.route)`. Initialize showtimeId from parent arguments. Use its SavedStateHandle for the non-sensitive draft (selected IDs as IntArray under BookingFlow.selectedSeatIds, payment choice, pending-outcome marker and confirmed ID as applicable). Reload inventory after restoration, discard unavailable IDs and recalculate estimated total in Long VND. The ViewModel owns inventory, selection, estimate, simulated outcome, submitting/rejected/confirmed state and outcome unknown.

Set the unresolved marker before dispatch, disable duplicate taps and record the returned bookingId on definitive confirmation. On restoration with an unresolved write or after a lost response, show outcome unknown. Read history, detail and inventory to reconcile before allowing a deliberate new decision. Apply the same rule to cancellation using the known bookingId. An inconclusive read leaves the outcome unresolved. Server results decide availability, ownership, price, payment outcome, eligibility and refund.

## Shared UI and acceptance

Use CineBookTheme with Dark (default), Light or System from DataStore. Use Material 3 primary/onPrimary for actions, surface/onSurface for content, error roles for failures and matching container/content pairs. Use the existing 30 sp serif headline, 22 sp title, 16 sp body, 14 sp label and 8/16/24 dp shapes through MaterialTheme. CinemaSpacing supplies 8 dp gaps, 16 dp groups, 24 dp margins and 48 dp minimum touch targets. Use CineBookTopAppBar, PrimaryButton, LoadingContent, ErrorContent, EmptyContent, ConfirmDialog and CineBookFormField. [Theme and controls](mobile-architecture.md#appearance-and-controls)

Movie cards show title, duration and available genre/date text. Label rooms by roomId. Label seats with code, Standard/VIP, price and available/selected/unavailable semantics. Disable unavailable seats. Display confirmed/cancelled status in text alongside color. Give icon actions accessible names, support scaled text and test both light and dark contrast. Format integer VND with vi-VN digit grouping and a space plus ₫ (e.g. 185.000 ₫), zero decimal places. Parse timestamps with their offset, compare instants and display in Asia/Ho_Chi_Minh as dd/MM/yyyy HH:mm (24-hour). A release date stays a calendar date.

Each task is done when its owner delivers the assigned behavior, checks matching success/empty/error and boundary cases from the test plan, reviews the diff and supplies branch/SHA, results, blockers and callback/fixture evidence. I01 requires branch, setup, fixture and build evidence. I02 requires reviewed ownership, wire records, navigation, draft and UI contracts. C tasks demonstrate the selected IDs with guest access. B tasks demonstrate isolated state and server results, including single submission for writes. M1 reviews each handoff, wires dependencies and navigation on integration, tests the combined journey and advances reviewed changes to main. Feature owners incorporate reviewed shared changes without rewriting others' work. [Task sequence](mobile-project-plan.md) · [Verification matrix](mobile-test-plan.md)
