# Member 3 — Booking & Tickets Workflow

This is the working checklist for Member 3 (M3), aligned with [CineBook Mobile.md](../CineBook%20Mobile.md), [AGENTS.md](../AGENTS.md), the [mobile integration contracts](./mobile-integration-contracts.md), [mobile architecture](./mobile-architecture.md), and the [mobile test plan](./mobile-test-plan.md).

## Mission and boundaries

- **Owner:** Member 3
- **Branch:** `feature/booking-tickets`
- **Scope:** B01–B09: seat inventory, booking and ticket data layer, seat selection, checkout, simulated payment, success, customer history, ticket detail, cancellation and tests.
- **Do not own:** shared navigation graph and route registration, `AppContainer`, `SessionManager`/`ApiClient`, shared DTOs/errors, Gradle/manifest, backend authorization/pricing/refund logic, or SQL. Request shared changes from Member 1 with the exact signature and acceptance case.
- **Rules:** Kotlin, Compose Material 3, MVVM, immutable `StateFlow`, coroutines, constructor injection, Lifecycle ViewModel factories. Writes go through `SessionManager.write`; reads go through `SessionManager.read`. Keep VND in integer `Long`. The server is authoritative for seat availability, price, booking outcome, ownership, cancellation eligibility and refund.
- **Do not add:** a payment gateway, local booking database, QR check-in, duplicated server business rules, or automatic replay of booking/cancellation requests.

## Starting point and workflow

At implementation start, local `main` was clean at `49a688e`; remote `feature/booking-tickets` pointed at the reviewed foundation merge (`44eae60`). B01–B04 were delivered at `50b5712`, recovery hardening followed at `8ba5f30`, B05–B06 landed at `e980a92`, and the B05/B06 review fixes at `226152c` on `feature/booking-tickets`; B07–B09 are the current uncommitted follow-up on top of that checkpoint. Do not push without an explicit request. Never force-push or discard branch commits. Follow the branch handoff guidance in [mobile-team-onboarding.md](./mobile-team-onboarding.md).

Keep commits scoped to M3-owned files. Do not edit M1-owned shared files to make a local preview work; use a feature preview or test host. M2 hands off a positive `showtimeId`; M1 owns official route wiring. Ask M1 to integrate the completed feature and run combined-build checks. Commit/push only when explicitly requested. After any scripted file edit (shell rewrite/rename), re-scan the touched files for BOM and mojibake before committing: a PowerShell `Set-Content` pass double-encoded non-ASCII literals and added a UTF-8 BOM in `BookingScreens.kt`, which the B05/B06 review caught; prefer editor-level replacements over byte-rewrites of source files.

## Phases and task tracker

Statuses below reflect implementation and verification separately. A written test is not a passing test. Change a task to **In progress**, **Blocked** (with cause), or **Done** only as evidence warrants; record the commit/SHA and checks that actually ran beside the task.

### Phase 0 — Baseline and safe test setup

- [x] Confirm `git status`, current branch, upstream and branch-only commits; preserve any existing work.
- [x] Read the source brief, requirements, integration contract, architecture, test plan and database fixture guide.
- [x] Confirm Android SDK 37 and an API 37 emulator are available.
- [x] Run the checks with JDK 25 as required by the test plan; validated on 2026-12-20 with `C:\Program Files\Java\jdk-25` (an earlier Gradle daemon picked a broken extension JRE and was stopped first).
- [ ] Confirm backend reachability and `CineBook_Mobile_Test` health before any write.
- [ ] Identify a future scheduled showtime and available seats from live reads; do not assume documented fixture IDs remain valid.
- [ ] Obtain two disposable Customer identities for contention/ownership checks; only share a backend/database for the concurrency test.
- **Exit:** agreed feature branch is based on the reviewed foundation; test target is positively identified as isolated; no secrets or auth material are added to source/evidence.

**Current status:** Android SDK API 37 and `Medium_Phone_API_37.0` are available; validation uses process-local `ANDROID_HOME` pointing at the user SDK and does not create `local.properties`. B01–B06 checks have run on JDK 25 and the API 37 emulator. No backend/database writes or live fixture checks have been performed for B05/B06; disposable booking evidence is still pending a live run.

