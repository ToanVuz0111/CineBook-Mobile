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

At implementation start, local `main` was clean at `49a688e`; remote `feature/booking-tickets` pointed at the reviewed foundation merge (`44eae60`). The feature branch was checked out and fast-forwarded to `49a688e`; it is now three commits ahead of its remote tracking ref because those main commits are local. Do not push without an explicit request. Never force-push or discard branch commits. Follow the branch handoff guidance in [mobile-team-onboarding.md](./mobile-team-onboarding.md).

Keep commits scoped to M3-owned files. Do not edit M1-owned shared files to make a local preview work; use a feature preview or test host. M2 hands off a positive `showtimeId`; M1 owns official route wiring. Ask M1 to integrate the completed feature and run combined-build checks. Commit/push only when explicitly requested.

## Phases and task tracker

Statuses below reflect implementation and verification separately. A written test is not a passing test. Change a task to **In progress**, **Blocked** (with cause), or **Done** only as evidence warrants; record the commit/SHA and checks that actually ran beside the task.

### Phase 0 — Baseline and safe test setup

- [x] Confirm `git status`, current branch, upstream and branch-only commits; preserve any existing work.
- [x] Read the source brief, requirements, integration contract, architecture, test plan and database fixture guide.
- [ ] Confirm Android SDK 37/JDK 25, emulator/device, backend reachability and `CineBook_Mobile_Test` health before any write.
- [ ] Identify a future scheduled showtime and available seats from live reads; do not assume documented fixture IDs remain valid.
- [ ] Obtain two disposable Customer identities for contention/ownership checks; only share a backend/database for the concurrency test.
- **Exit:** agreed feature branch is based on the reviewed foundation; test target is positively identified as isolated; no secrets or auth material are added to source/evidence.

**Current status:** the branch is based on current `main` and the relevant docs were read. Android validation is blocked because `ANDROID_HOME`/`ANDROID_SDK_ROOT` are unset and the standard SDK locations are absent. No backend/database writes or live fixture checks have been performed.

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
- [ ] Run the focused DTO/repository tests and compile check.
- **Status:** implementation and test source are present; verification is blocked by the missing Android SDK.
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
- [ ] Run the ViewModel tests and wire the graph-scoped factory from M1.
- **Status:** feature UI/ViewModel implementation is present; device verification and official route integration remain pending.
- **Exit:** one graph-scoped draft is shared and safely restored/revalidated; no booking write occurs before explicit confirmation.

### Phase 3 — B04: Single-submit booking transaction (estimate 2–3h)

- [x] Before sending, transition to submitting, persist an unresolved-outcome marker and prevent repeated confirmation with a mutex and state guard.
- [x] Send `POST bookings` with `showtimeId`, distinct positive `seatIds` and simulated `paymentOutcome`; do not send account ID or client-calculated prices.
- [x] On confirmed response, retain the server booking ID, status, total and tickets without recalculating the total. Preserve the booking ID if the graph is restored before M1 navigates away.
- [x] Handle definitive payment/seat/showtime errors and refresh inventory when the server says the selection may be stale.
- [x] On connection loss, timeout, malformed success or uncertain server error, enter **Outcome unknown**. Never automatically replay the POST.
- [x] Add read-only reconciliation using Customer history, matching booking detail and current inventory. Keep the outcome unresolved if reads fail, matching is ambiguous, or the requested seats are no longer available. A new attempt is only possible after a successful no-match reconciliation and a deliberate customer confirmation.
- [x] Add instrumentation test source for rapid confirmation, payment failure, stale-seat conflict, session expiry, restored unknown outcomes, matching-history recovery and no-resubmit behavior.
- [ ] Run B04 tests, including payment failure and session-expiry cases, on an Android SDK/device.
- **Status:** B04 implementation and test source are present. B05 Success UI and official navigation are deliberately not included in this task.

