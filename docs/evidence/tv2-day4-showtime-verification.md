# TV2 Day 4 – Showtime Scheduling APIs, Shared UI & Pre-Merge Verification Evidence

- **Branch:** `feature/cinema-management` (synced cleanly with `origin/develop` at `29942d8`, preserving TV1 README, TV3 booking module, and TV4 reporting module)
- **Owner:** TV2 (Database Design & Cinema Management)
- **Execution Date (Local):** 2026-12-18 (`+07:00`)
- **Runtime / Build:** Java 25.0.2 (`jbr-25.0.2`), Spring Boot 4.2.0, Spring JdbcTemplate, Spring Security, Maven Wrapper (`backend/mvnw.cmd`)
- **Live SQL Server Target:** `localhost:1433` (`.\SQLEXPRESS`, SQL Server 2025 Express `17.0.1000.7`, compat `170`, Mixed Mode enabled), disposable `CineBook_Test` database initialized with all 14 scripts from `database/README.md` and test-only principal `cinebook_test` (`cinebook_app_role` + test-only cleanup `DELETE` on `MovieGenres`, `Movies`, `Seats`, `Rooms`, `ShowtimeSeats`, `Showtimes` strictly in `CineBook_Test`; verified `DATABASE_PRINCIPAL_ID(N'cinebook_test') IS NULL` on demo `CineBook` database).

---

## 1. Delivered P0 Showtime Endpoints (5/5 Day 4 Scope; 15/15 Total TV2 P0 APIs Complete)

| # | Method & Path | Access (`SecurityConfig`) | Stored Procedure / SQL | MockMvc | Live SQL / UI |
|---:|---|---|---|---|---|
| 1 | `GET /api/showtimes` | Public | Parameterized `SELECT` on `dbo.Showtimes` (`movieId`, `roomId`, local `Asia/Ho_Chi_Minh` `date` → half-open UTC `[fromUtc, toUtc)`, `status=SCHEDULED\|CANCELLED\|ALL`) | PASS | PASS |
| 2 | `GET /api/showtimes/{id}` | Public | Parameterized `SELECT` (`404 SHOWTIME_NOT_FOUND`) | PASS | PASS |
| 3 | `POST /api/showtimes` | `ADMIN`, `STAFF` + CSRF | `EXEC dbo.CreateShowtime` (no outer Spring `@Transactional`; SP owns `sp_getapplock` + tx) | PASS | PASS |
| 4 | `PUT /api/showtimes/{id}` | `ADMIN`, `STAFF` + CSRF | `EXEC dbo.UpdateShowtime` (no outer Spring `@Transactional`; room move rebuilds `ShowtimeSeats`) | PASS | PASS |
| 5 | `POST /api/showtimes/{id}/cancel` | `ADMIN`, `STAFF` + CSRF | `EXEC dbo.CancelShowtime` (no outer Spring `@Transactional`; updates `Status = 'CANCELLED'`) | PASS | PASS |

All SQL Server `THROW` error codes (`51001`–`51007`) are mapped directly in `ShowtimeRepository` to the exact API codes and HTTP statuses in `docs/api-contract.md` §7.2 (`403 ACCESS_DENIED`, `400 VALIDATION_ERROR`, `400 INVALID_MOVIE`, `400 INVALID_ROOM`, `400 INVALID_PRICE`, `409 SHOWTIME_CONFLICT`, `404 SHOWTIME_NOT_FOUND`).

---

## 2. Pre-Merge Review Fixes Applied

1. **Test database guard & test-only grant documentation:**
   - Added `@BeforeEach void requireTestDatabase()` in `ShowtimeSqlServerTests` asserting `DB_NAME()` matches `CineBook_Test(?:_[A-Za-z0-9_]+)?` (preventing accidental execution against `CineBook` or system databases).
   - Updated the TV1/TV2 Maven integration test row in `database/README.md` to document `ShowtimeSqlServerTests` and test-only `DELETE` grants on `ShowtimeSeats` and `Showtimes` exclusively for the separate test database user in `CineBook_Test` (never on the runtime account or demo `CineBook` database).