### Phase 1 — B01: Booking Data Layer (estimate 1–2h)

- [x] Add M3-owned DTO files under `data/model/` for inventory/seat, booking request/confirmation, paged history/summary, detail/tickets/payments, and refund.
- [x] Match the server JSON fields and types in the integration contract. Use `Int` IDs, `Long` amounts, nullable fields only where the response allows them, and shared `PageDto<T>` for history.
- [x] Add a feature Retrofit interface in `data/remote/BookingApi.kt` with relative paths and fresh `Call<T>` methods for:
  - `GET showtimes/{id}/seats`
  - `POST bookings`
  - `GET bookings/me?page=&size=&search=`
  - `GET bookings/{id}`
  - `POST bookings/{id}/cancel`
- [x] Add `BookingRepository` using the injected shared `SessionManager`; construct the Retrofit service inside each `session.read { ... }` / `session.write { ... }` lambda. Do not create another Retrofit/OkHttp client.
- [x] Preserve `NetworkFailure`/`NetworkError`, HTTP status and error code; do not swallow coroutine cancellation or return fake success.
- [x] Add focused JSON/repository tests for inventory, booking/detail/history/refund shapes, page metadata and error mapping.
- [x] Run the focused DTO/repository tests and compile check.
- **Status:** implementation and test source are present; assemble, JVM unit tests and lint passed on JDK 21.0.11. JDK 25 validation remains outstanding.
- **Exit:** DTOs decode actual backend-shaped examples; every operation uses the shared session client; tests cover representative success and failure cases.

### Phase 2 — B02/B03: Seat selection and checkout state (estimate 4–6h)

- [x] Create feature UI state with explicit loading/content/empty/error states, inventory, selected `seatId`s, estimate, submission state and operation error.
- [x] Render seats from server-provided `seatCode`, `seatType`, `price`, and `available`. The API has no physical coordinates; render a labeled accessible grid, not invented seat metadata.
- [x] Permit selection only for available seats; prevent duplicate IDs; update an integer-VND estimate from current inventory. Selecting a seat does not create a booking.
- [x] Implement `BookingViewModel` with a `SavedStateHandle` constructor contract for M1 to scope to the parent `BookingFlow.route` entry and supply the graph `showtimeId`.
- [x] Save non-sensitive selection, payment choice, unresolved-write marker, pending seat codes/time and confirmed booking ID. Do not persist credentials, cookies, CSRF, or payment secrets.
- [x] On inventory refresh or restoration, reload seats, discard IDs no longer available, recompute estimate from current server prices and explain selection changes.
- [x] Checkout shows selected seat codes, quantity, per-seat prices, estimate and simulated `SUCCESS`/`FAILURE`; the estimate is separate from the server total.
- [x] Add instrumentation test source for restoration, unavailable seats, duplicate submission, and outcome reconciliation.
- [x] Run the ViewModel tests on an Android device/emulator.
- [ ] Wire the graph-scoped factory through official navigation with M1.
- **Status:** ViewModel instrumentation tests passed on API 37. Official route integration remains pending.
- **Exit:** one graph-scoped draft is shared and safely restored/revalidated; no booking write occurs before explicit confirmation.

### Phase 3 — B04: Single-submit booking transaction (estimate 2–3h)