### Phase 4 — B06/B07: History and ticket detail (estimate 3–5h)

- [ ] Implement Customer history with `GET bookings/me`, newest-first server ordering, page/size handling, title search, page reset on query changes and stale-response protection.
- [ ] Provide distinct loading, empty, retryable read error and populated states. Search is capped at 200 characters; page size must be within 1–100.
- [ ] Display movie title, booking ID, showtime in `Asia/Ho_Chi_Minh`, total in VND, status and a clear detail action.
- [ ] Implement detail by booking ID; show booking, tickets (ticket ID, seat code, price) and payment/refund postings once each. No QR feature.
- [ ] Keep user-specific history/detail state scoped to current Customer and clear it when identity changes/logout. Do not share a process-wide booking cache across accounts.
- [ ] Handle 403 `ACCESS_DENIED` and 404 `BOOKING_NOT_FOUND` without leaking cached private details; offer a safe return to history.
- [ ] Add tests for pagination/search, empty/error/retry, stale responses, detail mapping, payment/refund display, ownership error and account-state clearing.
- **Exit:** history and detail show server data for the signed-in Customer only and handle empty, network, unauthorized and missing-record cases.

### Phase 5 — B08: Cancellation and refund (estimate 2h)

- [ ] Offer cancellation only for an owned `CONFIRMED` booking when the client estimate says at least 30 minutes remain; compare parsed instants, not formatted strings.
- [ ] Explain the expected refund and require explicit confirmation before the single `POST bookings/{id}/cancel`.
- [ ] Disable repeat taps and never automatically replay cancellation. Treat a lost response as unknown; reconcile detail/history before enabling another deliberate action.
- [ ] On success, display server refund amount/status and refresh detail, history and relevant inventory.
- [ ] On `BOOKING_ALREADY_CANCELLED`, `CANCELLATION_DEADLINE_PASSED`, 403/404 or a stale client clock, refresh server detail and present the authoritative state. The backend decides the final 30-minute boundary.
- [ ] Add deterministic boundary tests for exactly 30 minutes and just under, duplicate taps, successful refund, already-cancelled, server deadline rejection and ambiguous response.
- **Exit:** cancellation is confirmed by the server, no client-side refund is calculated/applied, and seats/history/detail reconcile after success or uncertainty.

### Phase 6 — B09: Verification and handoff (estimate 2–3h, plus fixes)

- [ ] Run targeted Android unit tests and the relevant project test-plan cases; record actual command, outcome and any blocked environment dependency.
- [ ] Verify a single-seat and multi-seat success, rapid repeated confirm, simulated payment failure, stale-seat conflict, history/detail, valid cancellation, late cancellation, foreign booking denial and unknown booking/cancel result.
- [ ] Verify contention with two Customers sharing the same isolated backend/database: both load one available seat; only one booking succeeds; the other receives a conflict and refreshes.
- [ ] Verify process recreation with draft restoration and with an unresolved booking marker; neither path triggers a purchase automatically.
- [ ] Review `git status --short --untracked-files=all`, `git diff`, and `git diff --check`; confirm only M3-owned files are changed and no credentials, cookies, CSRF tokens, local settings, logs, or build outputs are staged.
- [ ] Report B01–B09 status, branch/SHA, files/modules delivered, checks actually run, sanitized disposable fixture IDs/results, known limitations and any shared integration request to M1.
- **Exit:** required cases have pass/fail/blocked evidence, feature handoff is reviewable, and M1 can integrate without M3 editing shared routing/container code.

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
| 2026-12-19 | B01–B04 implementation | Implemented; verification blocked | `feature/booking-tickets` / based on `49a688e` | `.\gradlew.bat :app:compileDebugKotlin` attempted; stopped before compilation because Android SDK location is not configured | Added M3 DTO/API/repository, seat/checkout UI and ViewModel, one-submit/outcome-unknown handling, and focused test sources. No database or backend writes; no commit/push. |
