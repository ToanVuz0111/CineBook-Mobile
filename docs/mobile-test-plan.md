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

### F05 Customer authentication checkpoint

On Pixel 6 API 37 the opt-in isolatedCustomerJourney instrumentation test passed through the actual forms. Both host health endpoints returned HTTP 200. Before submitting registration, the Android test checked its local network permission, read health through the shared client, and required a connected database named CineBook_Mobile_Test. Registration showed the success message while signed out. Login returned to Home. Profile fetched the Customer username, ID and role. Confirmed logout cleared the session; opening Profile again led to Login and Back returned to guest Home.

To repeat, start the local Spring backend with its runtime environment pointing at CineBook_Mobile_Test and run the following command. On API 37 the test rule grants the debug app's local network permission before Activity launch, including after a Gradle reinstall. Normal app launches use the system permission dialog.

```powershell
.\gradlew.bat connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.checkHealth=true" "-Pandroid.testInstrumentationRunnerArguments.verifyIsolatedAuth=true"
```

Each opt-in run creates a disposable Customer and leaves that registration in the isolated database. Credentials are generated in memory. Regular runs skip the live journey. JVM tests use a local HTTP fixture for rotation, fresh CSRF, empty logout, invalid credentials, unsupported roles with successful and failed server logout, ambiguous responses and confirmed expiry. Form tests cover UTF-8 limits, confirmation, validation, duplicate submission and server field errors. Web-only roles and expired sessions were exercised with fixtures.

Use JVM tests for ViewModel state, validation, JSON/error mapping and time boundaries. Use HTTP client tests with scripted responses for cookie rotation, CSRF, empty logout bodies and ambiguous checkout. Run `.\gradlew.bat :app:connectedDebugAndroidTest` with a device for Compose navigation, rotation and theme checks once those tests exist. The two current Android example tests cover only template behavior.

The existing backend suite covers auth/security, movie/showtime, booking API/service and opt-in SQL integration. SQL scripts cover schema integrity, scheduling, booking/refund and two-session seat contention. Use their documented target databases and flags. A skipped DB suite needs a separate recorded SQL verification. [Backend tests](../backend/src/test/java/com/cinebook) · [Database tests](../database/tests) · [Historical backend report](test-report.md)

Record case ID, owner, revision, device/API level, fixture or disposable record IDs, expected/actual, pass/fail/blocked and retest result. Capture sanitized response codes and screen evidence. Day 1 requires the foundation and auth smoke checks. Final acceptance requires all R1–R11 and the integrated demo to pass on the combined build.
