# Customer MVP verification

These are planned checks. F01 inspected source and existing test assets. Record fresh Android results during implementation. Use the Gradle wrapper from the repository root, JDK 25, SDK 37, an API 26+ emulator, a configured backend and an initialized disposable SQL Server database. Arrange two Customer identities, a web-only identity, a future scheduled show with multiple seats and a near-start case. Keep SQL fixtures separate from shared demo data. [Database fixture guidance](../database/README.md)

| Case / owner | Steps | Pass condition |
| --- | --- | --- |
| Foundation / M1 | Run `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest`, launch on emulator, then check API health, database health (dev) and catalog via the configured host. | Build and launch succeed with existing pins. The emulator can reach both the API and data-backed routes. |
| R1 registration / M1 | Start with an empty cookie jar. Fetch CSRF, register a disposable user, try the same name with different casing and submit invalid input. | 201 with CUSTOMER, separate login required. Duplicate gives 409, invalid fields give 400. No password appears in evidence. |
| R2 session / M1 | Login with bad then valid credentials, read me, test a protected write with missing/stale CSRF in a client test, then use a fresh token. Try a web-only identity. | Wrong credentials give 401. Correct Customer identity matches me. Stale write is rejected with 403. A renewed header and rotated cookie allow an authorized write. Web-only user sees no Customer account flow. |
| R2 logout and expiry / M1 | Logout, press Back, check me, then log in as a different customer. Exercise expired session and simulated 503 independently. | Logout returns empty 204, me returns 401, Back cannot recover private screens, and the next login sees only its own data. Service outage offers recovery. |
| R3–R4 catalog / M2 | Browse active films, search by partial title, enter a query with no matches, page with small size, change query and open detail. Test a DTO with a null releaseDate. | Page resets on new query, stale search results do not replace newer ones, empty state is clear and detail shows server title, duration and genre names. |
| R5 schedules / M2 | Pick a movie and cinema date. Check empty date, cancelled/past screening and a screening near midnight with the emulator in a different zone. | Display and filtering agree on the cinema day. Only future scheduled entries lead to the correct showtime's seats. |
| R6–R8 checkout / M3 | Select two available seats, verify estimate, submit SUCCESS and tap twice while pending. Read confirmation and inventory again. | One request/booking, server total equals ticket prices, both seat codes appear and both seats become unavailable. |
| R6–R8 contention and failure / M3 | Two customers load the same free seat. Complete checkout on one device, then submit the stale selection on the other. Separately submit FAILURE for a free seat. | Second sale gets 409 SEAT_UNAVAILABLE and refreshed choices. FAILURE gives 400 PAYMENT_FAILED, no booking in history and the seat remains available. |
| R7 ambiguous result / M3 | In a network test, drop the response after a successful create. Reopen history/detail and inventory. | No automatic resubmission or false success. Customer can locate the booking and see sold seats before attempting another payment. |
| R9 tickets / M3 | Open My Tickets, page through history, select a booking, then use another Customer session to request the known ID. | Newest bookings first. Correct tickets, status, amount and payment rows. Foreign detail is denied (403), unknown ID gives 404. |
| R10 refund / M3 | Cancel an owned confirmed booking more than 30 minutes before start. Repeat and try a separate booking inside the cutoff and a foreign booking. | First returns CANCELLED and full refund. Detail shows one refund and inventory releases seats. Repeat/late return 409 and foreign access gives 403. |
| R10 boundary / M3 | Use controlled-clock UI/repository tests for exactly 30 minutes and just under. Use SQL fixture checks and live cases comfortably either side to avoid timing drift. | At 30 minutes the UI can offer cancel, below 30 it cannot. A server deadline rejection refreshes the booking even if device time predicted eligibility. |
| R11 theme / M1 | Select light, dark and system in turn, rotate, stop/relaunch and change system theme in system mode. | Setting persists and applies across auth, catalog and tickets. Process restart restores preference and prompts for login when protected data is opened. |
| Integrated demo / all | On reviewed main run register → login → search → movie → showtime → seats → checkout → success → history → detail → cancel → logout. Repeat read/retry with backend temporarily unavailable. | Screen handoffs preserve IDs, transient failures have an actionable state and refunded tickets/history agree after reload. |

## Execution and evidence

### I04 combined navigation · 22 December 2026

