# TV2 Day 2 – SQL Execution & Verification Evidence

- **Branch:** `feature/cinema-management`
- **Owner:** TV2 (Database Design & Cinema Management)
- **Execution Date (Local):** 2026-12-17 (`+07:00`)
- **SQL Server Instance:** `.\SQLEXPRESS` — Microsoft SQL Server 2025 Express Edition (64-bit), version `17.0.1000.7`, compatibility level `170` (`>= 130` for `OPENJSON`)
- **Client Tool:** `sqlcmd` (Microsoft ODBC Driver 18 for SQL Server, Windows Authentication `-E -C -b`)
- **Target Database:** Disposable `CineBook_Test` (dropped and recreated cleanly via `database/tests/00_create_test_database.sql`)

---

## 1. Auth Seed Anti-Escalation & Conflict Test (`01_seed_auth.sql`)

**Precondition:** Fresh `CineBook_Test` with only `database/schema/01_auth_tables.sql` applied. A pre-existing `CUSTOMER` account named `admin` with a different password hash was inserted before running `database/seed/01_seed_auth.sql`.

**Observed Result:** **PASS** — `01_seed_auth.sql` rolled back with error `50001` (`AUTH_SEED_CONFLICT`) and did **not** grant `ADMIN` to the pre-existing `admin` account.

```text
Msg 50001, Level 16, State 1, Server LAPTOP-MQ254BL8\SQLEXPRESS, Line 85
AUTH_SEED_CONFLICT: Refusing to modify or grant roles to pre-existing account(s): admin (existing account has different credentials)
Exit code on conflict: 1
Username RoleCode
-------- --------
admin CUSTOMER

(1 rows affected)
```

---

## 2. Full Ordered Pipeline on Fresh `CineBook_Test`

Executed in exact dependency order on a recreated `CineBook_Test` database (including the TV1 3-table-only grants path prior to adding the remaining 11 tables, and an idempotent second run of `01_seed_auth.sql`):

| # | Script | Database | Exit Code | Observed Output |
|---:|---|---|---:|---|
| 1 | `database/tests/00_create_test_database.sql` | `master` | `0` | Created `CineBook_Test`, compatibility level `170` |
| 2 | `database/schema/01_auth_tables.sql` | `CineBook_Test` | `0` | Created `Users`, `Roles`, `UserRoles` |
| 3 | `database/seed/01_seed_auth.sql` (1st run) | `CineBook_Test` | `0` | `Auth seed applied: created 4 demo account(s) with assigned roles.` |
| 4 | `database/seed/01_seed_auth.sql` (2nd run) | `CineBook_Test` | `0` | `Auth seed already applied (all 4 demo accounts verified); no changes made.` |
| 5 | `database/security/00_tv1_auth_only_grants_template.sql` | `CineBook_Test` | `0` | Succeeded with only the 3 Auth tables present |
| 6 | `database/schema/02_cinema_tables.sql` | `CineBook_Test` | `0` | Created 8 cinema management tables |
| 7 | `database/schema/03_booking_payment_tables.sql` | `CineBook_Test` | `0` | Created 3 booking/payment tables |
| 8 | `database/indexes/01_integrity_indexes.sql` | `CineBook_Test` | `0` | Created `UX_Tickets_ActiveSeat` |
| 9 | `database/seed/02_seed_cinema_catalog.sql` | `CineBook_Test` | `0` | Seeded seat types, genres, movies, rooms, seats |
| 10 | `database/procedures/01_showtime_procedures.sql` | `CineBook_Test` | `0` | Installed `CreateShowtime`, `UpdateShowtime`, `CancelShowtime` |
| 11 | `database/triggers/01_showtime_triggers.sql` | `CineBook_Test` | `0` | Installed `trg_Showtimes_EnforceScheduleIntegrity` |
| 12 | `database/seed/03_seed_demo_showtimes.sql` | `CineBook_Test` | `0` | `SeededShowtimes: 18` |
| 13 | `database/security/01_tv2_app_role_grants_template.sql` | `CineBook_Test` | `0` | Applied full TV1+TV2 least-privilege role grants |

### Post-Seed Schema & Row Count Verification

```text
TableCount ColumnCount
---------- -----------
14 58

Entity Cnt
------ ---
Users 4
Roles 3
UserRoles 4
Movies 9
Genres 6
MovieGenres 21
Rooms 3
SeatTypes 2
Seats 120
Showtimes 18
ShowtimeSeats 720
Bookings 0
Tickets 0
Payments 0
```

---

## 3. `01_verify_schema_and_constraints.sql` Output

**Result:** **PASS** (15/15 assertions passed, exit code `0`)

```text
PASS T01: 14 tables, 58 columns, and UX_Tickets_ActiveSeat verified.
PASS T02: Case-insensitive duplicate Username rejected (Error 2627).
PASS T03a: Lowercase RoleCode rejected by binary CHECK constraint.
PASS T03b: Lowercase SeatTypes.TypeCode rejected by binary CHECK constraint.
PASS T04: Nonpositive Movies.DurationMinutes rejected.
PASS T05a: Duplicate RoomCode rejected.
PASS T05b: Duplicate (RoomId, SeatCode) rejected.
PASS T06a: Showtimes EndUtc <= StartUtc rejected.
PASS T06b: Nonpositive Showtimes.StandardPrice rejected.
PASS T07: Composite FK rejected ShowtimeSeats row with seat from another room.
PASS T08: Composite FK rejected cross-screening ticket.
PASS T09a: UX_Tickets_ActiveSeat rejected duplicate CONFIRMED ticket for same (ShowtimeId, SeatId).
PASS T09b: Cancelled seat released and resold while preserving historical cancelled ticket.
PASS T10a: Payments CHECK rejected PaymentStatus = FAILURE.
PASS T10b: UQ_Payments_BookingId_PaymentType rejected duplicate REFUND.
ALL SCHEMA AND CONSTRAINT VERIFICATION TESTS PASSED.
```