2. **All-movie pagination in Showtime Management dropdown (`web/js/showtime-manage.js`):** Replaced the single `page=0&size=100` request with `fetchAllMovies()` iterating through all pages (`page = 0..totalPages-1`).
3. **Public UI hides already-started showtimes (`web/js/catalog.js`):** Filtered public movie-detail showtime cards to `status === "SCHEDULED" && Date.parse(startTime) > Date.now()`, matching TV3's `booking.js`. Verified live in browser with an injected already-started `Interstellar` showtime (`#22` in `ROOM-03`, started 15 min ago): hidden on `/`, only upcoming `#1` and `#11` displayed.
4. **SQL Server `datetime2(3)` / `date` range validation (`ShowtimeService.java`, `MovieService.java`, `ShowtimeApiTests.java`):**
   - `GET /api/showtimes?date=...` rejects local dates whose converted UTC half-open bounds fall outside SQL Server `datetime2(3)` years `1..9999` (e.g. `0001-01-01` → `0000-12-31T17:00`, `+10000-01-01` → `10000-01-01T17:00`) with `400 VALIDATION_ERROR`.
   - `POST`/`PUT /api/showtimes` rejects `startTime` outside UTC years `1..9998` (safe for `DATEADD` runtime + 15-min gap) with `400 VALIDATION_ERROR`.
   - `POST`/`PUT /api/movies` rejects `releaseDate` outside SQL Server `date` years `1..9999` with `400 VALIDATION_ERROR`.

---

## 3. Automated Maven Test Results (Post-`origin/develop` Sync)

### 3.1. Full Maven Suite (`backend/mvnw.cmd test`)
- **Build:** `BUILD SUCCESS` (35 main classes, 13 test classes compiled cleanly)
- **Summary:** `Tests run: 73, Failures: 0, Errors: 0, Skipped: 13`

