# F02 backend verification

**18 December 2026 · F03 readiness: PASS.** The Maven Wrapper started Spring Boot against CineBook_Mobile_Test using the existing SQL runtime login. Host HTTP requests verified the Customer session, catalog, payment rollback, purchase, history, detail, cancellation and logout. Android device connectivity remains an F03 check.

This report covers the Windows host and local SQL Server. PASS means the specified check actually succeeded. FAIL means it ran unsuccessfully. BLOCKED identifies a missing prerequisite. NOT RUN means the check was not exercised.

## Environment and SQL Server

| Check | Result | Evidence |
| --- | --- | --- |
| Java and Maven | PASS | Oracle JDK 25. JAVA_HOME was unset. Setting it for the wrapper process to the installed JDK resolved the toolchain without a machine-level change. The repository wrapper ran Apache Maven 3.10.2 using the existing local cache outside the sandbox. |
| Local service and ports | PASS | MSSQLSERVER running, SQL Server 17.0.1165.4 listening on TCP 1433. Port 8080 had no listener before launch. Windows-authenticated SQL inspection succeeded. |
| Backend settings | PASS | Spring Boot 4.2.0, default dev profile, port 8080, SQL initialization disabled. Default JDBC target is localhost:1433/CineBook with encryption and local certificate trust. DB_URL, DB_USERNAME and DB_PASSWORD were absent in the initial process and persisted Windows environment. Only the .env.example template was present at the root. |
| Original CineBook objects | PASS | Compatibility 170. All 14 expected tables, five named stored procedures, RevenueLedger and the enabled scheduling trigger exist. UX_Tickets_ActiveSeat is enabled and unique by schema design, filtered on CONFIRMED. Catalog counts were 14 primary keys, 11 unique constraints, 16 foreign keys and 20 check constraints. No disabled or untrusted checks or FKs were reported. |
| Original data | PASS | Users 4, Roles 3 (ADMIN, STAFF, CUSTOMER), UserRoles 4. Movies 9, Genres 6, MovieGenres 21. Rooms 3, SeatTypes 2, Seats 120. Showtimes 18, ShowtimeSeats 720. Bookings 1, Tickets 1, Payments 1 at inspection. All 18 screenings were scheduled more than 30 minutes ahead. |
| Runtime role on original DB | PASS | One mapped runtime member. Role grants included 15 SELECT, 6 INSERT, 1 UPDATE, 1 DELETE and 5 EXECUTE permissions. |
| Isolated test DB selection | PASS | CineBook_Test had nine eligible screenings but neither booking procedure. CineBook_Test_TV3_D4_20b41e0 contained both procedures and 32 eligible screenings. Neither had a member in cinebook_app_role. A setup user's access is insufficient evidence of runtime connectivity. |

Future screenings already existed at inspection. When they expire, use the existing management workflow or dbo.CreateShowtime for an active movie and room, supplying a future start and standard/VIP prices and respecting the cleaning gap. The procedure creates the inventory. The demo seed skips populated schedules. [Database guide](../database/README.md)

The read-only comparison found all 71 distinct constraint names declared in the three schema scripts. Under the mapped runtime database user, effective permission checks returned SELECT on all 14 tables and RevenueLedger, EXECUTE on all five procedures, INSERT on Users and UserRoles, and no direct INSERT on Payments. This verifies database authorization independently of JDBC login.

## Verified Customer flow on CineBook_Mobile_Test

**PASS.** The database name was unused before creation. All 14 scripts from the documented initialization sequence completed in order. The existing enabled SQL login was mapped to cinebook_app_role in the new database. Effective checks confirmed booking procedure execution, no db_owner membership and no direct INSERT on Payments. The runtime user could read 18 eligible screenings. All setup and Customer writes targeted this database.

The SQL credential came from a local PowerShell prompt. The launcher removed the temporary Windows-encrypted credential file after loading the process environment. For another local run, set the process JDBC URL explicitly to `jdbc:sqlserver://localhost:1433;databaseName=CineBook_Mobile_Test;encrypt=true;trustServerCertificate=true` and supply the runtime login through local input. The repository default still targets CineBook. Check the database name in the health response before any test writes.

