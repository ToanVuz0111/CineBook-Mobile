# TV3 Day 3 — Customer booking

## Pre-merge verification for Team Leader review

On 18 December 2026 the clean feature branch integrated `origin/develop` at `38a759771ced072565286d39fb4b71b701533219`. The tested merge commit on `feature/booking` was `9ed7032f75068390d2396e545f9df223540a421b`, with TV3 parent `a892720`. Git resolved the merge without conflicts. The application and tests came from that commit. The [TV3 role grant](../../database/security/03_tv3_booking_grants.sql) and this evidence update are working-tree additions for review.

| Verification | Observed result | Status |
|---|---|---|
| Full Maven suite on fresh TV3 database | 66 discovered, 61 passed, 0 failed, 0 errors, 5 reporting tests skipped. Enabled SQL integration for registration, cinema and booking. Both BookingSqlServerTests passed. | PASS |
| Reporting integration on its designated fixture | Ran the five skipped SqlServerReportingTests separately against a newly created CineBook_Reporting_Test. All 5 passed with 0 failures, errors or skips. Across both runs all 66 distinct Maven tests passed. | PASS |
| Day 2 transaction tests | Installed schema, indexes, seeds, scheduling procedures, trigger and both booking procedures in a new TV3 database. The sequential SQL suite exited 0, including failure rollback, historical prices, refund and resale. | PASS |
| Day 2 concurrency | Both sqlcmd sessions exited 0. B03 rejected the second purchase with 51012. B16 rejected the second refund with 51015. B18/B19 passed in both lock orders, including repricing to 99000 and zero bookings when cancellation won. | PASS |
| Least-privilege application access | Connected with a temporary SQL login mapped only to the shared application role in the TV3 database. Verified zero effective INSERT, UPDATE and DELETE privileges on each of Bookings, Tickets and Payments. The login was neither sysadmin nor db_owner. It successfully called both booking procedures, purchasing and refunding 75000 VND. The temporary user and login were removed. | PASS |
| Packaged application and customer page | The packaged Spring Boot application connected with that same SQL login. The TV2 movie API returned nine active movies. Headless Chrome signed in, loaded all nine options on the customer page and opened history and payment detail. | PASS |
| Browse showtimes and finish checkout from the catalog | Selecting a movie reached the unavailable state. A direct GET to /api/showtimes with the selected movieId returned HTTP 404. The public seat inventory endpoint is a separate TV3 route. | BLOCKED_BY_TV2_DAY4 |

The merged SecurityConfig and booking contracts remain compatible with the TV3 controller, service, repository and DTOs. The SQL fixture tests use setup privileges for fixture changes. The runtime checks above used a separate SQL-authenticated connection against the application role. Neither existing demo data nor an existing test database was reset. The two new fixture databases were retained for review.

**TV1 handoff.** Include the TV3 role grant after the application role and both procedures in the deployment order. The grant was applied only in the new test database. The Team Leader can review the merge and grant together. TV2 owns the public showtime list needed for the remaining browser checkout test.

## Original Day 3 verification before integration

The customer page and four booking endpoints are implemented on `feature/booking` at base HEAD `a86e3f8` plus local changes. The common ancestor with develop is `90a1703`. On 18 December 2026, develop pointed to `38a7597`. The branches had diverged. Verification used the feature checkout.

## HTTP interface

| Method and path | Access | Request and successful response |
|---|---|---|
| GET /api/showtimes/{id}/seats | Public | 200 with showtimeId and seats. Each seat has seatId, seatCode, seatType, price and available. |
| POST /api/bookings | Active CUSTOMER with session and CSRF token | 201 with bookingId, showtimeId, status, totalAmount and ordered tickets. The procedure sets each price. |
| GET /api/bookings/me | Active CUSTOMER | 200 with items, page, size, totalElements and totalPages. Page starts at 0. Size defaults to 20 and is limited to 100. Optional search matches the movie title. |
| GET /api/bookings/{id} | Owner, ADMIN or STAFF | 200 with booking, tickets and payments. A different customer receives 403. A missing booking returns 404. |

The [API contract](../api-contract.md) provides complete seat and purchase JSON examples. For example, a customer can submit `{"showtimeId":501,"seatIds":[1,3],"paymentOutcome":"SUCCESS"}` using IDs returned by the catalog and inventory endpoints. A returned ticket has the shape `{"ticketId":2001,"seatCode":"A01","price":75000}`. A FAILURE request returns HTTP 400 with code PAYMENT_FAILED.

For example, `GET /api/bookings/me?page=0&size=20` can return `{"items":[],"page":0,"size":20,"totalElements":0,"totalPages":0}`. The contract specifies the pagination envelope and detail contents. It does not prescribe every nested history or detail field. The implementation reuses the same summary in both responses. An illustrative detail response follows.

```json
{
  "booking": {"bookingId":1001,"showtimeId":501,"movieTitle":"Example film","startTime":"2027-01-10T12:00:00Z","bookedUtc":"2027-01-02T09:00:00Z","status":"CONFIRMED","totalAmount":75000},
  "tickets": [{"ticketId":2001,"seatCode":"A01","price":75000}],
  "payments": [{"paymentType":"PAYMENT","paymentStatus":"SUCCESS","amount":75000,"transactionUtc":"2027-01-02T09:00:00Z"}]
}
```

## Reads, writes and access control

Spring Security handles sessions, role checks, active accounts and CSRF. The controller passes CineBookPrincipal to the service. Online purchases use actor.userId() as both ActorId and CustomerId and bind IsCounter=false. The service validates JSON types, integer bounds, uniqueness and payment outcome. The repository binds the seat array as Unicode and executes dbo.CreateBooking once on an autocommit connection. It skips JDBC update counts, reads the header and then every ticket from the second result set. There is no automatic purchase retry.