- [x] Before sending, transition to submitting, persist an unresolved-outcome marker and prevent repeated confirmation with a mutex and state guard.
- [x] Send `POST bookings` with `showtimeId`, distinct positive `seatIds` and simulated `paymentOutcome`; do not send account ID or client-calculated prices.
- [x] On confirmed response, retain the server booking ID, status, total and tickets without recalculating the total. Preserve the booking ID if the graph is restored before M1 navigates away.
- [x] Handle definitive payment/seat/showtime errors and refresh inventory when the server says the selection may be stale.
- [x] On connection loss, timeout, malformed success or uncertain server error, enter **Outcome unknown**. Never automatically replay the POST.
- [x] Capture recent same-showtime booking IDs before dispatch and exclude them from recovery matches, so an older booking inside the clock-skew window is not attributed to this attempt.
- [x] Accept a recovery match only when exactly one new history/detail record has matching showtime and seat codes and both records report `CONFIRMED`; cancelled, mismatched and multiple results remain unknown.
- [x] Keep the unresolved marker when history has no match even if inventory reports seats available. Inventory/history reads alone cannot prove a timed-out server write has finished; do not enable another booking attempt.
- [x] Preserve the selected simulated payment outcome and seat draft after a definitive rejection and process recreation.
- [x] Add instrumentation test source for rapid confirmation, cancelled/prior bookings, multiple matches, delayed completion, inconclusive reads, payment failure, stale-seat conflict, session expiry, saved-state restoration and no-resubmit behavior.
- [x] Run B04 tests, including payment failure and session-expiry cases, on an Android SDK/device.
- **Status:** B04 recovery tests passed on API 37, including cancelled/prior bookings, delayed completion, ambiguous matches, payment failure, session expiry, duplicate confirmation and saved-state recreation. The Android instrumentation report has 0 failures and 2 skipped opt-in integration tests. No server idempotency key or booking-attempt status endpoint exists in the current contract; an inconclusive write must remain blocked from retry until M1 coordinates a server-side resolution contract. B05 Success UI landed separately in Phase 3.5; official navigation wiring remains with M1.

### M1 integration request — preserve unresolved booking state

- M1 must not let toolbar Back, system Back, tab/navigation actions or an auth-driven graph reset pop the parent `BookingFlow` entry while submission is `Submitting`, `Reconciling` or `OutcomeUnknown`. The checkout callback already disables its own Back action in these states, but the shared shell owns the toolbar and system Back handling.
- If product behavior must allow leaving the flow, `SavedStateHandle` on a graph entry is not sufficient after that entry is removed. M1 must coordinate an account-scoped durable pending-attempt record and require reconciliation before a new booking can start. Do not store credentials, cookies or CSRF data.
- After a definitive confirmation, M1 may navigate to Success with the returned `bookingId` and remove the booking draft graph. Do not make shared navigation changes from the M3 branch.

### M1 integration request — B05/B06 route wiring and container entry points

- Construct one `BookingRepository(container.session)` (for example `val bookings: BookingDataSource` in `AppContainer`) so the shared session remains the only network owner. M3 repositories already accept the `BookingDataSource` constructor contract.
- Wire `Destination.Success` (arg key `bookingId`) with a destination-scoped `viewModelFactory { initializer { BookingSuccessViewModel(destinationEntry.savedStateHandle, container.bookings) } }`. Collect `state` with `collectAsStateWithLifecycle()` and pass `BookingSuccessScreen(state, onRetry = model::retry, onOpenTicketDetail = { id -> nav.navigate(Destination.Ticket.withId(id)) }, onOpenMyTickets = { nav.navigate(Destination.Tickets.route) })`. Replace the Success placeholder graph entry, do not stack Success inside `BookingFlow` — confirmation must remove the draft graph.
- Wire the `Destination.Tickets` tab with `TicketsViewModel(entry.savedStateHandle, container.bookings)` and `MyTicketsScreen(state, onQueryChange = model::setQuery, onSubmitSearch = model::submitSearch, onLoadMore = model::loadMore, onRefresh = model::refresh, onBookingSelected = { id -> nav.navigate(Destination.Ticket.withId(id)) })`. The ViewModel persists only the search query under key `ticketsSearchQuery`; account data is never cached beyond the destination scope, so the existing identity-keyed shell reset clears it.
- Seat/Checkout wiring is unchanged from the B02–B04 handoff: one graph-scoped `BookingViewModel(parentEntry.savedStateHandle, container.bookings)` shared by both children of `BookingFlow.route`.

### Phase 3.5 — B05: Booking success screen (estimate 1–2h)

