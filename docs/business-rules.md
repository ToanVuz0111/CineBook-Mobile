# CineBook – Business Rules

**Version:** 1.2

**Status:** MVP business decisions finalized.

## 1. Confirmed Business Decisions

| ID | Decision |
|---|---|
| DEC01 | The system manages a single cinema with multiple screening rooms. |
| DEC02 | Customers can cancel eligible bookings at least 30 minutes before the showtime starts. |
| DEC03 | A minimum cleaning interval of 15 minutes is required between consecutive showtimes in the same room. |
| DEC04 | The system supports Standard and VIP seats. |
| DEC05 | Payment processing is simulated with successful and failed outcomes. |
| DEC06 | Users authenticate using a username and password. |
| DEC07 | Counter bookings require an existing registered customer account. |

All seven decisions apply to P0. P1 defers screens or workflows while retaining the rules that constrain the data.

- BR05–BR07 apply to seeded roles and genres. Role administration and genre maintenance screens are P1.
- BR17–BR18 still apply to inactive rooms and seats. Status management screens are P1.
- BR26–BR27 prohibit modifying or cancelling a showtime after its first ticket sale, even if every ticket is later cancelled.
- BR45–BR46 and BR48–BR49 apply to both P0 revenue reports. BR58 covers daily and movie grouping in P0. Room and monthly grouping and BR47 occupancy reporting are P1.

## 2. User Management

| ID | Business Rule |
|---|---|
| BR01 | Each user must have a unique username. |
| BR02 | Each user must have at least one authorized role. Public registration assigns CUSTOMER only. |
| BR03 | Inactive accounts cannot perform authenticated operations. |
| BR04 | Customers can only access their own private booking records. |
| BR05 | Only authorized administrators can manage user roles. |
| BR50 | Passwords must be securely hashed before being stored. |
| BR51 | Public registration must assign the Customer role only. |
| BR63 | ADMIN and STAFF accounts are initialized through seed data in the MVP. |

## 3. Movie Management

| ID | Business Rule |
|---|---|
| BR06 | A movie can belong to multiple genres. |
| BR07 | A genre can be associated with multiple movies. |
| BR08 | Movie duration must be greater than zero. |
| BR09 | Movies referenced by historical transactions must not be physically deleted. |

## 4. Room and Seat Management

| ID | Business Rule |
|---|---|
| BR10 | The system manages a single cinema containing multiple screening rooms. |
| BR11 | All screening rooms belong to the same cinema. |
| BR12 | A screening room can contain multiple seats. |
| BR13 | Each seat belongs to exactly one screening room. |
| BR14 | Each seat has exactly one seat type. |
| BR15 | Seat codes must be unique within the same screening room. |
| BR16 | Room codes must be unique throughout the system. |
| BR17 | Inactive rooms cannot receive new showtimes. |
| BR18 | Inactive seats cannot be included in new bookings. |
| BR52 | Supported seat types are Standard and VIP. |

## 5. Showtime Management

| ID | Business Rule |
|---|---|
| BR19 | Each showtime is associated with exactly one movie. |
| BR20 | Each showtime takes place in exactly one screening room. |
| BR21 | Showtime end time must be later than start time. |
| BR22 | Active showtimes in the same room must not overlap, including the required cleaning interval. |
| BR23 | Seats assigned to a showtime must belong to its screening room. |
| BR24 | Sellable ticket prices must be greater than zero. |
| BR25 | Neither customers nor staff may create bookings for showtimes that have started or been cancelled. |
| BR26 | Only a SCHEDULED showtime with a future start and no ticket sales may be modified. Cancelled tickets count as sales. |
| BR27 | Only a SCHEDULED showtime with a future start and no ticket sales may be cancelled. Cancelled tickets count as sales. |
| BR53 | A minimum interval of 15 minutes must be maintained between consecutive active showtimes in the same room. |
| BR65 | New showtimes require an active movie, an active screening room, and a start time in the future. |

## 6. Booking and Ticket Management

| ID | Business Rule |
|---|---|
| BR28 | Every booking must belong to an existing active customer account. |
| BR29 | Each confirmed booking must contain at least one ticket. |
| BR30 | All tickets within a booking must belong to the same showtime. |
| BR31 | A seat can have at most one active ticket for a specific showtime. |
| BR32 | A booking request containing multiple seats must succeed or fail as a whole. |
| BR33 | Booking amounts must be calculated from authoritative database prices. |
| BR34 | Ticket prices at the time of booking must be preserved. |
| BR35 | A successful booking must generate a unique booking identifier. |
| BR36 | Only the booking owner may cancel an entire confirmed booking at least 30 minutes before the showtime starts. |
| BR37 | Successfully cancelled tickets must release their associated seats. |
| BR38 | Historical booking and ticket records must be preserved. |
| BR54 | Staff must identify an existing active customer account before creating a counter booking. |
| BR55 | Counter bookings must follow the same seat availability and transaction rules as online bookings. |
| BR59 | Selecting seats in the frontend does not reserve them. Seat availability must be revalidated within the booking transaction. |
| BR60 | Partial ticket cancellation is not supported. Cancellation applies to the entire booking. |
| BR64 | A booking request must not contain duplicate seat identifiers. |

## 7. Payment Management

