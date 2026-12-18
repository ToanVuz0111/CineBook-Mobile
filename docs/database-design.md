# CineBook – Day 1 database design

## 1. Database design overview

This is the implementation handoff for SQL Server, Spring Boot 4.2.0 and JdbcTemplate on Java 25. The current database script creates the database and the backend health repository checks connectivity. The following tables, indexes and procedure contracts are Day 2 work. Scope follows [business rules v1.2](business-rules.md) and the [P0 API](api-contract.md).

## 2. Entity relationship model

The [Mermaid ERD](diagrams/erd.md) shows the 14 entities. A physical seat belongs to a room. A showtime seat identifies one seat admitted to one screening. A ticket records an actual sale of that seat. This distinction allows resale after cancellation while retaining every original ticket.

## 3. Relational schema

All relations use dbo. The [data dictionary](data-dictionary.md) specifies SQL types, nullability, defaults, checks and ordered FK targets. All FKs use NO ACTION for updates and deletes. IDs are immutable. Historical records remain in place when accounts or catalog entries become inactive.

| Relation | Columns in implementation order |
|---|---|
| Users | UserId, Username, PasswordHash, FullName, Email, IsActive |
| Roles | RoleId, RoleCode |
| UserRoles | UserId, RoleId |
| Movies | MovieId, Title, DurationMinutes, ReleaseDate, IsActive |
| Genres | GenreId, GenreName |
| MovieGenres | MovieId, GenreId |
| Rooms | RoomId, RoomCode, IsActive |
| SeatTypes | SeatTypeId, TypeCode |
| Seats | SeatId, RoomId, SeatCode, SeatTypeId, IsActive |
| Showtimes | ShowtimeId, MovieId, RoomId, StartUtc, EndUtc, StandardPrice, VipPrice, Status |
| ShowtimeSeats | ShowtimeId, SeatId, RoomId |
| Bookings | BookingId, CustomerId, StaffId, ShowtimeId, BookedUtc, Status |
| Tickets | TicketId, BookingId, ShowtimeId, SeatId, Price, Status |
| Payments | PaymentId, BookingId, PaymentType, PaymentStatus, Amount, TransactionUtc |

## 4. Relationships and cardinalities

- Users and Roles meet through UserRoles. Each committed user has one or more memberships and a role may be unused. Movies and Genres meet through MovieGenres with zero or more associations on either side. Each membership references exactly one parent on each side.
- Each seat requires one room and one seat type. Each showtime requires one movie and one room. Each parent may exist before it has children. ShowtimeSeats joins one screening to zero or more seats, taking the active layout at scheduling time. A seat may occur in many screenings.
- A booking requires one customer and one screening. Each may have many bookings. StaffId is optional for online bookings and required for counter sales. Staff and customer are separate references to Users. Each committed booking has at least one ticket, one charge and zero or one refund. A ticket references exactly one booking and one seat inventory row. Payment rows each belong to one booking.

## 5. Integrity constraints

| Invariant | Mechanism and enforcement boundary |
|---|---|
| Inventory seat belongs to the screening room | ShowtimeSeats shares RoomId across FK (ShowtimeId, RoomId) → Showtimes and FK (SeatId, RoomId) → Seats. Parent UNIQUE pairs in the dictionary make both valid SQL Server FK targets. |
| Every ticket is for its booking's screening | Tickets shares ShowtimeId across FK (BookingId, ShowtimeId) → Bookings and FK (ShowtimeId, SeatId) → ShowtimeSeats. A cross-screening ticket fails even if the seat exists in both screenings. |
| One active ticket per seat | Unique filtered index on Tickets (ShowtimeId, SeatId) WHERE Status = 'CONFIRMED'. UNIQUE (BookingId, SeatId) also rejects duplicate seats within one sale. Validate the entire input before inserting. |
| Resale preserves history | Cancellation switches all tickets to CANCELLED in one transaction. Their rows leave the filtered index. A future booking inserts a new ticket under its own BookingId. |
| At most one successful charge and refund | Payments accepts only SUCCESS and UNIQUE (BookingId, PaymentType). Procedures require exactly one charge at commit and copy its Amount for the sole refund. |
| Price at purchase | Resolve the tariff from Showtimes and Seats → SeatTypes; insert the numeric value into Tickets.Price. The app has no write path to revise sold prices. Historical totals sum ticket prices or read the unique charge. |
| A sale freezes the showtime | Under the screening lock, search Tickets by ShowtimeId across **all** statuses. Reject modification or cancellation on any match. An active-only index cannot answer this question on its own. |
| No overlapping screenings | Serialize same-room scheduling decisions, including the first screening in an empty room. Use the interval predicate in section 7 before writing. |

