# TV3 · Booking and transactions

Day 2 starts with two commands, `dbo.CreateBooking` and `dbo.CancelBookingAndRefund`. Online and counter sales share the first command. Read operations use parameterized JdbcTemplate queries. The [database design, §§7–8](database-design.md#7-transaction-and-concurrency-design) owns the procedure signatures, SQL error numbers and lock protocol.

## Database mapping

All identifiers below are SQL Server `int`. Times are UTC `datetime2(3)`, and monetary values are integer VND `bigint`. The [data dictionary](data-dictionary.md) specifies nullability, defaults and referenced keys.

| Relation | Columns used by TV3 | Purpose |
|---|---|---|
| Users | UserId (PK), Username nvarchar(64), FullName nvarchar(120), IsActive bit | Lookup and validate customers and staff. Check membership through UserRoles(UserId, RoleId) and Roles.RoleCode varchar(8). Return only identification fields to the counter. |
| Showtimes | ShowtimeId (PK), RoomId, StartUtc, Status varchar(10), StandardPrice, VipPrice | Validate status and start time, select the matching price. |
| ShowtimeSeats | ShowtimeId, SeatId (joint PK), RoomId | The two composite FKs share RoomId and require both the seat and screening to belong to that room. Join Seats for SeatCode nvarchar(16), IsActive bit and SeatTypeId, then SeatTypes for TypeCode varchar(8). |
| Bookings | BookingId (PK), CustomerId, StaffId (nullable), ShowtimeId, BookedUtc, Status varchar(10) | CustomerId and StaffId reference Users.UserId. Online sales have NULL StaffId. Each booking references one showtime. |
| Tickets | TicketId (PK), BookingId, ShowtimeId, SeatId, Price, Status varchar(10) | FKs (BookingId, ShowtimeId) and (ShowtimeId, SeatId) tie each sale to its header and inventory. Price is the purchase snapshot. |
| Payments | PaymentId (PK), BookingId, PaymentType varchar(7), PaymentStatus varchar(7), Amount, TransactionUtc | Successful charge and optional full refund. UNIQUE (BookingId, PaymentType) allows one of each. |

## API and ownership

The [API contract, §8](api-contract.md#8-booking-and-payment) defines JSON fields, pagination conventions and error statuses. Protected reads require an active session. Writes also require CSRF. All lookup/search inputs are bound parameters. No-match searches return an empty collection.

| Method and path | Access and main input | Database operation | Success and principal business errors |
|---|---|---|---|
| GET /api/showtimes/{id}/seats | Public; screening ID | Read Showtimes, ShowtimeSeats, Seats, SeatTypes. Test for a matching CONFIRMED Ticket. | 200 seat codes, types, prices and availability. SHOWTIME_NOT_FOUND for missing screening; reject cancelled screening. Viewing seats creates no hold. |
| POST /api/bookings | CUSTOMER; showtimeId, seatIds, paymentOutcome | CreateBooking on the mapped eligibility, inventory, booking and ledger tables. Actor and customer both come from session. | 201 header and tickets. SHOWTIME_NOT_FOUND, SHOWTIME_STARTED, SHOWTIME_CANCELLED, INVALID_SEAT_SELECTION, SEAT_UNAVAILABLE, PAYMENT_FAILED. Invalid outcome gives VALIDATION_ERROR. |
| GET /api/bookings/me | CUSTOMER; session actor, pagination | Select Bookings by CustomerId, join Showtimes and the single PAYMENT for the original total. | 200 own history including cancelled sales; invalid pagination gives VALIDATION_ERROR. |
| GET /api/bookings/{id} | Owner, ADMIN or STAFF; booking ID | Check Bookings.CustomerId before returning detail. Read Tickets/Seats and Payments separately per authorized booking. | 200 header, tickets and payment/refund summary; BOOKING_NOT_FOUND or ACCESS_DENIED. |
| POST /api/bookings/{id}/cancel | CUSTOMER owner; booking ID | CancelBookingAndRefund on Showtimes, Users/roles, Bookings, Tickets and Payments. | 200 bookingId, status and refundAmount; ACCESS_DENIED, BOOKING_NOT_FOUND, BOOKING_ALREADY_CANCELLED or CANCELLATION_DEADLINE_PASSED. |
| GET /api/staff/customers | STAFF; search and pagination | Search active Users with CUSTOMER membership via UserRoles/Roles. | 200 matching customer identifiers and names; VALIDATION_ERROR for invalid parameters. |
| POST /api/staff/bookings | STAFF; selected customerId plus online sale fields | Same CreateBooking command, with session staff actor and selected registered customer. | 201 header and tickets; same sale errors plus CUSTOMER_NOT_FOUND for missing/inactive customer. |
| GET /api/admin/bookings | ADMIN or STAFF; search and pagination | Search Bookings with customer identification from Users, screening from Showtimes and charge from Payments. Page once per booking. | 200 matching booking summaries; VALIDATION_ERROR for invalid parameters. |

**Layer handoff.** The controller validates DTOs, obtains `@AuthenticationPrincipal CineBookPrincipal actor` and passes `actor.userId()` to the service. Use `actor.getUsername()` for the login name and `actor.roles()` for role decisions. The service enforces detail ownership or the staff/admin read role, derives sale channel from the route, and maps database results to the existing DTOs. A client-supplied seller, owner or price has no authority. The repository binds queries, calls each command once and maps agreed errors to the API envelope. The procedure rechecks actor eligibility and cancellation ownership under lock. Constraints enforce the keys even during competing writes.

## Transaction checklist

1. **Bind the sale.** Pass ActorId, CustomerId, IsCounter, ShowtimeId, SeatIdsJson and PaymentOutcome in contract order. Serialize the validated seat list as one bound nvarchar(max) JSON array, e.g. `[1,3]`. In SQL, use OPENJSON (compatibility level 130+) to validate element types, positive int range, nonempty input and distinct IDs before joining. Check every requested ID.
2. **Lock and re-read.** Both commands own one READ COMMITTED transaction with XACT_ABORT ON and TRY/CATCH rollback. Take a transaction-owned exclusive `sys.sp_getapplock` on `Showtime:<ShowtimeId>` before row locks. Cancellation can first discover the immutable screening ID from the booking. Re-read under lock. Scheduling writers acquire `Room:<RoomId>` in ascending room order, then the same showtime lock. Booking/cancellation never acquire room locks. Use the shared database, principal and lock spelling.
3. **Complete a sale.** Recheck active customer and, for counter sales, active STAFF. Re-read screening status/start against server UTC time, active inventory, seat types and confirmed tickets. Hold mutable eligibility rows through commit as specified in the database design. Price from the two screening tariffs. SUCCESS commits one confirmed booking, one ticket per seat and one PAYMENT equal to the sum of Tickets.Price. FAILURE rolls back everything. UNIQUE (BookingId, SeatId) and the unique filtered index on (ShowtimeId, SeatId) for CONFIRMED tickets protect seat integrity.
4. **Cancel.** Require the owner, a CONFIRMED header and at least 30 minutes from post-lock server time to StartUtc. Mark the header and every ticket CANCELLED and insert one REFUND equal to the successful PAYMENT in the same transaction. The filtered index releases the seats while historical rows remain. A repeat sees the cancelled header.
5. Return only after commit. Roll back on a negative lock result, deadlock or write error. Retry only a known rollback. Never retry a sale blindly after an ambiguous commit. JdbcTemplate must not wrap these commands in another transaction.

## Acceptance cases

All cases are **NOT RUN**. Use a disposable test database. Unless overridden, use active accounts, a future SCHEDULED screening, free inventory, valid CSRF and simulated SUCCESS. For a rejected purchase verify unchanged booking, ticket and payment counts and seat availability. Use two independent SQL sessions for races.

| Test ID | Scenario | Preconditions | Action | Expected result |
|---|---|---|---|---|
| B01 | Single seat | One free Standard seat | Buy it online | 201; one ticket, one matching charge, session customer, NULL StaffId. |
| B02 | Multiple seats | Standard and VIP free | Buy both | One booking, two historical prices and one charge equal to their sum. |
| B03 | Competing buyers | Two customers, same free seat | Submit together | One commit; other gets SEAT_UNAVAILABLE (409). |
| B04 | Mixed valid and invalid list | One free seat | Submit its ID with a nonexistent ID | INVALID_SEAT_SELECTION (400); neither seat is sold. |
| B05 | Duplicate ID | One free seat | Submit its ID twice | INVALID_SEAT_SELECTION (400); no charge. |
| B06 | Foreign inventory | Seat exists only in another screening's room | Submit its ID | INVALID_SEAT_SELECTION (400). |
| B07 | Started | StartUtc reached | Buy | SHOWTIME_STARTED (409). |
| B08 | Cancelled screening | Status CANCELLED | Buy | SHOWTIME_CANCELLED (409). |
| B09 | Failed payment | Two free seats | Submit FAILURE | PAYMENT_FAILED (400); no header, ticket, charge or held seat. |
| B10 | Counter sale | Active STAFF and registered active CUSTOMER | Select customer and buy | 201; CustomerId is selected customer, StaffId is session actor. |
| B11 | Invalid counter customer | Missing ID, then inactive account | Attempt each sale | CUSTOMER_NOT_FOUND (404) for each. |
| B12 | Early cancellation | Confirmed multi-seat sale; over 30 minutes | Owner cancels | All tickets cancelled, both seats released, one full refund. |
| B13 | Exact cutoff | StartUtc exactly 30 minutes after evaluated server time | Evaluate boundary using a fixed timestamp in predicate test | Eligible at equality; expected outcome is full cancellation. |
| B14 | Late cancellation | Under 30 minutes at post-lock check | Owner cancels | CANCELLATION_DEADLINE_PASSED (409); sale intact. |
| B15 | Wrong customer | Another customer's booking | Request detail, then cancel | ACCESS_DENIED (403) for both; private data and ledger unchanged. |
| B16 | Double cancellation | One eligible booking | Submit two owner cancellations | One 200, one BOOKING_ALREADY_CANCELLED (409); exactly one REFUND. |
| B17 | Resale | Old booking cancelled | Another customer buys same seat | New confirmed ticket, old cancelled ticket and original ledger retained. |
| B18 | Sale vs showtime update | Unsold screening; update changes price | Race sale with eligible update | Sale first blocks update with SHOWTIME_CONFLICT; update first makes sale use the new committed price. |
| B19 | Sale vs showtime cancellation | Unsold screening | Race sale with eligible cancellation | Sale first blocks cancellation; cancellation first makes sale return SHOWTIME_CANCELLED. |

## Days 2–7

| Day | TV3 handoff |
|---|---|
| 2 | Implement CreateBooking and start transaction tests against TV2's DDL and fixtures. Prepare CancelBookingAndRefund and its SQL cases for Day 4 integration. |
| 3 | Wire availability, online booking, own history and authorized detail through JdbcTemplate and the P0 APIs. |
| 4 | Finish cancellation/refund, staff lookup, counter sale and staff search. Complete the customer/counter UI flows for integration. |
| 5 | Connect those screens to the integrated backend per the project plan. Run seat races, rollback and refund retry cases. |
| 6 | Fix failures, verify boundary/history/resale cases and record observed evidence. |
| 7 | Demo online and counter sales, a competing request and an eligible cancellation. |

The contracts are ready for Day 2. Executing DB tests depends on TV2 creating the shared tables, constraints and seed accounts. Authenticated browser tests also depend on TV1's Day 2 session handlers. [Project plan](project-plan.md)