Tested the uncommitted integration worktree on `0505b86` (PR #8). PR #7 already included I04.1 at `1dd4551`. The Pixel 6 API 37 tests use the production NavHost, AppContainer and SessionManager with ShellBackend on loopback.

Final command: `.\gradlew.bat assembleDebug testDebugUnitTest lintDebug connectedDebugAndroidTest --offline --max-workers=2`. All four tasks passed. The JVM XML recorded 53 passes. Lint reported 0 errors and 12 warnings. Connected XML recorded 62 cases. All seven ShellIntegrationTest cases passed among the 59 passes. Three live opt-in cases were skipped. An initial overlapping Gradle invocation failed in dex generation. The first full device run exposed a failure navigating Home after cancellation. After changing Home to pop to its existing entry, both the focused cancellation test and the full device run passed.

| Path | Observed result with ShellBackend |
| --- | --- |
| Catalog → booking → ticket detail | Selected movie 4, screening 9 and seat 7. The create response supplied booking 42. Success opened the owned ticket detail and Back returned through Success to showtime selection. |
| Draft lifetime | Checkout Back retained the seat. Abandoning that graph and selecting screening 15 opened its own inventory with an empty draft, even though both inventories contained seat ID 7. |
| My Tickets → detail → cancel | Toolbar and system Back kept the pending cancellation on detail. After one cancellation, history showed booking 42 as cancelled without tapping Refresh. Returning Home and reopening screening 9 issued another inventory GET and showed A01 available and unselected. |
| Lost cancellation response | ShellBackend applied the cancellation and returned 503. After Activity recreation, toolbar, system and screen Back preserved the unknown outcome. An explicit status read displayed the successful 75,000 VND refund. The fixture recorded one purchase and one cancellation. |
| Identity reset | A guest could browse but could not read seats. Checkout reconciliation and history exercised protected 401 resets. A second Customer received fresh history and draft state. After logout, My Tickets opened Login and Back returned to guest Home. |

The isolated Spring service did not accept connections at either `127.0.0.1:8080/api/health` or `/api/health/database`. No live booking or cancellation was sent. B09 live contention between two Customers and server refund/inventory verification after cancellation remain pending.

### I04.1 integrated application shell · 21 December 2026

Verified the integration worktree based on `b392d30` using JDK 25, the pinned Gradle/SDK configuration and Pixel 6 API 37. The new instrumentation exercises the production CineBookShell, AppContainer, repositories and SessionManager against a scripted loopback API. The fixture supplies a screening on the next cinema day. Its booking IDs are test data.

| Check | Observed result |
| --- | --- |
| assembleDebug / testDebugUnitTest / lintDebug | Debug build passed. All 53 JVM tests passed. Lint reported 12 warnings and zero errors. |
| connectedDebugAndroidTest | Instrumentation XML contains 45 cases. 42 passed, zero failed, three live opt-ins skipped. All four new ShellIntegrationTest cases passed. |
| Guest and argument handling | Invalid movie ID stayed on Home. A valid movie reached detail and showtime selection. Selecting its screening opened Login without loading seats. Back returned to guest Home. Device testing exposed an Android regex error in the original ID builder; the corrected builder passed the whole journey. |
| Customer draft and confirmation | One inventory load supplied Seats and Checkout across Back and Activity recreation. The seat and simulated payment choice survived. Restoration issued zero writes. Two confirm callbacks issued one purchase. Server booking ID 42 reached Success and the temporary detail route. Back from Success reached Showtime Selection. |
| Ambiguous checkout | Held the purchase response, returned 503 after recording the sale, then held the reconciliation read. Toolbar and system Back kept checkout active through submission, unknown outcome and reconciliation. Check booking status found the sale, and My Tickets refreshed and opened its ID. The fixture observed exactly one booking POST. |
| Private state and foundation | A protected 401 during reconciliation reset the shell. Another Customer obtained an empty draft and fresh history/search state. Tests also exercised expiry from history, Profile logout, protected-tab Back, login validation and theme recreation. |
| Live isolated backend | **BLOCKED.** Neither host health endpoint accepted a connection on port 8080. The database target and a future live screening could not be verified. No live Customer write was attempted. The skipped cases were readOnlyBackendHealth, isolatedCustomerJourney and optInLiveGuestCatalogVerification. |

Repeat from the repository root with `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:connectedDebugAndroidTest --offline --max-workers=2` using a populated dependency cache and a running emulator. For live verification, first confirm both health probes and CineBook_Mobile_Test, then select a newly verified future screening with available seats. The December 20 screening 12 has expired. See the [session recovery workflow](mobile-architecture.md#i041-production-navigation) before retrying an interrupted checkout.

### F05 Customer authentication checkpoint

On Pixel 6 API 37 the opt-in isolatedCustomerJourney instrumentation test passed through the actual forms. Both host health endpoints returned HTTP 200. Before submitting registration, the Android test checked its local network permission, read health through the shared client, and required a connected database named CineBook_Mobile_Test. Registration showed the success message while signed out. Login returned to Home. Profile fetched the Customer username, ID and role. Confirmed logout cleared the session; opening Profile again led to Login and Back returned to guest Home.

To repeat, start the local Spring backend with its runtime environment pointing at CineBook_Mobile_Test and run the following command. On API 37 the test rule grants the debug app's local network permission before Activity launch, including after a Gradle reinstall. Normal app launches use the system permission dialog.

```powershell
.\gradlew.bat connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.checkHealth=true" "-Pandroid.testInstrumentationRunnerArguments.verifyIsolatedAuth=true"
```

Each opt-in run creates a disposable Customer and leaves that registration in the isolated database. Credentials are generated in memory. Regular runs skip the live journey. JVM tests use a local HTTP fixture for rotation, fresh CSRF, empty logout, invalid credentials, unsupported roles with successful and failed server logout, ambiguous responses and confirmed expiry. Form tests cover UTF-8 limits, confirmation, validation, duplicate submission and server field errors. Web-only roles and expired sessions were exercised with fixtures.

Use JVM tests for ViewModel state, validation, JSON/error mapping and time boundaries. Use HTTP client tests with scripted responses for cookie rotation, CSRF, empty logout bodies and ambiguous checkout. Run `.\gradlew.bat :app:connectedDebugAndroidTest` with a device for the existing shell, navigation and theme tests. Enable the flags above for live health and authentication.

The existing backend suite covers auth/security, movie/showtime, booking API/service and opt-in SQL integration. SQL scripts cover schema integrity, scheduling, booking/refund and two-session seat contention. Use their documented target databases and flags. A skipped DB suite needs a separate recorded SQL verification. [Backend tests](../backend/src/test/java/com/cinebook) · [Database tests](../database/tests) · [Historical backend report](test-report.md)

Record case ID, owner, revision, device/API level, fixture or disposable record IDs, expected/actual, pass/fail/blocked and retest result. Capture sanitized response codes and screen evidence. Day 1 requires the foundation and auth smoke checks. Final acceptance requires all R1–R11 and the integrated demo to pass on the combined build.