## 6. Business rule enforcement

PKs identify rows, FKs establish references, and the dictionary specifies domain, uniqueness and required-value constraints. Cross-row checks such as minimum children, customer roles, and exact refund amounts belong to authorized write paths.

- TV1 registers Users and the single CUSTOMER membership atomically. Seed ADMIN/STAFF with BCrypt hashes. Only seed/admin-authorized paths may grant roles. Every authenticated operation requires an active account. Web sessions provide identity, roles and CSRF protection. The service validates ownership on private reads and the cancellation procedure repeats the owner check on writes.
- TV2 uses active flags, validates nonblank labels and trims usernames/codes. Keep all history. Stage movie and genre-association changes in one transaction. New showtimes require active movie and room, positive prices, a future start, and the cleaning gap. Snapshot EndUtc from runtime and inventory from active seats in the same transaction.
- TV3 validates active customer and, for counter sales, active staff membership. Verify seat activity again at sale. No seat hold, partial cancellation, failed ledger row or audit table is needed. Only procedures write booking, ticket and payment rows. Grant the runtime principal EXECUTE on critical procedures and scoped read/management permissions; keep direct DML on protected tables with the setup owner.
- TV4 restricts reports to ADMIN and binds UTC range parameters. All amounts are integer VND. Store UTC in datetime2(3), convert offset-bearing API input before binding, and attach the local offset on output. All application SQL uses bound JdbcTemplate parameters.

## 7. Transaction and concurrency design

Each command procedure owns one short SQL Server transaction at READ COMMITTED. Use XACT_ABORT ON, TRY/CATCH, rollback on error and return success only after commit. JdbcTemplate invokes the procedure once without an enclosing application transaction. Do not wait for browser input while holding locks.