| ID | Business Rule |
|---|---|
| BR39 | Each payment transaction must reference an existing booking. |
| BR40 | Payment transaction amounts must be positive. |
| BR41 | Bookings and tickets are confirmed only after successful simulated payment. |
| BR42 | Failed booking or payment operations must roll back the entire booking transaction. |
| BR43 | An eligible cancellation refunds 100% of the successful payment. |
| BR44 | Each booking may receive at most one successful refund. Repeated cancellation requests must not create duplicate refunds. |
| BR56 | Payment processing must support simulated success and failure outcomes. |
| BR57 | Failed payments must not leave reserved seats. Temporary seat reservations are not supported. |
| BR61 | All monetary amounts use VND and are stored as integers. |

## 8. Reporting

| ID | Business Rule |
|---|---|
| BR45 | Net revenue equals successful payment amounts minus successful refund amounts. |
| BR46 | Failed payments must not contribute to revenue. |
| BR47 | Occupancy rate is calculated from active booked seats divided by sellable seats for the relevant showtime. |
| BR48 | Revenue reports use payment and refund transaction timestamps, consistent local reporting dates, and half-open UTC query intervals. |
| BR49 | Only authorized administrators can access business revenue reports. |
| BR58 | P0 revenue reports are grouped by day and movie. Monthly, room-based and occupancy reports are P1. |
| BR62 | Timestamps are stored in UTC and displayed using Asia/Ho_Chi_Minh. |

## 9. MVP Enforcement Strategy

Use primary keys for row identity, foreign keys for references, and UNIQUE, CHECK and NOT NULL constraints for data validity. Repositories use parameterized SQL with JdbcTemplate.

| Business Rule | Enforcement |
|---|---|
| BR01 | UNIQUE constraint |
| BR06–BR07 | Junction table and foreign keys |
| BR08 | CHECK constraint |
| BR13–BR14 | Foreign keys and NOT NULL |
| BR15 | Composite UNIQUE constraint |
| BR16 | UNIQUE constraint |
| BR21 | CHECK constraint |
| BR22, BR53 | Serialize same-room scheduling writes and check the 15-minute interval inside the transaction |
| BR23 | Composite foreign keys or equivalent validated constraints |
| BR24 | CHECK constraint |
| BR28 | Foreign key and active customer-role validation |
| BR30 | Composite foreign keys or equivalent validated constraints |
| BR31 | Unique filtered index or equivalent database-enforced uniqueness for active tickets per showtime and seat |
| BR26–BR27, BR32, BR59, BR64 | Use consistent locking for competing purchases and showtime changes. Reject duplicate seat IDs and recheck availability inside the atomic booking transaction. After acquiring the scheduling locks, compare the stored start with current server UTC time and check status and all ticket history inside the transaction. |
| BR33–BR34 | Stored procedure and historical price storage |
| BR36 | Validate ownership and the inclusive 30-minute deadline using server time inside the cancellation transaction |
| BR37 | Cancel the entire booking, release seats and record the full refund in one atomic transaction |
| BR41–BR44 | Roll back failed bookings and payments. Enforce at most one successful refund per booking in the database, including concurrent requests. |
| BR45–BR48 | SQL views, functions, and reporting queries |
| BR58 | Apply `DENSE_RANK()` to per-movie net revenue totals for the reporting period. |
| BR49 | Application authorization and database permissions |
| BR50 | BCrypt password hashing for registered and seeded accounts |
| BR51 | Application authorization and controlled registration |
| BR52 | SeatTypes reference table |
| BR54–BR55 | Counter-booking service and booking procedure |
| BR56–BR57 | Simulated payment and transaction rollback |

## 10. Finalized MVP Database Choices

| Topic | Finalized choice |
|---|---|
| Eligible booking cancellation | Refund 100% of the successful payment once, in the same transaction as cancellation and seat release. |
| Cancellation scope | Cancel the entire booking. Partial ticket cancellation is not supported. |
| Cancellation deadline | Cancellation is allowed when the showtime starts at least 30 minutes after the current server time, including exactly 30 minutes. |
| Booking status | CONFIRMED, CANCELLED |
| Ticket status | CONFIRMED, CANCELLED |
| Payment type | PAYMENT, REFUND |
| Payment status | SUCCESS only. |
| Showtime status | SCHEDULED, CANCELLED. A scheduled screening has ended when server UTC time reaches EndUtc. |
| Failed simulated payment | Roll back the entire booking transaction. Do not persist failed bookings, tickets, payments, or failure audit entries. |
| Showtime modification | Apply BR26 to the stored schedule before accepting the new values. |
| Showtime cancellation | Apply BR27 before changing the status to CANCELLED. |
| Staff cancellation | Not supported. Customers cancel their own eligible bookings. |
| Temporary seat reservation | Not supported. Seat selection in the frontend does not reserve seats. Availability is validated again inside the booking transaction. |
| Account initialization | Public registration creates CUSTOMER accounts only. ADMIN and STAFF accounts are initialized through seed data using securely hashed passwords. |
| Currency | VND. Store monetary amounts as integers. |
| Ticket pricing | Prices are defined per showtime and seat type. Preserve the actual ticket price at purchase time. |
| AuditLogs | Excluded from the MVP. Preserve historical booking, ticket, payment and refund records. |
| Time zone | Store timestamps in UTC. Display timestamps and interpret reporting dates using Asia/Ho_Chi_Minh. |
| Revenue recognition | Recognize successful payments and refunds on their respective transaction dates. Net revenue equals successful payments minus successful refunds. |
| Reporting scope | Daily revenue and revenue by movie with DENSE_RANK(). |

The [database design](database-design.md) specifies the agreed keys, indexes, locking protocol and stored procedure contracts.