---

## 4. `02_test_showtime_procedures.sql` Output

**Result:** **PASS** (19/19 assertions passed, exit code `0`)

```text
PASS P01: CUSTOMER actor rejected with 51001 ACCESS_DENIED.
PASS P02: Nonpositive price rejected with 51005 INVALID_PRICE.
PASS P03a: Missing MovieId rejected with 51003 INVALID_MOVIE.
PASS P03b: Missing RoomId rejected with 51004 INVALID_ROOM.
PASS P04: Past StartUtc rejected with 51002 VALIDATION_ERROR.
PASS P05: CreateShowtime computed EndUtc and populated 40 active ShowtimeSeats.
PASS P06a: 14-minute cleaning gap rejected with 51006 SHOWTIME_CONFLICT.
PASS P06b: Exact 15-minute cleaning gap accepted (ShowtimeId=24).
PASS P07a: 14-minute gap before existing showtime rejected with 51006.
PASS P07b: Exact 15-minute gap before existing showtime accepted (ShowtimeId=25).
PASS P08: UpdateShowtime moved showtime to ROOM-02, updated EndUtc (169m), and rebuilt ShowtimeSeats.
PASS P09b: Repeated CancelShowtime rejected with 51006.
PASS P09c: UpdateShowtime on CANCELLED showtime rejected with 51006.
PASS P10a: UpdateShowtime rejected with 51006 when cancelled ticket history exists.
PASS P10b: CancelShowtime rejected with 51006 when cancelled ticket history exists.
PASS P10c: Trigger blocked direct UPDATE on showtime with ticket history (51006).
PASS P11a: UpdateShowtime rejected already-started showtime with 51006.
PASS P11b: CancelShowtime rejected already-started showtime with 51006.
PASS P12: Nonexistent ShowtimeId rejected with 51007 SHOWTIME_NOT_FOUND.
ALL SHOWTIME PROCEDURE AND TRIGGER TESTS PASSED.
```

---

## 5. Concurrency Test Status (Run vs. Not Yet Run)

### Concurrency Test Run in This Verification

- **2-session concurrent `dbo.CreateShowtime` race (same room `ROOM-03`, same future slot `2027-02-15 14:00:00.000`):** **PASS** — Session 1 (`admin`) committed `ShowtimeId=27`; Session 2 (`staff01`) waited on `sp_getapplock` (`Room:3`) and failed with `51006 SHOWTIME_CONFLICT`.

```text
--- Session 1 (admin) | ExitCode=0 ---
ShowtimeId  MovieId     RoomId      StartUtc                               EndUtc                                 StandardPrice        VipPrice             Status
----------- ----------- ----------- -------------------------------------- -------------------------------------- -------------------- -------------------- ----------
         27           6           3                2027-02-15 14:00:00.000                2027-02-15 15:36:00.000                70000               100000 SCHEDULED
--- Session 2 (staff01) | ExitCode=1 ---
Msg 51006, Level 16, State 1, Server LAPTOP-MQ254BL8\SQLEXPRESS, Procedure dbo.CreateShowtime, Line 95
SHOWTIME_CONFLICT: Room schedule overlaps or violates the 15-minute cleaning interval.
```

### Concurrency Tests NOT YET RUN

| Test / Scenario | Owner / Dependency | Status | Reason Not Yet Run |
|---|---|---|---|
| Concurrent `UpdateShowtime` vs. `UpdateShowtime` (including competing room moves `Room A -> Room B` vs. `Room B -> Room A` and stale-room retry loop) | TV2 (Day 5 concurrency suite) | **NOT RUN** | Planned for Day 5 multi-session concurrency verification |
| Concurrent `UpdateShowtime` vs. `CancelShowtime` on the same screening | TV2 (Day 5 concurrency suite) | **NOT RUN** | Planned for Day 5 multi-session concurrency verification |
| Concurrent `CreateShowtime` across two sessions testing 14-min vs. exact 15-min gap race in an empty room with explicit lock-hold delay | TV2 (Day 5 concurrency suite) | **NOT RUN** | Planned for Day 5 multi-session concurrency verification |
| **B18** — Concurrent `CreateBooking` vs. `UpdateShowtime` on the same screening | TV2 + TV3 | **NOT RUN** | Blocked until TV3 delivers `dbo.CreateBooking` |
| **B19** — Concurrent `CreateBooking` vs. `CancelShowtime` on the same screening | TV2 + TV3 | **NOT RUN** | Blocked until TV3 delivers `dbo.CreateBooking` |
| **B03** (same-seat concurrent `CreateBooking`) and **B16** (concurrent double `CancelBookingAndRefund`) | TV3 | **NOT RUN** | TV3 scope; blocked until TV3 booking/cancellation procedures are delivered |
| TV1 `SqlServerRegistrationTests` (concurrent case-insensitive registration & rollback via JDBC) | TV1 | **NOT RUN** | Skipped (`CINEBOOK_SQL_TESTS` unset; local `.\SQLEXPRESS` currently has `WinAuthOnly=1` and TCP/IP disabled) |