- [x] Add a destination-scoped `BookingSuccessViewModel(SavedStateHandle, BookingDataSource)` that reads the positive `bookingId` nav argument (key `bookingId`) and loads `GET bookings/{id}` through the shared booking repository.
- [x] Render the server's own booking detail only: ticket seat codes with server ticket prices, the server `totalAmount` total, status text next to the raw server status, movie title and showtime time formatted in Asia/Ho_Chi_Minh. Never recompute the total client-side.
- [x] Provide explicit loading, failed and content states; a failed read offers an explicit retry because detail reads are repeatable. Booking and payment writes are never replayed from this screen.
- [x] Map 403 `ACCESS_DENIED` and 404 `BOOKING_NOT_FOUND` to a neutral "not available for your account" message without caching or echoing private detail content; keep `bookingId` visible so the Customer can still reach history.
- [x] Expose the confirmed `bookingId` for M1 wiring: `onOpenTicketDetail(bookingId)` → `Destination.Ticket.withId(bookingId)` and `onOpenMyTickets()` → `Destination.Tickets`.
- [x] Share one M3 presentation-format helper (`cinemaMoney`, `parseServerInstant`, `formatCinemaDateTime`, `bookingStatusText`) between booking and ticket screens; seat/checkout screens now use it too.
- [x] Add instrumentation tests for server prices/total/bookingId, safe-read retry after a connection failure, and neutral 403/404 ownership denials.
- [x] Review fix: the headline is state-aware (`successHeadline`) — "Loading your booking", "Booking unavailable" for denied/missing detail, "Booking confirmed" only for server `CONFIRMED`, "Booking cancelled" for `CANCELLED`, neutral "Booking status" otherwise; cancelled content explains that tickets are no longer valid and the total label is neutral "Total (server)" so it is never wrong for denied or cancelled rows. Covered by JVM `BookingSuccessStateTest`.
- **Status:** implemented and verified on API 37; official route registration remains with M1 (I04). `BookingSuccessViewModelTest`: 3/3 passed; `BookingSuccessStateTest`: 1/1 passed.
- **Exit:** Success shows only server-decided values and the bookingId handoff is unambiguous for detail and history navigation.

### Phase 4 — B06/B07: History and ticket detail (estimate 3–5h)