| Module / Test Suite | Run | Passed | Skipped | Status |
|---|---:|---:|---:|---|
| TV1: `AuthApiTests` (7), `SecurityFoundationTests` (7), `CinebookApplicationTests` (1) | 15 | 15 | 0 | PASS |
| TV2: `MovieApiTests` (8), `RoomApiTests` (4), `ShowtimeApiTests` (5) | 17 | 17 | 0 | PASS |
| TV3: `BookingApiTests` (26), `BookingServiceTests` (2) | 28 | 28 | 0 | PASS |
| TV2 SQL-gated: `CinemaSqlServerTests` (2), `ShowtimeSqlServerTests` (2) | 4 | — | 4 | Run live below (**4/4 PASS**) |
| TV1 SQL-gated: `SqlServerRegistrationTests` (2) | 2 | — | 2 | **NOT RUN** (TV1 scope) |
| TV3 SQL-gated: `BookingSqlServerTests` (2) | 2 | — | 2 | **NOT RUN** (TV3 scope; previously passed in TV3 PR #10) |
| TV4 SQL-gated: `SqlServerReportingTests` (5) | 5 | — | 5 | **NOT RUN** (TV4 scope; previously passed in TV4 PR #8) |

### 3.2. Real SQL Server Integration & Concurrency Tests (`CineBook_Test`)
- **Command:** `CINEBOOK_SQL_TESTS=true`, `DB_URL=jdbc:sqlserver://localhost:1433;databaseName=CineBook_Test;encrypt=true;trustServerCertificate=true`, `DB_USERNAME=cinebook_test`, `.\mvnw.cmd test '-Dtest=CinemaSqlServerTests,ShowtimeSqlServerTests'`
- **Result:** `BUILD SUCCESS` — **`Tests run: 4, Failures: 0, Errors: 0, Skipped: 0`**
  - `CinemaSqlServerTests` (2/2): **PASS**
  - `ShowtimeSqlServerTests.createUpdateGapRoomMoveCancelAndErrorMappingAgainstSqlServer`: **PASS** (with `@BeforeEach requireTestDatabase()` guard verified)
  - `ShowtimeSqlServerTests.concurrentCreateShowtimeForSameRoomAllowsExactlyOneCommit`: **PASS** (2 parallel threads via JDBC produced 1 commit + 1 `409 SHOWTIME_CONFLICT`)

---

## 4. Live Browser UI Testing Against Real SQL Server (`CineBook_Test`)

### 4.1. Guest, Admin & Staff Showtime Management Flows (Previously Verified & Preserved)
| # | Scenario | Observed Result | Status |
|---:|---|---|---|
| 1 | Public movie showtimes (`/`) | Opened `Interstellar` detail → loaded live upcoming `SCHEDULED` showtimes `#1` and `#11` with STD/VIP VND prices; already-started showtime `#22` (`ROOM-03`) hidden by upcoming filter. | **PASS** |
| 2 | Admin login & `Lịch chiếu` tab (`/admin/index.html`) | Loaded 18 seeded showtimes, 9 movies, 3 rooms. | **PASS** |
| 3 | Admin create + 14-min conflict + exact 15-min gap | Created `#22` (`10:00–11:36`); `11:50` (14-min gap) rejected with HTTP 409; `11:51` (exact 15-min gap) created `#23` (`11:51–13:27`). | **PASS** |
| 4 | Admin edit (room move + price update) | Moved `#23` to `ROOM-02`, updated prices to `85000`/`120000`, rebuilt 40 `ShowtimeSeats`. | **PASS** |
| 5 | Admin cancel showtime | Cancelled `#23` → `Status = CANCELLED`. | **PASS** |
| 6 | Staff showtime management (`/staff/index.html`) | Logged in as `staff01`, created `#24` in `ROOM-03` (`14:00–15:36`), verified filtered view (`docs/evidence/tv2-day4-staff-showtime-ui.png`). | **PASS** |

### 4.2. Compatibility Verification with TV3 Booking Frontend (`/customer/index.html` + `web/js/booking.js`)
Spring Boot was started against the full 14-script `CineBook_Test` database (`http://localhost:8080`, `DB_USERNAME=cinebook_test`), and the end-to-end customer flow was tested in the browser as `customer01`:

| Step | Observed Result | Status |
|---|---|---|
| Public `/` upcoming filter | `Interstellar` detail displayed only upcoming `#1` and `#11` (`Phòng #1`); already-started `#22` (`Phòng #3`, started 15 min earlier) was excluded. | **PASS** |
| Customer login → `/customer/index.html` | Signed in as `customer01`; `#movie` dropdown populated with all 9 active movies from TV2 `GET /api/movies`. | **PASS** |
| Select movie → showtimes (`GET /api/showtimes?movieId=1`) | Selected `Interstellar`; TV3 `booking.js` parsed TV2's ISO-8601 `+07:00` response and populated `#show` with only the 2 upcoming showtimes (`#1`, `#11`). | **PASS** |
| Select showtime → seats (`GET /api/showtimes/1/seats`) | Selected `#1` (`12/19/2026, 9:00:00 AM`); TV3 inventory API loaded all 40 seats (`A01`–`B10` `STANDARD ₫75,000`, `C01`–`D10` `VIP ₫110,000`). | **PASS** |
| Select seats & confirm booking (`POST /api/bookings`) | Selected `A01` (STANDARD) + `C01` (VIP), estimate `₫185,000`, submitted `SUCCESS` → HTTP 201 `Booking #1 · CONFIRMED · ₫185,000`, `Ticket #1 (A01, ₫75,000)`, `Ticket #2 (C01, ₫110,000)`; both seats refreshed to `Unavailable` and `#1` appeared in `My bookings`. | **PASS** |

**Screenshot evidence:** `docs/evidence/tv2-day4-tv3-booking-compat.png`

**Independent SQL verification (`CineBook_Test`):**
```text
BookingId ShowtimeId Status    PaymentType PaymentStatus Amount
--------- ---------- --------- ----------- ------------- ------
1         1          CONFIRMED PAYMENT     SUCCESS       185000

TicketId BookingId SeatCode TypeCode Price  Status
-------- --------- -------- -------- ------ ---------
1        1         A01      STANDARD 75000  CONFIRMED
2        1         C01      VIP      110000 CONFIRMED
```

---

## 5. Cross-Check of Concurrency Tests (Including TV3 B18 & B19)

| Test / Scenario | Source / Owner | Observed Result | Status |
|---|---|---|---|
| Concurrent `CreateShowtime` vs. `CreateShowtime` (same room/slot) | TV2 (`ShowtimeSqlServerTests` + `sqlcmd` 2-session test) | Exactly 1 commit; losing session received `51006 SHOWTIME_CONFLICT`. | **PASS** |
| **B18** — Concurrent `CreateBooking` vs. `UpdateShowtime` (both lock orders) | Cross-checked from TV3 `docs/evidence/tv3-day2-booking-sql.md` & `tv3-day3-booking-implementation.md` (ran against TV2 `dbo.UpdateShowtime`) | Sale-first blocked `UpdateShowtime` with `51006` (showtime 45); update-first repriced showtime 46 to `99000` and subsequent sale charged `99000`. | **PASS** |
| **B19** — Concurrent `CreateBooking` vs. `CancelShowtime` (both lock orders) | Cross-checked from TV3 `docs/evidence/tv3-day2-booking-sql.md` & `tv3-day3-booking-implementation.md` (ran against TV2 `dbo.CancelShowtime`) | Sale-first blocked `CancelShowtime` with `51006` (showtime 47); cancel-first blocked subsequent sale with `51010 SHOWTIME_CANCELLED` (showtime 48, 0 bookings). | **PASS** |
| Concurrent `UpdateShowtime` vs. `UpdateShowtime` (opposite room moves `Room A ↔ Room B`) & `UpdateShowtime` vs. `CancelShowtime` | TV2 Day 5 multi-session concurrency suite | Scheduled for Day 5 verification. | **NOT RUN** |
