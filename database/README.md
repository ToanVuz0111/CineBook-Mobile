# CineBook database setup

Use SQL Server with database compatibility level 130 or higher for `OPENJSON`. Run commands from the repository root with a setup account and SQLCMD batch processing. The completed schema has 14 tables, 58 columns, five stored procedures, one scheduling trigger and the reporting view. [Database design](../docs/database-design.md) · [API contract](../docs/api-contract.md)

## Initialization order

For the demo, run `database/schema/00_create_database.sql` against `master` to create or select `CineBook`. Then run the following scripts against **CineBook**. For a test database, use the PowerShell block below. Only the three scripts under `seed/` belong to the demo setup. All fixtures and verification scripts under `tests/` belong in the test databases described below.

| Step | File relative to database/ | Installs or loads |
|---:|---|---|
| 1 | `schema/01_auth_tables.sql` | Users, Roles, UserRoles and their constraints |
| 2 | `schema/02_cinema_tables.sql` | Eight catalog, room, seat and scheduling tables with keys and constraints |
| 3 | `schema/03_booking_payment_tables.sql` | Bookings, Tickets and Payments, including composite FKs and unique ledger postings |
| 4 | `indexes/01_integrity_indexes.sql` | Filtered unique index UX_Tickets_ActiveSeat |
| 5 | `seed/01_seed_auth.sql` | Three roles and four demo accounts |
| 6 | `seed/02_seed_cinema_catalog.sql` | Seat types, genres, nine films, three rooms and 120 seats |
| 7 | `procedures/01_showtime_procedures.sql` | CreateShowtime, UpdateShowtime, CancelShowtime |
| 8 | `triggers/01_showtime_triggers.sql` | trg_Showtimes_EnforceScheduleIntegrity |
| 9 | `seed/03_seed_demo_showtimes.sql` | Uses CreateShowtime and seeded rooms, movies and seats to generate future showtimes |
| 10 | `procedures/02_booking_procedures.sql` | CreateBooking and CancelBookingAndRefund |
| 11 | `views/01_revenue_ledger.sql` | RevenueLedger projects each successful payment or refund once |
| 12 | `security/01_tv2_app_role_grants_template.sql` | Creates the runtime role and grants TV1/TV2 object permissions |
| 13 | `security/02_tv4_reporting_grant.sql` | Grants SELECT on RevenueLedger to the existing role |
| 14 | `security/03_tv3_booking_grants.sql` | Grants EXECUTE on both booking procedures to the existing role |

### Initialize CineBook_Test from PowerShell

The command creates the database if it is missing and preserves an existing database. Set `$testDb` to one of the listed test database names to initialize a separate module fixture. The older `database/tests/00_create_test_database.sql` drops and recreates `CineBook_Test`; it is excluded from this workflow.

```powershell
$server = 'localhost'
$testDb = 'CineBook_Test'
if ($testDb -notin @('CineBook_Test','CineBook_Test_TV3_local','CineBook_Reporting_Test')) {
    throw "Select a test database."
}
sqlcmd -S $server -E -C -b -d master -Q "IF DB_ID(N'$testDb') IS NULL EXEC(N'CREATE DATABASE [$testDb]')"
if ($LASTEXITCODE -ne 0) { throw "Failed to prepare $testDb" }

$scripts = @(
    'database/schema/01_auth_tables.sql',
    'database/schema/02_cinema_tables.sql',
    'database/schema/03_booking_payment_tables.sql',
    'database/indexes/01_integrity_indexes.sql',
    'database/seed/01_seed_auth.sql',
    'database/seed/02_seed_cinema_catalog.sql',
    'database/procedures/01_showtime_procedures.sql',
    'database/triggers/01_showtime_triggers.sql',
    'database/seed/03_seed_demo_showtimes.sql',
    'database/procedures/02_booking_procedures.sql',
    'database/views/01_revenue_ledger.sql',
    'database/security/01_tv2_app_role_grants_template.sql',
    'database/security/02_tv4_reporting_grant.sql',
    'database/security/03_tv3_booking_grants.sql'
)
foreach ($script in $scripts) {
    sqlcmd -S $server -E -C -b -d $testDb -i $script
    if ($LASTEXITCODE -ne 0) { throw "Failed on $testDb at $script" }
}
```

The auth seed validates accounts that already exist and raises `AUTH_SEED_CONFLICT` on a mismatch. The showtime seed creates 18 screenings starting tomorrow (UTC) when Showtimes is empty. To refresh expired schedules in a populated demo, create future screenings with `dbo.CreateShowtime` and retain ticket history.

| Username | Role | Full Name | Local Demo Password |
|---|---|---|---|
| `admin` | `ADMIN` | CineBook Administrator | `AdminDemo123!` |
| `staff01` | `STAFF` | Counter Staff 01 | `StaffDemo123!` |
| `customer01` | `CUSTOMER` | Nguyen Van A | `CustomerDemo123!` |
| `customer02` | `CUSTOMER` | Tran Thi B | `CustomerDemo123!` |

## Runtime permissions

Create a local SQL login in SSMS, map it to a database user in the target database, and keep its password outside Git. Step 12 adds the database user `cinebook_app` to `cinebook_app_role` if that user exists. For a different user or a later mapping, run `ALTER ROLE cinebook_app_role ADD MEMBER [your_database_user]` in the target database. Use a separate setup account for DDL and fixtures. The runtime user needs no `db_owner` membership.