- [x] Implement Customer history with `GET bookings/me`, newest-first server ordering, page/size handling, title search, page reset on query changes and stale-response protection.
- [x] Provide distinct loading, empty, retryable read error and populated states. Search is capped at 200 characters; page size must be within 1–100.
- [x] Display movie title, booking ID, showtime in `Asia/Ho_Chi_Minh`, total in VND, status and a clear detail action.
- [x] Implement detail by booking ID; show booking, tickets (ticket ID, seat code, price) and payment/refund postings once each. No QR feature. (`TicketDetailViewModel` + `TicketDetailScreen`: destination-scoped read of `GET bookings/{id}`; booking summary fields, per-ticket `ticketId/seatCode/price`, and each `PaymentPostingDto` rendered once with type/status text beside raw codes, amount in VND and `transactionUtc` in cinema time.)
- [x] Keep user-specific history/detail state scoped to current Customer and clear it when identity changes/logout. Do not share a process-wide booking cache across accounts. (B06: state lives only in the destination-scoped `TicketsViewModel`; the shell rebuilds navigation on identity change, so no account data survives a reset.)
- [x] Handle 403 `ACCESS_DENIED` and 404 `BOOKING_NOT_FOUND` without leaking cached private details; offer a safe return to history. (Detail reads map both codes to a neutral "not available for your account" message and remain explicitly retryable; My Tickets stays reachable through the screen's back action.)
- [x] Add tests for pagination/search, empty/error/retry, stale responses, detail mapping, payment/refund display, ownership error and account-state clearing. (B07-specific ownership/detail tests now delivered in `TicketDetailViewModelTest`.)
- [x] Review fix: superseding an in-flight pagination read (new search or refresh) now resets `loadingMore`/`refreshing` immediately at the newer request's entry, and the abandoned read is cancelled instead of queued behind a mutex, so subsequent `loadMore` calls stay usable. Regression tests cover search-during-loadMore and refresh-during-loadMore, including verifying the stale page append is discarded and paging resumes.
- [x] Review fix: appended history pages are deduplicated by `bookingId` (`distinctBy`) so a server page shift cannot render one booking twice; covered by a regression test with a repeated id in page 1.
- **Status:** B06 implemented and verified on API 37 (`TicketsViewModelTest`: 11/11). B07 implemented and verified on API 37 (`TicketDetailViewModelTest`: 9/9 — owned detail with tickets and payment/refund rows, neutral 403/404 with retry, and all cancellation cases below). Official `tickets` tab and `tickets/{bookingId}` route registration remains with M1 (I04).
- **Exit:** history and detail show server data for the signed-in Customer only and handle empty, network, unauthorized and missing-record cases.

### Phase 5 — B08: Cancellation and refund (estimate 2h)

- [x] Offer cancellation only for an owned `CONFIRMED` booking when the client estimate says at least 30 minutes remain; compare parsed instants, not formatted strings. (`TicketDetailViewModel` parses `startTime` with `parseServerInstant`, compares `Duration.between(clock(), start) >= 30 minutes` and exposes `canRequestCancel`; `clock` is constructor-injected so boundaries are deterministic in tests.)
- [x] Explain the expected refund and require explicit confirmation before the single `POST bookings/{id}/cancel`. (The shared `ConfirmDialog` states that the server decides eligibility and the refund amount and that the action cannot be undone; no refund amount is computed client-side.)
- [x] Disable repeat taps and never automatically replay cancellation. Treat a lost response as unknown; reconcile detail/history before enabling another deliberate action. (State guard accepts only `AwaitingConfirmation` → one POST; a connection loss/timeout/malformed response sets `CancelState.OutcomeUnknown` with the unresolved flag persisted in SavedStateHandle; restoration re-enters unknown and blocks new writes until the read-only `reconcileUnknownCancel` resolves it from detail.)
- [x] Distinguish cancellation confirmation from refund confirmation. (`CANCELLED` detail confirms cancellation, but a refund amount is shown only when a `REFUND` posting has `paymentStatus == SUCCESS`; absent or failed refund postings show cancellation without claiming a refund. Old persisted refund values are cleared, and cancellation-only state survives SavedStateHandle restoration.)
- [x] Clear stale private detail after a definitive 403 `ACCESS_DENIED` cancel response. (The detail becomes unavailable, the cancellation window closes and `canRequestCancel` remains false.)
- [x] Recheck the 30-minute cutoff when opening confirmation and immediately before POST. (If the window closes while the confirmation dialog is open, reject locally without sending a cancel request; the backend remains authoritative.)
- [x] On success, display server refund amount/status and refresh detail, history and relevant inventory. (Success shows the server `RefundDto` amount/status in integer VND and reloads `GET bookings/{id}`; inventory refresh belongs to the seats route and history reloads through My Tickets, both documented for M1 wiring.)
- [x] On `BOOKING_ALREADY_CANCELLED`, `CANCELLATION_DEADLINE_PASSED`, 403/404 or a stale client clock, refresh or clear detail and present the safe state. (Both 409 codes and 404 trigger a detail reload; a 403 discards cached private detail.)
- [x] Add deterministic tests for cutoff, refund reconciliation, duplicate taps, definitive rejection and ambiguous response. (`TicketDetailViewModelTest`: exact cutoff and 31-to-29-minute dialog wait; double confirm sends one POST; successful refund refreshes detail; already-cancelled/deadline conflicts refresh state; unknown outcome with successful, missing or failed refund posting; later successful refund after a cancelled-only restore; 403 during unknown-outcome reconciliation hides detail without clearing the unresolved marker or replaying the POST.)
- **Status:** implemented and verified on API 37 as part of `TicketDetailViewModelTest` (14/14 after review fixes). Live server-side cutoff/eligibility and refund evidence (R10) remains BLOCKED pending an isolated backend; the client gates the offer but server decisions remain authoritative.
- **Exit:** cancellation is confirmed by the server, no client-side refund is calculated/applied, and history/detail reconcile after success or uncertainty.

### Phase 6 — B09: Verification and handoff (estimate 2–3h, plus fixes)

- [x] Run targeted Android unit tests and the relevant project test-plan cases; record actual command, outcome and any blocked environment dependency. (All local suites rerun on JDK 25 + API 37 emulator after B07/B08; live test-plan cases are BLOCKED without a backend, recorded below.)
- [ ] Verify a single-seat and multi-seat success, rapid repeated confirm, simulated payment failure, stale-seat conflict, history/detail, valid cancellation, late cancellation, foreign booking denial and unknown booking/cancel result against a live isolated backend. (Client behaviors are covered by deterministic fake-repository instrumentation suites — `BookingViewModelTest` 16/16, `BookingSuccessViewModelTest` 3/3, `TicketsViewModelTest` 11/11, `TicketDetailViewModelTest` 14/14 — but server-observed evidence is still pending.)
- [ ] Verify contention with two Customers sharing the same isolated backend/database: both load one available seat; only one booking succeeds; the other receives a conflict and refreshes. (Client-side stale-seat conflict handling is tested; the two-device live case needs the isolated backend plus two disposable identities.)
- [ ] Verify live cancellation refund and inventory reconciliation: after cancellation, confirm server booking status, successful refund posting/amount, and that cancelled seats are available again. (Fake-repository tests cover client handling only; server/database evidence requires the isolated backend and a disposable Customer.)
- [x] Verify process recreation with draft restoration, payment failure and an unresolved booking marker; neither path triggers a purchase automatically and the payment choice remains unchanged after a definitive rejection. (Covered by `BookingViewModelTest` restoration/payment-failure/unknown-outcome cases; B08 adds the same guarantee for the cancellation marker in `TicketDetailViewModelTest`.)
- [ ] Verify toolbar Back and system Back cannot discard a pending unresolved attempt; record the M1 integration result. (Blocked on the combined build: the shared shell owns toolbar/system Back; the request below stays open for M1's I04/I06 runs.)
- [x] Review `git status --short --untracked-files=all`, `git diff`, and `git diff --check`; confirm only M3-owned files are changed and no credentials, cookies, CSRF tokens, local settings, logs, or build outputs are staged. (Rechecked after B07/B08; a BOM/mojibake rescan of every touched source and this tracker also reports clean.)
- [x] Report B01–B09 status, branch/SHA, files/modules delivered, checks actually run, sanitized disposable fixture IDs/results, known limitations and any shared integration request to M1. (No live fixture IDs exist yet, so none are reported; limitations and M1 requests are listed in this tracker and on the branch PR.)
- **Status:** local verification for B01–B09 is complete; the remaining open bullets all require a running isolated backend (`CineBook_Mobile_Test`) plus disposable Customer identities, or M1's combined-build shell checks.
- **Exit:** required cases have pass/fail/blocked evidence, feature handoff is reviewable, and M1 can integrate without M3 editing shared routing/container code.

### M1 integration request — B07/B08 detail route wiring

- Wire `Destination.Ticket` (arg key `bookingId`) with a destination-scoped `viewModelFactory { initializer { TicketDetailViewModel(destinationEntry.savedStateHandle, container.bookings) } } }`; the third `clock: () -> Instant` constructor parameter defaults to `Instant.now()` and exists for deterministic boundary tests only.
- Collect `state` with `collectAsStateWithLifecycle()` and pass `TicketDetailScreen(state, onBack = { nav.popBackStack() }, onRetryDetail = model::retryDetail, onRequestCancel = model::promptCancel, onDismissCancel = model::dismissCancel, onConfirmCancel = model::confirmCancel, onCheckCancelStatus = model::reconcileUnknownCancel)`.
- Back from Ticket Detail should pop to My Tickets; the screen also exposes "Go to My Tickets" only through the existing Success screen, so no extra shared route is needed.
- Keep the previously requested guards unchanged: never pop the `BookingFlow` parent entry while submission is Submitting/Reconciling/OutcomeUnknown, and treat an unknown cancellation outcome as blocking another cancel attempt until reconciled (same rule the checkout flow already follows).

## Dependency map and parallel work

```text
Phase 0 -> B01 -> B02 -> B03 -> B04 -> B05
                    \             \
                     \             -> B06 (can start after B01)
                      -> B07 (can start after B01)
                           -> B08
B02 + B03 + B04 + B05 + B06 + B07 + B08 -> B09
```

B06 and the initial B07 implementation can proceed after B01 and in parallel with checkout UI, provided route wiring is done through callbacks/test hosts. B08 requires detail/context and cancellation API support. B09 is the integrated M3 acceptance gate.

## Cross-cutting acceptance rules

- Collect ViewModel state with `collectAsStateWithLifecycle()` at the route; pass state and callbacks to screens. Use immutable `StateFlow` publicly and keep mutable flows private.
- Keep time values as instants for comparisons and display in `Asia/Ho_Chi_Minh`; keep date-only values as dates. Keep all prices/totals in integer VND `Long`.
- Use existing `CineBookTheme`, shared controls and spacing. Make seat states/status understandable without color alone and maintain accessible labels/touch targets.
- Retry only safe reads automatically or by explicit user action. Booking and cancellation are non-idempotent: no automatic retry/replay.
- Keep authorization, ownership, inventory locking, pricing, payment simulation outcome and refund decisions on the server/SQL layer.
- Preserve the original REST/API documentation; if a contract mismatch is found, record evidence and ask M1 to coordinate a backend/shared change.

## Progress log

| Date | Task | Status | Branch/SHA | Checks actually run | Notes/blockers |
|---|---|---|---|---|---|
| 2026-12-19 | Planning baseline | Complete | `main` / `49a688e` | Read-only repo, ownership, contract and test-plan inspection | No implementation or tests run; M3 tasks remain not started. |
| 2026-12-19 | B01–B04 implementation | Implemented; verification blocked | `feature/booking-tickets` / `50b5712` | `.\gradlew.bat :app:compileDebugKotlin` attempted; stopped before compilation because Android SDK location is not configured | Added M3 DTO/API/repository, seat/checkout UI and ViewModel, one-submit/outcome-unknown handling, and focused test sources. No database or backend writes. |
| 2026-12-19 | Recovery hardening and local verification | Implemented; local checks passed | `feature/booking-tickets` / worktree based on `50b5712` | `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:connectedDebugAndroidTest`; `git diff --check` — passed. Instrumentation XML: 22 cases, 0 failures, 2 skipped; all 16 `BookingViewModelTest` cases passed. | Ran with JDK 21.0.11 and API 37 emulator; JDK 25 plan compliance is still pending. Backend/auth integration cases were skipped by opt-in. No live backend/database writes. No shared navigation/backend changes; `local.properties` was not created. |
| 2026-12-20 | B05 + B06 implementation and verification | Implemented; local checks passed on JDK 25 | `feature/booking-tickets` / worktree at `8ba5f30` plus uncommitted M3-scoped changes | With `JAVA_HOME=C:\Program Files\Java\jdk-25` and process-local `ANDROID_HOME`: `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug` — passed (27 JVM tests, lint report written, 0 lint errors); `.\gradlew.bat :app:connectedDebugAndroidTest` — passed on `Medium_Phone_API_37.0` (Android 17): 33 cases, 0 failures, 2 opt-in skips (`isolatedCustomerJourney`, `readOnlyBackendHealth`). New suites: `BookingSuccessViewModelTest` 3/3, `TicketsViewModelTest` 8/8, JVM `PresentationFormatTest` 5/5. `git status --short --untracked-files=all`, `git diff` and `git diff --check` reviewed; only M3-owned files changed (`ui/booking`, `ui/tickets`, matching test sources and this tracker). | Live backend cases R6–R9 for success/history remain pending a running isolated backend, so they stay BLOCKED here; fixture IDs from the onboarding guide were not reused. No commits/pushes were made; commit requires an explicit request. |
| 2026-12-20 | B05/B06 review fixes after PR #5 feedback | Implemented; all verification rerun and passing | `feature/booking-tickets` / review-fix commit on top of `e980a92` | Root causes fixed: (1) stale pagination reads left `loadingMore`/`refreshing` stuck because the discard path never reset flags — newer requests now reset flags at entry and cancel the abandoned read (mutex queue removed; SessionManager still serializes network); (2) appended history rows are deduplicated by `bookingId`; (3) `BookingSuccessScreen` uses state-aware headline/labels and explains cancelled bookings; (4) `BookingScreens.kt` mojibake and UTF-8 BOM from an earlier scripted rewrite were removed — full source/tracker rescan for BOM/mojibake is clean. Rerun on JDK 25 + `Medium_Phone_API_37.0`: `assembleDebug`, `testDebugUnitTest` (28 JVM tests — `PresentationFormatTest` 5/5, new `BookingSuccessStateTest` 1/1, all prior suites green), `lintDebug` (0 errors) and `connectedDebugAndroidTest` (38 executed cases, 0 failures, 2 opt-in skips; `TicketsViewModelTest` now 11/11 including both supersession regressions and the dedupe case; `BookingViewModelTest` 16/16 and `BookingSuccessViewModelTest` 3/3 unchanged). | Counterpoint recorded for M1: cancelling the abandoned read is deliberate — waiting for a hung older page read would delay a newly submitted search/refresh behind the session lock; writes remain single-flight and are never replayed. Live backend evidence is still BLOCKED pending an isolated backend run. |
| 2026-12-21 | B07 + B08 + B09 implementation and local verification | Implemented; local checks passing; live cases BLOCKED | `feature/booking-tickets` / worktree at `226152c` plus uncommitted M3-scoped changes | Added `ui/tickets/TicketDetailViewModel.kt` (detail read + single-write cancellation with unknown-outcome persistence and read-only reconcile) and `TicketDetailScreen` in `ui/tickets/TicketsScreens.kt` (tickets with ticketId/seatCode/price, each payment/refund posting once with type/status text beside raw codes, cinema-time `transactionUtc`, confirm dialog, refund line, unknown-state check action, back callback), plus `TicketDetailViewModelTest` (9 cases). Full rerun on JDK 25 + `Medium_Phone_API_37.0`: `assembleDebug`, `testDebugUnitTest` (28/28 JVM unchanged), `lintDebug` (0 errors), `connectedDebugAndroidTest` — 45 cases executed, 0 failures, 2 opt-in skips; suites: `BookingViewModelTest` 16/16, `BookingSuccessViewModelTest` 3/3, `TicketsViewModelTest` 11/11, `TicketDetailViewModelTest` 9/9, foundation suites unchanged. `git status`/`git diff`/`git diff --check` clean; BOM/mojibake rescan clean. Two deterministic-test ordering fixes were needed (suspend call in `init`, and swapping fake detail behavior only after the initial CONFIRMED detail had loaded). | Live R6–R10 and two-Customer contention evidence remain BLOCKED without an isolated backend + disposable identities; toolbar/system Back protection for unresolved attempts awaits M1's combined build. Commit/push of this slice awaits an explicit request. |
| 2026-12-21 | B08 review fixes | Implemented; local verification passed; live backend cases remain blocked | `feature/booking-tickets` / `c08cf02` (PR #8) | On JDK 25 + API 37: `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug` passed; `.\gradlew.bat :app:connectedDebugAndroidTest` passed (50 reported cases, 0 failures, 2 opt-in skips; `TicketDetailViewModelTest` 12/12); `git diff --check` passed. | Reconciliation only confirms refund with a successful REFUND posting; direct 403 denial clears cached detail and disables cancellation; cutoff is recalculated at dialog open and before POST. Added tests for absent/failed refund, stale 403 detail, and time crossing 31→29 minutes. Commit `c08cf02` was pushed to PR #8. Live two-Customer contention and server refund/inventory evidence remain blocked pending the isolated backend. |
| 2026-12-21 | B08 reconciliation follow-up | Implemented; local verification passed; not yet committed | `feature/booking-tickets` / worktree based on `c08cf02` | On JDK 25 + API 37: `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug` passed; `.\gradlew.bat :app:connectedDebugAndroidTest` passed (50 reported cases, 0 failures, 2 opt-in skips; `TicketDetailViewModelTest` 14/14); `git diff --check` passed. | A 403 during unknown-cancel reconciliation now hides cached detail and preserves `cancelUnresolved`; no cancellation POST is replayed. A later successful REFUND posting updates restored `CancelState.Cancelled` to `Refunded`. Added regression tests for both. Live backend verification remains pending. |
