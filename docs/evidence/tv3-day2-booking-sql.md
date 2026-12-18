# TV3 Day 2 handoff — Bookings, tickets and payments

On 17 December 2026, HEAD on `feature/booking` and the remote branches `develop` and `feature/booking` pointed to `90a17039f50e95049fd2ad2a0d85deb677b27add`. The implementation uses TV2’s schema and was checked against sections 7–8 of the database design, booking cases B01–B19, the business rules, the data dictionary and the API contract.

## Day 3–4 integration contract

| Procedure and parameters in call order | Result sets after commit |
|---|---|
| dbo.CreateBooking(@ActorId int, @CustomerId int, @IsCounter bit, @ShowtimeId int, @SeatIdsJson nvarchar(max), @PaymentOutcome varchar(8)) | First result set — BookingId, ShowtimeId, Status, TotalAmount. Second result set — TicketId, SeatCode, Price, ordered by TicketId ascending. |
| dbo.CancelBookingAndRefund(@ActorId int, @BookingId int) | BookingId, Status, RefundAmount |

Call the procedures through JDBC on an autocommit connection. Derive the actor from the authenticated principal and the sales channel from the route. Validate DTO field types and lengths before binding, since SQL Server may coerce values. For online sales, pass the same ID for the actor and customer. For counter sales, pass the staff ID from the session and the selected customer ID. Bind JSON as Unicode and VND amounts as Java long values. Read both result sets from CreateBooking. The procedure captures its results locally and returns them after COMMIT. The booking detail and history endpoints must enforce their own read permissions.

## Business rules and transactions

- Each procedure owns a READ COMMITTED transaction with XACT_ABORT ON. The CATCH block rolls back if XACT_STATE() is nonzero and rethrows the error. Both procedures reject calls inside an existing transaction.
- TV3 takes an exclusive, transaction-owned application lock on `Showtime:<id>` under the public principal in the same database as TV2, with a 10-second timeout. TV2 locks the room before the showtime. TV3 locks only the showtime. Cancellation first reads the immutable ShowtimeId, then acquires the application lock and rereads the booking under an update lock.
- HOLDLOCK protects the account, membership, role, showtime, inventory, seat and seat-type rows used to determine eligibility. STANDARD and VIP prices come from the locked showtime. The procedure checks every JSON element’s type and range, rejects duplicate IDs and verifies that every seat is in inventory, active and unsold. Composite foreign keys enforce the room, showtime, booking and ticket relationships.
- FAILURE occurs after ticket insertion and rolls back both the header and the tickets. SUCCESS records one PAYMENT equal to the sum of the inserted ticket prices. UX_Tickets_ActiveSeat permits one CONFIRMED ticket per seat per showtime. Errors 2601 and 2627 map to 51012 only when they identify the affected table and this index.
- An active CUSTOMER who owns the booking can cancel it in full when `StartUtc >= DATEADD(minute,30,@now)`. The procedure reads @now as UTC datetime2(3) after locking. It marks the header and all tickets CANCELLED, preserves the original prices and copies the PAYMENT amount to the REFUND. The Showtime lock, the status recheck and UNIQUE (BookingId, PaymentType) prevent duplicate refunds. TV4 recognizes revenue using each posting’s TransactionUtc.

| SQL | API code | Target HTTP status |
|---|---|---|
| 51001 | ACCESS_DENIED | 403 |
| 51002 | VALIDATION_ERROR | 400 |
| 51007 | SHOWTIME_NOT_FOUND | 404 |
| 51008 | CUSTOMER_NOT_FOUND | 404 |
| 51009 | SHOWTIME_STARTED | 409 |
| 51010 | SHOWTIME_CANCELLED | 409 |
| 51011 | INVALID_SEAT_SELECTION | 400 |
| 51012 | SEAT_UNAVAILABLE | 409 |
| 51013 | PAYMENT_FAILED | 400 |
| 51014 | BOOKING_NOT_FOUND | 404 |
| 51015 | BOOKING_ALREADY_CANCELLED | 409 |
| 51016 | CANCELLATION_DEADLINE_PASSED | 409 |

TV2 uses 51099 when the application lock cannot be acquired. The backend maps transient lock or connection failures to 503 and unexpected SQL errors to 500, logs the details internally and returns the API error envelope. Consider a retry only after confirming rollback. If the connection drops during commit, reconcile the sale before resubmitting it.

## Installation and test runs in SSMS

Enable **Query → SQLCMD Mode** and use a dedicated test database. TV2’s tests/00_create_test_database.sql drops CineBook_Test if it exists. That database already existed during verification, so the run used the script’s CREATE, USE and compatibility check with a fresh name. To rerun only the tests, select the TV3 database used for this run. For a fresh installation, the following example creates a database from master. If the name already exists, the script stops. Choose a fresh name and update the existence check, CREATE and USE statements together.

Before running this block, replace every `<repo-root>` with the absolute path to your local CineBook checkout (the directory containing `database`).