| Module | Effective access supplied by the scripts |
|---|---|
| TV1 Authentication | SELECT/INSERT on Users and UserRoles, SELECT on Roles. The optional `security/00_tv1_auth_only_grants_template.sql` supports the three-table auth-only setup. Step 12 includes its object grants in the full setup. |
| TV2 Cinema | SELECT/INSERT/UPDATE on Movies, SELECT/INSERT/DELETE on MovieGenres, SELECT on Genres and SeatTypes, SELECT/INSERT on Rooms and Seats. SELECT on Showtimes and ShowtimeSeats. EXECUTE on the three showtime procedures for scheduling writes. |
| TV3 Booking | SELECT on Bookings, Tickets and Payments plus shared catalog and inventory reads. EXECUTE on CreateBooking and CancelBookingAndRefund for transactional writes. |
| TV4 Reporting | SELECT on RevenueLedger. The movie query also reads Bookings, Showtimes and Movies through the existing role grants. |

## SQL verification on disposable databases

Initialize each target with the sequence above. Use the setup account and run from the repository root. This helper stops at the first SQL error.

```powershell
function Invoke-TestSql($db, $file) {
    sqlcmd -S $server -E -C -b -d $db -i $file
    if ($LASTEXITCODE -ne 0) { throw "$db failed at $file" }
}

# TV2: seeded schema, constraints, showtime procedures and trigger
Invoke-TestSql 'CineBook_Test' 'database/tests/01_verify_schema_and_constraints.sql'
Invoke-TestSql 'CineBook_Test' 'database/tests/02_test_showtime_procedures.sql'

# TV3: the fixture defines a temporary procedure needed in the SAME connection
sqlcmd -S $server -E -C -b -d CineBook_Test_TV3_local -i database/tests/booking_fixture.sql,database/tests/03_test_booking_procedures.sql
if ($LASTEXITCODE -ne 0) { throw 'Booking verification failed' }

# TV4: five reconciliation postings for Dec 1–2, 2026
Invoke-TestSql 'CineBook_Reporting_Test' 'database/tests/03_reporting_fixture.sql'
Invoke-TestSql 'CineBook_Reporting_Test' 'database/tests/04_verify_reporting.sql'
```

TV3's SQL suite creates its own room, seats and screenings. For concurrent bookings, follow the [two-session instructions](tests/booking_concurrency/README.md) on the dedicated booking database with READ_COMMITTED_SNAPSHOT OFF. TV1 exercises registration through its Maven suite below.

### TV4 Day 2 reporting

Keep the reporting fixture separate from booking tests. Use a freshly seeded reporting catalog for the HTTP assertions (Interstellar, Inception and Dune: Part Two have IDs 1, 2 and 3) and no unrelated payments on December 1–3, 2026. The fixture reuses its reserved room on a rerun. The SQL verifier includes `database/queries/01_daily_revenue.sql` and `database/queries/02_movie_revenue.sql` from the repository root. [Reporting verification](../docs/evidence/tv4-day3-reporting-api.md)

## Maven integration tests

Use Java 25 and the Maven Wrapper in `backend/`. Run each row separately with the indicated database, a user mapped there, and only that row's flag enabled.

| Module and suites | Database | Flag | Fixture and test-only permissions |
|---|---|---|---|
| TV1 SqlServerRegistrationTests + TV2 CinemaSqlServerTests & ShowtimeSqlServerTests | CineBook_Test | CINEBOOK_SQL_TESTS | Use the initialized catalog, auth seed and showtime procedures. Grant the separate test database user DELETE on UserRoles, Users, Movies, Seats, Rooms, ShowtimeSeats and Showtimes only in CineBook_Test for synthetic row cleanup (never on the runtime account or demo CineBook database). MovieGenres DELETE is already in the application role. |
| TV3 BookingSqlServerTests | CineBook_Test_TV3_local | CINEBOOK_BOOKING_SQL_TESTS | Run without concurrent writers. Provide an unsold scheduled screening and a screening more than one hour ahead with STANDARD and VIP seats free. The test user needs fixture UPDATE on Seats.IsActive and Showtimes.Status. Inventory updates roll back; purchases and refunds remain in this test database. |
| TV4 SqlServerReportingTests | CineBook_Reporting_Test | CINEBOOK_REPORTING_TESTS | Load the TV4 fixture above. Use the runtime role, seeded accounts and reporting view grant. |

Grant cleanup and fixture permissions directly to the **test database user** only in its disposable database. For example, in a fresh PowerShell session from the repository root, run the TV1/TV2 row as follows. Substitute the database, flag and login from the table for the other rows.

```powershell
$env:DB_URL = 'jdbc:sqlserver://localhost:1433;databaseName=CineBook_Test;encrypt=true;trustServerCertificate=true'
$env:DB_USERNAME = 'cinebook_test_runner'
$env:DB_PASSWORD = (Get-Credential -UserName $env:DB_USERNAME -Message 'Test SQL login').GetNetworkCredential().Password
$env:CINEBOOK_SQL_TESTS = 'true'
Push-Location backend
try {
    .\mvnw.cmd test
    if ($LASTEXITCODE -ne 0) { throw 'Maven tests failed' }
} finally {
    Pop-Location
    Remove-Item Env:CINEBOOK_SQL_TESTS
}
```