| Live request on http://localhost:8080/api/ | Result | Observed evidence |
| --- | --- | --- |
| GET health · GET health/database | PASS | Both returned 200. Database response was `{"connected":true,"database":"CineBook_Mobile_Test","status":"UP"}` before writes. Tomcat started on port 8080 in the wrapper run. |
| GET movies · GET movies/1 · GET genres | PASS | All 200. Nine movies and six genres. Movie 1 was Interstellar, durationMinutes 169, releaseDate 2014-11-07, status ACTIVE, with three genre names. |
| GET showtimes · GET showtimes/1 · GET showtimes/1/seats | PASS | All 200. Screening 1 started at 2026-12-19T09:00:00+07:00. Room 1, standardPrice 75000, vipPrice 110000. Standard seat A01, seatId 1, was available. |
| GET auth/csrf · POST auth/register · POST auth/login · GET auth/csrf · GET auth/me | PASS | 200 → 201 → 200 → 200 → 200. The same cookie jar carried the session. Login changed JSESSIONID. The Customer userId matched the registration result and me matched the login identity. Subsequent writes used the fresh CSRF header. |
| POST bookings with FAILURE | PASS | Sent once for showtime 1, seatIds [1]. Got 400 PAYMENT_FAILED. History stayed empty and A01 remained available. |
| POST bookings with SUCCESS | PASS | Separate intentional purchase, submitted once. 201 returned bookingId 2, showtimeId 1, CONFIRMED, totalAmount 75000 and one ticket (ticketId 2, seatCode A01, price 75000). Inventory then reported A01 unavailable. |
| GET bookings/me · GET bookings/2 | PASS | Both 200. Exactly one history item, matching the detail summary. Ticket matched confirmation. Detail included one PAYMENT. |
| POST bookings/2/cancel | PASS | 200 `{"bookingId":2,"status":"CANCELLED","refundAmount":75000}`. Detail and history then showed CANCELLED, detail contained one successful PAYMENT and one successful REFUND for 75000 each, and A01 became available again. |
| POST auth/logout · GET auth/me · GET auth/csrf | PASS | 204 empty body → 401 AUTHENTICATION_REQUIRED with the same jar → 200 fresh anonymous CSRF. |

The observed success bodies matched the Customer contract. Showtime detail used the cinema offset while booking detail represented the same start instant as 2026-12-19T02:00:00Z. Cancelled detail retained the original totalAmount and the ticket. The payments array recorded the refund separately.

## Initial host run before runtime credentials were supplied

Verified host base URL: `http://localhost:8080/api/`. The Maven Wrapper launched the existing application with the default dev profile. Tomcat started on port 8080 and the application reported startup in 1.801 seconds. SQL access was first needed on a data-backed request. The process lacked runtime SQL credentials. A working Windows-authenticated sqlcmd session uses a different identity from Spring's JDBC connection.

| Request or scenario | Result | Observed status and body |
| --- | --- | --- |
| GET health | PASS | 200 `{"application":"CineBook","status":"UP"}` |
| GET health/database | FAIL | 503 `{"connected":false,"status":"DOWN"}` |
| GET auth/csrf | PASS | 200 with headerName equal to X-CSRF-TOKEN and a nonempty token. The HTTP session jar received JSESSIONID. Values redacted. |
| POST auth/login, empty object | PASS | 400 with a valid CSRF header and matching cookie. No credentials attempted. |
| GET auth/me · GET bookings/me · GET bookings/1 | PASS for signed-out access control | Each returned 401 `{"code":"AUTHENTICATION_REQUIRED","message":"Authentication required."}`. |
| POST auth/logout, anonymous | PASS for signed-out access control | 401 AUTHENTICATION_REQUIRED with a valid anonymous token and cookie. |
| GET movies · GET movies/1 · GET genres · GET showtimes · GET showtimes/1 | FAIL | Each returned 503 `{"code":"SERVICE_UNAVAILABLE","message":"Cinema management service unavailable.","fieldErrors":null}`. |
| GET showtimes/1/seats | FAIL | 503 `{"code":"SERVICE_UNAVAILABLE","message":"service unavailable."}` |
| POST auth/register · POST bookings · POST bookings/{id}/cancel | BLOCKED | No approved, runtime-accessible write target configured. No write attempted or retried. |
| Successful login, me, authenticated logout, own booking history and detail | BLOCKED | Require working JDBC authentication and a Customer session. Token refresh after successful login/logout and successful JSON bodies below are contract-derived. |

**Observed contract detail:** the cinema 503 response included a nullable fieldErrors member alongside code and message. The booking 503 used only code and message. Database health used its own status/connected envelope. Android should accept the optional field and decode health separately. The credentialed run above resolved the initial blocker.

## Existing backend tests

**PASS** — Maven Wrapper test discovered 110 tests, passed 96, failed 0, errors 0, skipped 14. Passing suites covered authentication API (7), security (39), booking API (30), booking service (2), application context (1), movie API (8), room API (4) and showtime API (5).