**Lock order.** Scheduling writers use `sys.sp_getapplock` to acquire transaction-owned exclusive application locks named `Room:<RoomId>` in ascending numeric RoomId order (both rooms for a move), then `Showtime:<ShowtimeId>` for an existing screening. Booking and cancellation take only the showtime lock before changing data. They never request a room lock. All calls use the same database, principal and exact lock-name spelling. For an update/move, discover the old room with an ordinary committed read, acquire locks, then re-read. If the old room changed, roll back and restart with the correct room pair. For booking cancellation, look up the immutable screening through BookingId, then re-read the booking under the screening lock. Acquire business row locks only after these application locks. The protocol serializes buyers within one screening and still permits sales for different screenings. A negative lock return or deadlock aborts the transaction. Retry only a known rollback, never an ambiguous committed sale. [SQL Server application locks](https://learn.microsoft.com/en-us/sql/relational-databases/system-stored-procedures/sp-getapplock-transact-sql)

**Booking.** Under the screening lock, load customer and optional seller and verify active roles. Read the locked screening and server UTC time; reject CANCELLED or started screenings. Validate a nonempty list of distinct integer seat IDs. Match every ID to inventory, active Seats and its type. Check the confirmed-ticket index, choose StandardPrice or VipPrice, and capture each price. Hold shared locks through commit on the account, membership and catalog rows used for mutable eligibility checks (HOLDLOCK). Compute the charge from the selected prices. On simulated failure roll back the entire operation. On success insert one confirmed header, all confirmed tickets and one successful PAYMENT, then commit. If either a seat conflict or a write failure occurs, the losing request leaves no rows. A second buyer waits, rechecks committed state, and receives SEAT_UNAVAILABLE if the first buyer won.

**Cancellation.** After acquiring the screening lock, verify active session owner, booking status and server time. Allow `StartUtc >= DATEADD(minute, 30, @NowUtc)`, with @NowUtc taken after locking. Read the single PAYMENT, mark the header and every ticket CANCELLED, and insert a REFUND for its entire Amount. Commit all changes together. Retried requests see CANCELLED and receive BOOKING_ALREADY_CANCELLED. The lifetime unique ledger key also rejects a second refund.

**Scheduling.** Lock target room(s) and existing screening as above. For create/update read the active room, active movie, runtime and active layout under locks held through commit. Validate a future start, positive prices, and compute the new end from runtime. Against other SCHEDULED rows in the target room, reject when both `NewStartUtc < DATEADD(minute,15,EndUtc)` and `StartUtc < DATEADD(minute,15,NewEndUtc)`. Exclude the edited row. Equality at either boundary allows exactly 15 minutes. For update/cancel, read server UTC time after acquiring the room and screening locks inside the transaction. Require stored Status = 'SCHEDULED', stored StartUtc > server UTC time, and zero Tickets of any status. An update proposing a future start still fails if the original screening has started. A scheduled screening has ended when EndUtc is reached. For an update remove its unsold inventory before changing the room, then rebuild from the new layout in the same transaction. Cancel by changing Status only. Two creates for an empty room take the same room lock; the second evaluates the first committed interval. Booking and modification of the same screening take the same screening lock before checking sales history.

## 8. Stored procedure contracts

All signatures use dbo. IDs are int. The server supplies the actor from the authenticated session. TV1 enforces ADMIN/STAFF on scheduling routes, CUSTOMER on online sales and STAFF on counter sales. The procedures recheck active roles. Result columns below use PascalCase in SQL and map to camelCase JSON. For scheduling results, serialize StartUtc and EndUtc as startTime and endTime with an ISO 8601 timezone offset. Bind parameters by the order shown. Each call uses the transaction in section 7.

| Procedure | Inputs (ordered) | Success result |
|---|---|---|
| CreateShowtime | @ActorId int, @MovieId int, @RoomId int, @StartUtc datetime2(3), @StandardPrice bigint, @VipPrice bigint | One row: ShowtimeId, MovieId, RoomId, StartUtc, EndUtc, StandardPrice, VipPrice, Status. HTTP 201. |
| UpdateShowtime | @ActorId int, @ShowtimeId int, then the same five movie/room/time/price inputs as CreateShowtime | Same row, HTTP 200. Full replacement of eligible schedule fields. |
| CancelShowtime | @ActorId int, @ShowtimeId int | One row: ShowtimeId, Status. HTTP 200. |
| CreateBooking | @ActorId int, @CustomerId int, @IsCounter bit, @ShowtimeId int, @SeatIdsJson nvarchar(max), @PaymentOutcome varchar(8) | Header result: BookingId, ShowtimeId, Status, TotalAmount. Second result: TicketId, SeatCode, Price per ticket, ordered by TicketId. TV3 nests these rows under tickets. HTTP 201. |
| CancelBookingAndRefund | @ActorId int, @BookingId int | One row: BookingId, Status, RefundAmount. HTTP 200. |

The route sets @IsCounter and the actor, never the browser. Online passes the session ID as both actor and customer and stores NULL StaffId. Counter passes the selected active customer and stores the session actor as StaffId. For @SeatIdsJson, serialize the validated API array (e.g. `[1,3]`) and bind one Unicode string with JdbcTemplate. In the procedure require a JSON array, use OPENJSON with its type information, reject empty, repeated, noninteger, nonpositive or out-of-int-range elements before joining inventory. Do not silently discard bad IDs. Use database compatibility level 130 or higher. For the simulated outcome use SUCCESS or FAILURE as input, never store FAILURE. [SQL Server OPENJSON](https://learn.microsoft.com/en-us/sql/relational-databases/json/convert-json-data-to-rows-and-columns-with-openjson-sql-server)

**Failure mapping.** Each procedure rolls back before signaling a known business error. TV3/TV2 map stable SQL error numbers from THROW to the API code and HTTP status below. Responses use the existing code/message envelope. A controller handles authentication failure (401) and CSRF/role denial (403). Unexpected SQL errors map to generic 500. Return 503 for transient database unavailability.

| Procedures | SQL error → API code (HTTP) | Condition |
|---|---|---|
| All | 51001 ACCESS_DENIED (403), 51002 VALIDATION_ERROR (400) | Inactive/unauthorized actor or invalid input fields |
| Create/UpdateShowtime | 51003 INVALID_MOVIE (400), 51004 INVALID_ROOM (400), 51005 INVALID_PRICE (400) | Missing/inactive reference or nonpositive price; invalid/past start uses 51002 |
| Create/Update/CancelShowtime | 51006 SHOWTIME_CONFLICT (409) | Overlap, prior sale, non-SCHEDULED status or stored screening start already reached |
| Commands needing an existing screening | 51007 SHOWTIME_NOT_FOUND (404) | Missing screening |
| CreateBooking | 51008 CUSTOMER_NOT_FOUND (404), 51009 SHOWTIME_STARTED (409), 51010 SHOWTIME_CANCELLED (409) | Missing/inactive counter customer, past start or cancelled screening |
| CreateBooking | 51011 INVALID_SEAT_SELECTION (400), 51012 SEAT_UNAVAILABLE (409), 51013 PAYMENT_FAILED (400) | Invalid list or foreign seat; inactive or sold inventory seat; simulated payment failure. Translate a confirmed-seat unique-index collision to 51012. |
| CancelBookingAndRefund | 51014 BOOKING_NOT_FOUND (404), 51015 BOOKING_ALREADY_CANCELLED (409), 51016 CANCELLATION_DEADLINE_PASSED (409) | Missing booking, repeat request or under 30 minutes remaining. Another owner's request uses 51001. |

## 9. Index design

**Required.** Build the PKs and UNIQUE constraints in the dictionary and the filtered unique ticket index in section 5. Username lookup, movie detail by ID, per-room seat codes, showtime inventory lookup, per-booking ticket lookup and per-booking payment lookup already have suitable leading keys. Reuse them.

**Performance candidates for TV4.** Evaluate Showtimes (MovieId, StartUtc) for date-filtered listings, Showtimes (RoomId, StartUtc) INCLUDE (EndUtc, Status) for schedule checks, Tickets (ShowtimeId) for all-status sales history, Bookings (CustomerId, BookedUtc DESC) for history, and Payments (TransactionUtc) INCLUDE (BookingId, PaymentType, Amount) for reports. Measure title search separately: a leading-wildcard search may scan even with a title index. Compare actual plans, logical reads and STATISTICS IO/TIME on the same data and verify equal results before retaining extra indexes. No measurements have been taken.

## 10. Reporting data model

Start with one row per Payments.PaymentId. Filter PaymentStatus = 'SUCCESS' and TransactionUtc in [start, end). Convert local midnight on from and midnight on the day after to in Asia/Ho_Chi_Minh to UTC in Java. Group daily by the corresponding local date. Add PAYMENT amounts to gross, REFUND amounts to refunds, and subtract refunds to get net. A refund after midnight belongs to its own local day, even when the payment was the day before.

For movie totals join Payments → Bookings → Showtimes → Movies by their many-to-one keys. Joining to Tickets here would multiply a charge by ticket count. Aggregate by MovieId and Title first, then apply DENSE_RANK() OVER (ORDER BY NetRevenue DESC). Order the response by rank and MovieId. Use the same filtered ledger for report header totals. A two-ticket charge of 185000 followed by a full refund on the next local day contributes +185000 then −185000, and zero net across both days.

## 11. Database initialization order

1. Run the existing database/schema/00_create_database.sql. Check database compatibility for OPENJSON.
2. Create Users, Roles, Movies, Genres, Rooms and SeatTypes. Then UserRoles, MovieGenres, Seats and Showtimes, followed by ShowtimeSeats, Bookings, Tickets and Payments. Create referenced UNIQUE pairs with parents and the filtered ticket index before opening the write paths.
3. Seed three roles, two seat types, genres and active demo accounts with hashed passwords and role memberships. Add demo catalog, rooms and seats. Use procedures for transactional demo fixtures after installing them.
4. Install procedures, reporting queries/views, least-privilege grants and any indexes justified by measurements. Validate installation and concurrency on a disposable database.

## 12. Design decisions and trade-offs

Keep the original 14 tables. Two price columns on Showtimes match the fixed two seat types and the existing API. StaffId nullability captures the sale channel. Bookings uses BookingId as its public integer identifier. No duplicated booking total or mutable availability flag. A room witness column and shared screening keys provide enforceable cross-table integrity. The [normalization analysis](normalization.md) describes all three exceptions.

## 13. Module handoff

| Owner | Start Day 2 with |
|---|---|
| TV1 · Authentication | Register Users.Username, PasswordHash, FullName and Email with UserRoles in one transaction. Login reads UserId, IsActive and hashed password by Username; join UserRoles.RoleId → Roles.RoleId for RoleCode. Derive actor IDs from the session. |
| TV2 · Management | Build the dictionary keys first. Use Movies.DurationMinutes and IsActive, MovieGenres/Genres, Rooms.RoomCode, Seats.SeatCode and SeatTypeId. Own Showtimes and ShowtimeSeats and the three schedule procedures. Map catalog IsActive to API status ACTIVE/INACTIVE. |
| TV3 · Booking | Read inventory via ShowtimeSeats → Seats → SeatTypes, apply the matching tariff, and exclude confirmed Tickets for availability. Own Bookings, Tickets, Payments and both booking procedures. Apply role/owner restrictions to detail and history; read TotalAmount from the PAYMENT row. |
| TV4 · Reports | Use Payments.TransactionUtc, Amount, PaymentType, PaymentStatus and BookingId; join through Bookings.ShowtimeId and Showtimes.MovieId to Movies.Title. Reconcile daily and movie totals against the same ledger and verify rank ties and cross-day refunds. |

**First verification cases.** Try wrong-room inventory and a ticket for another screening, duplicate IDs, simultaneous purchases of one seat, competing schedules with gaps of 14 and 15 minutes, modification after cancellation of all sold tickets, a failed multi-seat payment, owner cancellation at exactly 30 minutes, concurrent refund retries, and resale of the released seat. Record actual results during implementation.