```sql
:on error exit
USE master;
GO
IF DB_ID(N'CineBook_Test_TV3_local') IS NOT NULL THROW 53000,'Choose a fresh test database name.',1;
CREATE DATABASE CineBook_Test_TV3_local;
GO
USE CineBook_Test_TV3_local;
GO
:r "<repo-root>\database\schema\01_auth_tables.sql"
:r "<repo-root>\database\seed\01_seed_auth.sql"
:r "<repo-root>\database\schema\02_cinema_tables.sql"
:r "<repo-root>\database\schema\03_booking_payment_tables.sql"
:r "<repo-root>\database\indexes\01_integrity_indexes.sql"
:r "<repo-root>\database\seed\02_seed_cinema_catalog.sql"
:r "<repo-root>\database\procedures\01_showtime_procedures.sql"
:r "<repo-root>\database\triggers\01_showtime_triggers.sql"
:r "<repo-root>\database\seed\03_seed_demo_showtimes.sql"
:r "<repo-root>\database\security\01_tv2_app_role_grants_template.sql"
:r "<repo-root>\database\tests\01_verify_schema_and_constraints.sql"
:r "<repo-root>\database\tests\02_test_showtime_procedures.sql"
:r "<repo-root>\database\procedures\02_booking_procedures.sql"
:r "<repo-root>\database\tests\booking_fixture.sql"
:r "<repo-root>\database\tests\03_test_booking_procedures.sql"
```

Use a fresh connection for each test run to initialize the temporary procedures. Open two additional query windows for the concurrency suite. [Session A/B instructions](../../database/tests/booking_concurrency/README.md)

## Observed results

The tests ran on local SQL Server 17.0.1000.7 in CineBook_Test_TV3_e57caa6be074 at compatibility level 170, using Windows Authentication with `sqlcmd -E -C -b`. DB_URL, DB_USERNAME and DB_PASSWORD were unset. Both TV2 suites passed before the TV3 suite ran. The final count was 14 tables and 58 columns. The test database was retained for reconciliation.

| ID | Test type | Expected | Actual | Status |
|---|---|---|---|---|
| B01 | Integration | One online STANDARD ticket | Booking 16, ticket 22, PAYMENT 70000, StaffId NULL | PASS |
| B02 | Integration | Two tickets and one PAYMENT | Booking 14, tickets 19 and 20 priced at 70000 and 110000, total 180000 | PASS |
| B03 | Two sessions | One purchase succeeds | Showtime 43 had one booking and one ticket. B received 51012. | PASS |
| B04–B06 | Integration | Reject a mix of valid and invalid IDs, duplicate IDs or a seat from another room | All three returned 51011. Data matched the pre-call snapshots. | PASS |
| B07/B08 | Integration | Reject started and cancelled showtimes | Returned 51009 and 51010 respectively. Data matched the snapshots. | PASS |
| B09 | Integration | Roll back a multi-seat purchase on FAILURE | Returned 51013. All three tables matched their snapshots. Both seats could then be purchased. | PASS |
| B10/B11 | Integration | Record the seller and customer and reject invalid customers | Booking 15 recorded staff01 and customer02. All three invalid customer cases returned 51008. | PASS |
| B12 | Integration | Cancel all tickets, refund the full amount and preserve history | Booking 14 had two CANCELLED tickets and a REFUND of 180000 after a seat type change. | PASS |
| B13 | Predicate | Allow cancellation with exactly 30 minutes remaining | With fixed timestamps, equality passed and one millisecond below the cutoff failed. | PASS |
| B14 | Integration | Reject cancellation with less than 30 minutes remaining | Returned 51016. The header, ticket and charge matched their snapshots. | PASS |
| B15 | SQL integration | Only the owner can cancel | Another customer and a staff member both received 51001. | PASS |
| B16 | Two sessions | Exactly one REFUND | Booking 19 had one REFUND of 70000. B received 51015. | PASS |
| B17 | Integration | Resell the seat and preserve its historical price | The seat sold again for 110000. The original ticket retained its price of 70000. | PASS |
| B18 | Two sessions, both orders | A sale prevents an update. A sale after an update uses the new price. | The update returned 51006 for showtime 45. Showtime 46 sold at 99000. | PASS |
| B19 | Two sessions, both orders | A sale prevents showtime cancellation. Cancelling first prevents the sale. | Cancellation returned 51006 for showtime 47. The sale returned 51010 for showtime 48, which had zero bookings. | PASS |
| Additional cases | Integration | Validate JSON, role, actor, outcome, IDs, inactive or sold seats and repeat cancellation | ERROR_NUMBER matched expectations, all three tables matched their snapshots, and @@TRANCOUNT and XACT_STATE() were both zero. | PASS |
| REFUND write failure | Integration | Preserve the unique constraint error and roll back the header and tickets | A conflicting fixture REFUND triggered 2627. Cancellation succeeded after the fixture posting was removed. | PASS |
| HTTP, CSRF and B15 detail access | Web/JDBC | Principal, read authorization and HTTP responses follow the API contract | Scheduled for Days 3–5 | NOT RUN |

The first concurrency run timed out because the runner waited for buffered stdout before opening B. The final run started two independent connections and confirmed the lock in SQL. Both sessions exited with code 0. Supply SQL file paths through the input list or absolute :r paths in SSMS.

## Handoff to TV1, TV2 and TV4

TV1 should add the following statements to the shared permissions script, verify the runtime account’s effective permissions and reserve direct writes to Bookings, Tickets and Payments for the setup owner. The two runtime grants are pending.

```sql
GRANT EXECUTE ON dbo.CreateBooking TO cinebook_app_role;
GRANT EXECUTE ON dbo.CancelBookingAndRefund TO cinebook_app_role;
```

TV2 can use the B18 and B19 results for showtime integration. TV4 can reconcile individual PAYMENT and REFUND postings. SQL verification is complete on the test database. JdbcTemplate integration, CSRF checks, booking detail authorization and end-to-end HTTP tests are scheduled for Days 3–5.