**NOT RUN** — SQL registration (2), cinema (2), showtime (2), booking (2), revenue reconciliation (1) and reporting (5). The four opt-in flags were explicitly false. The suite includes CINEBOOK_RECON_TESTS in addition to the three flags tabulated in the database guide. The skipped cases have fixture and write requirements. [Backend test sources](../backend/src/test/java/com/cinebook)

## Android connection and contract

Use the emulator host alias `http://10.0.2.2:8080/api/`. A physical device needs a routable host LAN address, a server listener reachable on that interface, permission through the host firewall and a local network that allows device-to-host traffic. A debug Android build needs INTERNET permission and a policy permitting local HTTP. Device and emulator connectivity are **NOT RUN** in F02.

Use one cookie jar per API origin. GET auth/csrf returns a headerName/token object and establishes the session cookie. Send the named header and matching cookie on register, login, checkout, cancel and logout. Login replaces the session identity and invalidates the previous CSRF token. Accept replacement cookies and fetch fresh CSRF. Logout returns an empty 204, clears JSESSIONID and invalidates the token. Fetch anonymous CSRF before the next write. Keep credentials, cookies and tokens out of logs.

The following examples show the controller/DTO contract. Identifiers and amounts are illustrative. The live results above identify the shapes observed over HTTP. All routes use the /api/ prefix.

| Method and path | JSON request | Success body |
| --- | --- | --- |
| GET auth/csrf | — | `{"headerName":"X-CSRF-TOKEN","token":"<redacted>"}` |
| POST auth/register | `{"username":"<new>","password":"<redacted>","fullName":"Test Customer","email":null}` | 201 `{"userId":5,"username":"<new>","fullName":"Test Customer","roles":["CUSTOMER"]}` |
| POST auth/login · GET auth/me | Login sends `{"username":"<new>","password":"<redacted>"}`. Me has no body. | `{"userId":5,"username":"<new>","roles":["CUSTOMER"]}` |
| POST auth/logout | — | 204, empty |
| GET movies · GET movies/{id} | — | Page with items, page, size, totalElements and totalPages. Each item and the single response have shape `{"movieId":1,"title":"Example","durationMinutes":120,"releaseDate":null,"genres":["Drama"],"status":"ACTIVE"}`. |
| GET genres | — | `[{"genreId":1,"genreName":"Drama"}]` |
| GET showtimes · GET showtimes/{id} | — | List of objects or one object with showtimeId, movieId, roomId, startTime, endTime, standardPrice, vipPrice and status. Times carry an offset. |
| GET showtimes/{id}/seats | — | `{"showtimeId":1,"seats":[{"seatId":1,"seatCode":"A01","seatType":"STANDARD","price":75000,"available":true}]}` |
| POST bookings | `{"showtimeId":1,"seatIds":[1],"paymentOutcome":"SUCCESS"}` | 201 `{"bookingId":2,"showtimeId":1,"status":"CONFIRMED","totalAmount":75000,"tickets":[{"ticketId":2,"seatCode":"A01","price":75000}]}` |
| GET bookings/me | — | Page envelope as for movies. Summary items contain bookingId, showtimeId, movieTitle, startTime, bookedUtc, status and totalAmount. |
| GET bookings/{id} | — | Object with booking (summary), tickets (confirmation ticket shape) and payments, each with paymentType, paymentStatus, amount and transactionUtc. |
| POST bookings/{id}/cancel | — | `{"bookingId":2,"status":"CANCELLED","refundAmount":75000}` |

Amounts are integer VND. Customer booking writes accept only the showtime ID, distinct seat IDs and SUCCESS or FAILURE. On an ambiguous checkout, read history and inventory before offering another submission.

### Error handling

The error envelope is `{"code":"…","message":"…"}`. Implemented auth errors include 400 VALIDATION_ERROR, 401 INVALID_CREDENTIALS or AUTHENTICATION_REQUIRED, 403 ACCESS_DENIED, 409 USERNAME_ALREADY_EXISTS and 503 SERVICE_UNAVAILABLE. Missing or stale CSRF can cause 403 before authorization. Booking errors include 400 INVALID_SEAT_SELECTION, VALIDATION_ERROR or PAYMENT_FAILED, 403 ACCESS_DENIED, 404 BOOKING_NOT_FOUND or SHOWTIME_NOT_FOUND, 409 SEAT_UNAVAILABLE, SHOWTIME_STARTED, SHOWTIME_CANCELLED, BOOKING_ALREADY_CANCELLED or CANCELLATION_DEADLINE_PASSED, and 500 INTERNAL_ERROR or 503 SERVICE_UNAVAILABLE. These mappings come from source. [REST contract](api-contract.md) · [Booking errors](../backend/src/main/java/com/cinebook/booking/BookingErrors.java)
