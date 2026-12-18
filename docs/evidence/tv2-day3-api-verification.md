# TV2 Day 3 – Cinema Catalog, Room & Seat API + UI Verification Evidence

- **Branch:** `feature/cinema-management`
- **Owner:** TV2 (Database Design & Cinema Management)
- **Execution Date (Local):** 2026-12-17 (`+07:00`)
- **Runtime / Build:** Java 25.0.2 (`jbr-25.0.2`), Spring Boot 4.2.0, Spring JdbcTemplate, Spring Security, Maven Wrapper (`backend/mvnw.cmd`)
- **Live SQL Server Target:** `localhost:1433` (`.\SQLEXPRESS`, SQL Server 2025 Express `17.0.1000.7`, compat `170`, Mixed Mode enabled), disposable `CineBook_Test` database with test-only principal `cinebook_test` (`cinebook_app_role` + cleanup `DELETE` on `MovieGenres`, `Movies`, `Seats`, `Rooms` strictly on `CineBook_Test`; verified `DATABASE_PRINCIPAL_ID(N'cinebook_test') IS NULL` on main `CineBook` database).

---

## 1. Delivered P0 Endpoints (10/10 Day 3 Scope)

| # | Method & Path | Access (`SecurityConfig`) | Implementation | MockMvc | Live SQL / UI |
|---:|---|---|---|---|---|
| 1 | `GET /api/genres` | Public | `MovieController.listGenres` | PASS | PASS |
| 2 | `GET /api/movies` | Public | `MovieController.listMovies` (`long` offset, escaped `LIKE` search, `ACTIVE`/`INACTIVE` filter) | PASS | PASS |
| 3 | `GET /api/movies/{id}` | Public | `MovieController.getMovie` | PASS | PASS |
| 4 | `POST /api/movies` | `ADMIN` + CSRF | `MovieController.createMovie` (`@Transactional` movie + `MovieGenres`) | PASS | PASS |
| 5 | `PUT /api/movies/{id}` | `ADMIN` + CSRF | `MovieController.updateMovie` (`@Transactional` movie + replace `MovieGenres`) | PASS | PASS |
| 6 | `PATCH /api/movies/{id}/status` | `ADMIN` + CSRF | `MovieController.updateMovieStatus` (`ACTIVE` / `INACTIVE`) | PASS | PASS |
| 7 | `GET /api/rooms` | `ADMIN`, `STAFF` | `RoomController.listRooms` | PASS | PASS |
| 8 | `POST /api/rooms` | `ADMIN` + CSRF | `RoomController.createRoom` (`409 ROOM_CODE_ALREADY_EXISTS`) | PASS | PASS |
| 9 | `GET /api/rooms/{id}/seats` | `ADMIN`, `STAFF` | `RoomController.listRoomSeats` | PASS | PASS |
| 10 | `POST /api/rooms/{id}/seats` | `ADMIN` + CSRF | `RoomController.addSeats` (`@Transactional` batch insert, `409 SEAT_CODE_ALREADY_EXISTS`) | PASS | PASS |

Contract synchronized in `docs/api-contract.md` (§7.1.1–7.1.3) without altering finalized business rules or Day 4 Showtime contracts.

---

## 2. Finalization Fixes Verified

1. **Integer overflow fix (`MovieService.java` / `MovieRepository.java`):** Changed pagination offset calculation from `int offset = page * size` to `long offset = (long) page * size` and exact integer `totalPages = Math.toIntExact((total + size - 1) / size)`. Verified in `MovieApiTests.handlesVeryLargePageWithoutIntegerOverflow` with `page = 100_000_000` and `page = Integer.MAX_VALUE` (`size = 100`) returning HTTP 200 with `items: []` and zero `findMoviesPage` queries.
2. **Room-selection race fix (`web/js/cinema-admin.js`):** Added monotonic `seatRequestSeq`, `loadingRoomId`, `loadedRoomId`, and `submittingSeats` state guards. Stale `/api/rooms/{id}/seats` responses and errors are discarded; seat form submission stays disabled while loading or when the displayed room does not match `selectedRoomId`, and posts strictly to `targetRoomId = state.loadedRoomId`.

---

## 3. Automated Maven Test Results

### 3.1. Default Maven Clean Test Suite (`backend/mvnw.cmd clean test`)
- **Build:** `BUILD SUCCESS` (0 deprecation warnings with `-Dmaven.compiler.showDeprecation=true`)
- **Summary:** `Tests run: 31, Failures: 0, Errors: 0, Skipped: 4`

| Test Suite | Run | Passed | Skipped | Status |
|---|---:|---:|---:|---|
| `com.cinebook.auth.AuthApiTests` | 7 | 7 | 0 | PASS |
| `com.cinebook.auth.SecurityFoundationTests` | 7 | 7 | 0 | PASS |
| `com.cinebook.cinebook.CinebookApplicationTests` | 1 | 1 | 0 | PASS |
| `com.cinebook.cinema.MovieApiTests` (incl. large-page overflow test) | 8 | 8 | 0 | PASS |
| `com.cinebook.cinema.RoomApiTests` | 4 | 4 | 0 | PASS |
| `com.cinebook.cinema.CinemaSqlServerTests` | 2 | — | 2 | Run separately below with `CINEBOOK_SQL_TESTS=true` |
| `com.cinebook.auth.SqlServerRegistrationTests` | 2 | — | 2 | **NOT RUN** (TV1 module; not modified/run in TV2 Day 3 scope) |