The inventory query checks for confirmed tickets using EXISTS. History joins the successful PAYMENT once, orders by BookedUtc and BookingId descending, and reads its count and page in one serializable read transaction. Detail checks ownership before reading the ticket and payment collections separately. A repeatable-read transaction holds the header stable through those reads. The application reports historical ticket prices and original charges even after a refund.

BookingErrors maps the database business numbers to the agreed code/message envelope. Invalid input and simulated payment failure return 400, denied access 403, missing resources 404, and booking conflicts 409. Transient lock or connection failures return 503 and unexpected SQL failures return 500. See the [SQL error table and procedure signatures](tv3-day2-booking-sql.md).

## Customer flow

Open `/customer/index.html` after signing in. The page uses the shared navigation, session and CSRF-aware API client. Choose an active movie, an upcoming scheduled showtime and available seats. The estimate uses inventory prices. Confirming a purchase displays the committed booking ID, ticket IDs and prices, with a button to view details. History includes confirmed and cancelled sales. Failed payments and conflicts refresh inventory. After a connection failure the page prompts the user to check history before submitting again.

## Run from a fresh checkout

Use JDK 25 and configure DB_URL, DB_USERNAME and DB_PASSWORD in the environment of the backend process as described in the [project README](../../README.md). Use the [database setup guide](../../database/README.md) and [TV3 installation order](tv3-day2-booking-sql.md) for schema, seeds, indexes, triggers and procedures. The runtime account needs the existing auth permissions, scoped SELECT access for booking reads and EXECUTE on dbo.CreateBooking. TV1 owns runtime grants. The booking procedure owns all writes to Bookings, Tickets and Payments.

From the repository root run `cd backend`, then use the commands for your shell.

| Shell | Default tests | Run application |
|---|---|---|
| PowerShell | `.\mvnw.cmd test` | `.\mvnw.cmd spring-boot:run` |
| Windows Command Prompt | `mvnw.cmd test` | `mvnw.cmd spring-boot:run` |
| Linux/macOS | `sh ./mvnw test` | `sh ./mvnw spring-boot:run` |

For the opt-in booking SQL tests, point the datasource at a dedicated seeded CineBook_Test database or one named CineBook_Test_TV3_ followed by letters, digits or underscores. Run without other writers. Supply a future showtime more than one hour away with both seat types free, plus an unsold scheduled showtime with both seat types for inventory checks. The test principal needs fixture update rights on Seats and Showtimes and EXECUTE on both booking procedures. The fixture updates roll back. Successful test purchases and their refunds remain as history. These permissions apply to the test principal.

From the backend directory, enable the suite for the test run.

```powershell
$env:CINEBOOK_BOOKING_SQL_TESTS = 'true'
.\mvnw.cmd test
Remove-Item Env:CINEBOOK_BOOKING_SQL_TESTS
```

```bat
set "CINEBOOK_BOOKING_SQL_TESTS=true"
mvnw.cmd test
set "CINEBOOK_BOOKING_SQL_TESTS="
```

```sh
CINEBOOK_BOOKING_SQL_TESTS=true sh ./mvnw test
```

## Verification

The 18 December run used the current working tree, Maven Wrapper, JDK 25 and a real SQL Server test database with Windows Authentication. **47 tests discovered, 45 passed, 2 skipped, 0 failures or errors.**

| Suite or flow | Type | Actual result | Status |
|---|---|---|---|
| BookingServiceTests | Isolated service with mocked repository | 2 passed, covering invalid showtime types and a single procedure delegation with ordered seats | PASS |
| BookingApiTests | MockMvc, real security chain and service, mocked repository | 26 passed, including CSRF, roles, ownership, validation, history scope, error envelopes and ticket order | PASS |
| BookingSqlServerTests | JDBC and MockMvc with real SQL Server | 2 passed. Verified STANDARD/VIP prices, inactive seats, cancelled and missing showtimes, one- and two-seat purchases, both procedure result sets, ledger amounts, rollback, conflict, history, refund and resale availability | PASS |
| AuthApiTests, SecurityFoundationTests, CinebookApplicationTests | Existing backend suites | 15 passed | PASS |
| SqlServerRegistrationTests | Separate TV1 opt-in suite | Its opt-in flag was unset | NOT RUN |
| Login, history, detail, missing catalog and session expiration | Headless Chrome with the final customer page, real backend and test database | Signed in, opened a historical booking and saw its payment and the unavailable catalog state. The page fit 390- and 1280-pixel viewports without horizontal overflow. Clearing the session cookie and refreshing history redirected to the expired-session login page. | PASS |
| Browse through checkout, failed payment and seat conflict in the browser | End-to-end browser flow | The booking branch lacks the TV2 public movie and showtime list handlers. The purchase and rollback have been exercised through the backend. | BLOCKED |
| Production-equivalent runtime grants | Deployment check | Test used the Windows test principal. Effective permissions of the application login still require verification. | BLOCKED |

## Integration and Day 4

The inspected develop revision contains the TV2 movie controller. A public showtime list handler was absent from both the feature checkout and that develop revision. Once TV2 supplies the complete catalog flow, repeat browser tests with real listings, including payment failure, seat competition, expired sessions and private detail access. The shared TV1 navigation retains its existing language. The new customer booking controls and messages are in English.

Day 4 can reuse the purchase response and SQL error handling for staff sales after checking the staff principal and selected customer. The cancellation procedure and historical refund display are ready for the owner-only cancellation endpoint. Staff lookup, counter sale, cancellation and management search remain outside the Day 3 HTTP interface.
