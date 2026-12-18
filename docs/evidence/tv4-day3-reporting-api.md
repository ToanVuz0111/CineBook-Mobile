# TV4 Day 3 reporting API handoff

Verified on 17 December 2026 on feature/reporting. Remote develop matched HEAD at 90a1703. Tests used Java 25, Spring Boot 4.2.0, a random local HTTP port and SQL Server database CineBook_Reporting_Test. The SQL verification script passed on the Day 2 fixture before the backend suite. The final ledger had five postings.

## Requests and observed JSON

With the seeded ADMIN session, both GET requests returned HTTP 200. The HTTP suite checked the response fields and ordered items over a real socket.

`GET /api/reports/revenue/daily?from=2026-12-01&to=2026-12-02`

```json
{"from":"2026-12-01","to":"2026-12-02","grossRevenue":420000,"refundAmount":235000,"netRevenue":185000,"items":[{"date":"2026-12-01","netRevenue":370000},{"date":"2026-12-02","netRevenue":-185000}]}
```

`GET /api/reports/revenue/movies?from=2026-12-01&to=2026-12-02`

```json
{"from":"2026-12-01","to":"2026-12-02","grossRevenue":420000,"refundAmount":235000,"netRevenue":185000,"items":[{"movieId":2,"title":"Inception","netRevenue":185000,"rank":1},{"movieId":1,"title":"Interstellar","netRevenue":0,"rank":2},{"movieId":3,"title":"Dune: Part Two","netRevenue":0,"rank":2}]}
```

## Reproduction and results

1. Use the [Day 2 setup](../../database/README.md#tv4-day-2-reporting) in a dedicated test database. Run `database/security/02_tv4_reporting_grant.sql` after installing the ledger view and the TV2 application role.
2. Set DB_URL, DB_USERNAME and DB_PASSWORD to that fixture database and a test principal with the application role. The TV1 registration suite additionally requires DELETE on Users and UserRoles for cleanup. Set CINEBOOK_SQL_TESTS=true and CINEBOOK_REPORTING_TESTS=true.
3. From backend run `.\mvnw.cmd -o package` with cached Maven dependencies, or omit -o on an initial build. The reporting tests use the seeded demo accounts for real login and session cookies. The inactive-account test overrides the active lookup after an actual admin login to exercise session revocation.
4. The full run passed 22 tests with zero failures, errors or skips. AuthApiTests 7, SecurityFoundationTests 7, SqlServerRegistrationTests 2, CinebookApplicationTests 1, SqlServerReportingTests 5. Maven built the executable JAR. The temporary SQL principal was removed.

| Case | Layer | Observed result |
|---|---|---|
| R01 | SQL | PASS. One ticket collected 185000. |
| R02 | SQL | PASS. Two tickets contributed one charge of 185000. |
| R03 | SQL | PASS. Three bookings collected 420000. |
| R04 | SQL and HTTP | PASS. Dune collected and refunded 50000 on Dec 1, net 0. |
| R05 | SQL and HTTP | PASS. Interstellar contributed +185000 then −185000 on separate local days. |
| R06 | Booking integration | NOT RUN. SQL Server returned NULL for dbo.CreateBooking. |
| R07 | SQL and HTTP | PASS. Dec 1 ranks were 1, 1, 2 with ascending movie IDs within the tie. |
| R08 | SQL and HTTP | PASS. Full-range zero-net films both remained in rank 2. |
| R09 | SQL and HTTP | PASS. Dec 2 header net −185000. |
| R10 | SQL and HTTP | PASS. Dec 3 returned HTTP 200, zero totals and empty items on both routes. |
| R11 | SQL and HTTP | PASS. The 50000 and 185000 refunds at 16:59:59.999 and 17:00:00 UTC fell on different local days. |
| R12 | HTTP | PASS. Missing, malformed, impossible and reversed dates returned 400 VALIDATION_ERROR on both routes. |
| R13 | HTTP | PASS. Customer received 403 ACCESS_DENIED on both routes. |
| R14 | HTTP | PASS. Staff received 403 ACCESS_DENIED on both routes. |
| R15 | HTTP | PASS. Admin received 200 with the responses shown above. |

Guest and revoked-session requests returned 401 AUTHENTICATION_REQUIRED. Each report used one parameterized SQL statement for the header and all items. SQL Server computed the aggregates, ordering and movie ranks.

## Day 4 frontend

### Pre-merge verification

Local feature/reporting at c3c73d6 incorporates reviewed reporting commit cc80b10 and fetched develop at 8fe8483. Git merged cleanly. The incoming changes added two TV1 evidence files. Neither backend/pom.xml nor database/README.md required conflict resolution.

On CineBook_Reporting_Test, the ledger view and its grant were reapplied, fixture setup detected the existing room, and all nine SQL verification scenarios passed. The two-day totals were 420000 gross, 235000 refunded and 185000 net. Five postings remained. R06 is pending TV3 integration (dbo.CreateBooking absent).

A temporary user belonging to cinebook_app_role could select all five postings through the report joins. Effective permission checks returned 1 for SELECT on RevenueLedger and 0 for UPDATE on RevenueLedger, INSERT/UPDATE/DELETE on Payments and db_owner membership. Only the temporary Maven principal received the two DELETE grants for registration-test cleanup. Cleanup removed the temporary principal.

The offline clean goal stopped before testing because its cached plugin lacked org.codehaus.plexus.util.Os. The subsequent Maven Wrapper offline package run executed both SQL-enabled suites and built the JAR. All 22 tests passed with zero failures, errors and skips.

### Frontend usage

From the admin page, use the existing same-origin session and the helper exported by /js/api.js. Send both input date strings exactly as selected in the Vietnam calendar. For example:

```js
const range = new URLSearchParams({from, to});
const daily = await api(`/api/reports/revenue/daily?${range}`);
const movies = await api(`/api/reports/revenue/movies?${range}`);
```

Render header amounts in VND, preserve item order and display the supplied movie rank. Show the empty state for an empty items array. Treat zero and negative net amounts as valid values. On 400 display the date validation message, on 401 use the existing session-expiry flow, and on 403 show access denied.