### 3.2. Real SQL Server Integration Tests (`CinemaSqlServerTests` on `CineBook_Test`)
- **Command:** `CINEBOOK_SQL_TESTS=true`, `DB_URL=jdbc:sqlserver://localhost:1433;databaseName=CineBook_Test;encrypt=true;trustServerCertificate=true`, `DB_USERNAME=cinebook_test`, `.\mvnw.cmd test '-Dtest=CinemaSqlServerTests'`
- **Result:** `BUILD SUCCESS` — **`Tests run: 2, Failures: 0, Errors: 0, Skipped: 0`** (Time elapsed: `3.691 s`)
  - `movieCreateUpdateStatusAndSearchAgainstSqlServer`: **PASS**
  - `roomAndSeatCreationRejectsDuplicatesAgainstSqlServer`: **PASS**

---

## 4. Live Browser UI Testing Against Real SQL Server (`CineBook_Test`)

Spring Boot was launched against `CineBook_Test` (`http://localhost:8080`, `DB_USERNAME=cinebook_test`) and exercised end-to-end in the browser, followed by independent SQL verification via `sqlcmd`:

| # | UI Scenario | Observed UI Result | Status |
|---:|---|---|---|
| 1 | Public catalog (`/`), search/detail | Loaded 9 active seeded movies from live SQL; clicking `Xem chi tiết` on `Interstellar` displayed `169 phút`, `2014-11-07`, and `Adventure · Drama · Science Fiction`. | **PASS** |
| 2 | Admin login (`/login.html` → `/admin/index.html`) | Logged in as `admin`; redirected to `/admin/index.html`; loaded live movie table and 6 seeded genre checkboxes. | **PASS** |
| 3 | Add movie | Created `UI Verification Movie` (`125` min, `2026-06-15`, `Action` + `Drama`); notice `Đã thêm phim "UI Verification Movie".` and row appeared as `ACTIVE`. | **PASS** |
| 4 | Edit movie | Edited to `UI Verification Movie Edited` (`138` min, `Drama` only); notice `Đã cập nhật phim "UI Verification Movie Edited".` and table updated. | **PASS** |
| 5 | Deactivate movie | Clicked `Ngừng`; notice `Đã cập nhật trạng thái phim "UI Verification Movie Edited" thành INACTIVE.`; badge updated to `INACTIVE`. | **PASS** |
| 6 | Add room | Switched to `Phòng chiếu & Ghế`, created `ROOM-UI-01`; notice `Đã tạo phòng chiếu "ROOM-UI-01".`, `ROOM-UI-01 (0 ghế)` selected. | **PASS** |
| 7 | Add multiple seats (`STANDARD` + `VIP`) | Added `A01, A02` (`STANDARD`) and `B01, B02` (`VIP`); both succeeded (`Đã thêm 2 ghế vào ROOM-UI-01.`), seat map displayed 4 seats (`ROOM-UI-01 (4 ghế)`). | **PASS** |
| 8 | Duplicate-seat batch rollback | Submitted `C01, A01` (`STANDARD`) on `ROOM-UI-01`; HTTP 409 displayed error notice `Một hoặc nhiều mã ghế đã tồn tại trong phòng này.`; room remained at 4 seats (`A01`, `A02`, `B01`, `B02`) and `C01` was NOT inserted. | **PASS** |

**Screenshot evidence:** `docs/evidence/tv2-day3-ui-duplicate-seat-rollback.png`

### Independent Post-UI SQL Verification (`CineBook_Test`)
```text
MovieId Title                        DurationMinutes ReleaseDate IsActive Genres
------- ---------------------------- --------------- ----------- -------- ------
11      UI Verification Movie Edited 138             2026-06-15  0        Drama

RoomId RoomCode   SeatId SeatCode TypeCode IsActive
------ ---------- ------ -------- -------- --------
6      ROOM-UI-01 125    A01      STANDARD 1
6      ROOM-UI-01 126    A02      STANDARD 1
6      ROOM-UI-01 127    B01      VIP      1
6      ROOM-UI-01 128    B02      VIP      1
```
*(Exactly 4 seats persisted; `C01` absent, confirming atomic rollback in SQL Server.)*

---

## 5. Explicitly NOT RUN Items

- **`com.cinebook.auth.SqlServerRegistrationTests` (2 tests):** **NOT RUN** — owned by TV1 (`feature/authentication`), requires cleanup `DELETE` on `dbo.UserRoles` and `dbo.Users` on a test DB and is outside TV2 Day 3 scope.
- **Day 4 TV2 scope (Showtime REST APIs & Schedule UI):** **NOT STARTED** — deferred per Day 3 finalization scope.
