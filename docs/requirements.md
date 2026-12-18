# CineBook – Software Requirements Specification

**Version:** Seven-day MVP draft

## 1. Introduction

### 1.1. Purpose

This document defines the functional and non-functional requirements of CineBook, a web-based cinema management and ticket booking system developed for the Database Lab course.

### 1.2. Problem Statement

Cinema management involves managing movies, screening rooms, showtimes, seats, customers, bookings, and payments.

Poorly coordinated data management may result in duplicate seat bookings, overlapping showtimes, inaccurate revenue reports, and inconsistent transaction records.

CineBook addresses these problems through a centralized relational database and a web application.

### 1.3. Project Scope

The system supports cinema administration, ticket booking, simulated payments, booking cancellation, and business reporting.

The project emphasizes relational database design, data integrity, transaction management, advanced SQL, security, and query optimization.

P0 is required for the seven-day demo. P1 is deferred. All non-functional requirements below apply to the P0 workflows.

## 2. User Roles

### 2.1. Administrator

The administrator manages movies, rooms, seats, and showtimes and views bookings and revenue reports. Seed data supplies privileged accounts, roles and genres.

### 2.2. Staff

Staff members manage showtimes, sell tickets at the counter, search booking records, and view authorized booking details. Only customers may cancel their own eligible bookings.

### 2.3. Customer

Customers can browse movies, view showtimes, select seats, book tickets, complete simulated payments, view their booking history, and cancel eligible bookings.

## 3. Functional Requirements

### 3.1. User Management and Authentication

| ID | Requirement | Priority |
|---|---|---|
| FR01 | Customers can register an account. | P0 |
| FR02 | Users can log in using a username and password and can log out. | P0 |
| FR03 | Users can view and update their profiles. | P1 |
| FR04 | Administrators can manage user accounts. | P1 |
| FR05 | Administrators can assign authorized user roles. | P1 |
| FR06 | The system restricts operations according to user roles. | P0 |

### 3.2. Movie and Genre Management

| ID | Requirement | Priority |
|---|---|---|
| FR07 | Administrators can add new movies. | P0 |
| FR08 | Administrators can update movie information. | P0 |
| FR09 | Administrators can deactivate movies. | P0 |
| FR10 | Administrators can manage movie genres. | P1 |
| FR11 | A movie can be associated with multiple genres. | P0 |
| FR12 | Users can browse and search movies. | P0 |
| FR13 | Users can view movie details. | P0 |

### 3.3. Room and Seat Management

| ID | Requirement | Priority |
|---|---|---|
| FR14 | Removed – single-cinema scope. | — |
| FR15 | Administrators can list and create screening rooms. Room edits are P1. | P0 |
| FR16 | Administrators can view a room layout and add seats. Editing seats is P1. | P0 |
| FR17 | The system supports Standard and VIP seats. | P0 |
| FR18 | Administrators can deactivate unavailable rooms or seats. | P1 |

### 3.4. Showtime Management

| ID | Requirement | Priority |
|---|---|---|
| FR19 | Authorized users can create showtimes. | P0 |
| FR20 | Authorized users can update only a SCHEDULED showtime whose stored start is still in the future and for which no ticket has ever been sold. | P0 |
| FR21 | Authorized users can cancel only a SCHEDULED showtime that has not started and has no ticket history, including cancelled tickets. | P0 |
| FR22 | The system prevents overlapping showtimes, including a 15-minute cleaning interval. | P0 |
| FR23 | Users can search showtimes by movie and date. | P0 |
| FR24 | The system supports ticket prices for different seat types. | P0 |
| FR25 | Users can view seat availability for a showtime. | P0 |

### 3.5. Booking and Ticket Management

| ID | Requirement | Priority |
|---|---|---|
| FR26 | Customers can select a showtime. | P0 |
| FR27 | Customers can select one or more available seats. | P0 |
| FR28 | The system calculates the total booking amount. | P0 |
| FR29 | Customers can submit a booking request. | P0 |
| FR30 | The system prevents duplicate active seat bookings. | P0 |
| FR31 | The system creates a unique booking identifier. | P0 |
| FR32 | The system generates tickets after successful booking. | P0 |
| FR33 | Customers can view their own booking history. | P0 |
| FR34 | Authorized staff can search booking records. | P0 |
| FR35 | Customers can cancel eligible bookings at least 30 minutes before the showtime starts. | P0 |
| FR36 | The system releases seats after successful cancellation. | P0 |
| FR37 | Staff can create counter bookings for registered customers. | P0 |

### 3.6. Payment Management

| ID | Requirement | Priority |
|---|---|---|
| FR38 | The system supports simulated payments. | P0 |
| FR39 | The system records successful payment transactions. | P0 |
| FR40 | Failed payments must not confirm tickets. | P0 |
| FR41 | The system refunds 100% of the successful payment once per eligible whole-booking cancellation. | P0 |
| FR42 | Authorized users can view a payment/refund summary in booking details. Separate payment history is P1. | P0 |

### 3.7. Reporting and Statistics

| ID | Requirement | Priority |
|---|---|---|
| FR43 | Administrators can view daily revenue. Monthly aggregation is P1. | P0 |
| FR44 | Administrators can view net revenue and rank by movie for the selected date range in the same report. | P0 |
| FR45 | Administrators can view revenue by screening room. | P1 |
| FR46 | Administrators can view ticket sales statistics. | P1 |
| FR47 | Administrators can view seat occupancy rates. | P1 |
| FR48 | A standalone movie rankings report is optional. FR44 includes the rank in the P0 movie revenue report. | P1 |
| FR49 | Administrators can filter reports by date range. | P0 |
| FR50 | Administrators can export reports to CSV. | P1 |

### 3.8. Audit Management

| ID | Requirement | Priority |
|---|---|---|
| FR51 | The system records important booking changes. | P1 |
| FR52 | The system records important showtime changes. | P1 |
| FR53 | Administrators can view authorized audit information. | P1 |

## 4. Non-functional Requirements

### 4.1. Data Integrity

- NFR01: Primary keys must uniquely identify records.
- NFR02: Foreign keys must maintain referential integrity.
- NFR03: Invalid data must be rejected through appropriate constraints and validation.
- NFR04: Target Third Normal Form (3NF). Eleven tables meet 3NF. For ShowtimeSeats, Tickets and Payments, retain the redundancy and integrity safeguards documented in the [normalization analysis](normalization.md).

### 4.2. Reliability and Transaction Management

- NFR05: Booking operations must be atomic.
- NFR06: Failed transactions must not leave partial booking records.
- NFR07: Concurrent booking requests must not create duplicate active tickets for the same seat and showtime.
- NFR08: Concurrent showtime creation must not violate scheduling rules.

### 4.3. Security

- NFR09: Passwords must be stored using secure password hashing.
- NFR10: SQL queries involving user input must use parameterized statements.
- NFR11: Unauthorized operations must be rejected.
- NFR12: Customers must not access another customer's private booking records.
- NFR13: Database credentials must not be committed to source control.
- NFR14: Database accounts must follow the principle of least privilege.

### 4.4. Performance

- NFR15: Frequently executed queries should be evaluated for index optimization.
- NFR16: Performance evaluation must compare query results, logical reads, execution plans, and execution time.
- NFR17: At least one selected query should demonstrate reduced logical reads after optimization.

### 4.5. Usability

- NFR18: The web interface must provide clear navigation.
- NFR19: Available and unavailable seats must be visually distinguishable.
- NFR20: Invalid operations must return understandable error messages.
- NFR21: Successful bookings must display a booking identifier and ticket information.

### 4.6. Maintainability

- NFR22: Source code must be organized into separate application layers.
- NFR23: Database schema and SQL objects must be maintained through version-controlled scripts.
- NFR24: REST APIs must be documented.
- NFR25: Database installation and application setup instructions must be provided.

### 4.7. Recoverability

- NFR26: The team must demonstrate database backup and restore using a test database.

## 5. Data Requirements

The proposed database contains the following entities:

| Data Category | Proposed Entities |
|---|---|
| User Management | Users, Roles, UserRoles |
| Movie Management | Movies, Genres, MovieGenres |
| Room and Seat Management | Rooms, Seats, SeatTypes |
| Showtime Management | Showtimes, ShowtimeSeats |
| Booking Management | Bookings, Tickets, Payments |
| Audit Management (P1) | AuditLogs |

The final entities and attributes will be confirmed during database design.

## 6. Database Concepts

The project intends to apply:

- Entity–Relationship modeling.
- Relational schema design.
- Functional dependencies and normalization.
- Primary keys, foreign keys, and integrity constraints.
- SQL joins, subqueries, aggregation, and set operations.
- Views.
- Stored procedures.
- Functions.
- Triggers.
- Transactions and concurrency control.
- Indexes and query processing.
- Database users, roles, and permissions.
- Window functions.

Only implemented and verified concepts will be included in the final evaluation.

## 7. Out of Scope

- Multi-branch cinema management and guest bookings.
- Android and iOS applications.
- Real banking and payment gateway integration.
- AI-based movie recommendations.
- Food and beverage inventory management.
- External cinema system integration.
- Email and SMS notification services.
- Complex promotion and loyalty programs.

## 8. Assumptions

- The system manages a single cinema.
- Each booking belongs to one showtime.
- Each booking may contain multiple tickets.
- Payment and refund operations are simulated.
- Historical transaction records are preserved.
- The application uses Microsoft SQL Server as its relational database.

## 9. Acceptance Criteria

Use a fresh test database and record actual outcomes. P1 screens, reports and endpoints are outside the acceptance run.

- Exercise each P0 requirement through the API and demonstrate the main flows from the web UI. Register, sign in, browse, select Standard/VIP seats, pay, and view the booking identifier, tickets and history. Repeat a sale at the counter for an existing active customer.
- With seeded admin/staff accounts, create rooms, seats, movies and showtimes. Reject invalid keys, duplicate room/seat codes, seats from a different room and nonpositive prices. Keep historical prices and records.
- Race overlapping showtime writes for one room. At most one may commit. Reject a gap under 15 minutes and allow exactly 15. Verify both update and cancellation reject an unsold screening at its stored start time, including when a request waited for a lock past that boundary. Reject both operations on an already cancelled screening. After a sale, reject showtime updates and cancellation even if all tickets were subsequently cancelled.
- Race two purchases for the same seat. Only one may commit. An unavailable seat in a multi-seat request or a failed payment must leave no partial sale or reserved seats.
- Allow an owner to cancel exactly 30 minutes before the start and reject later requests. Verify release of all seats, preserved history and the full refund in one transaction. Retry cancellation and verify a single refund.
- Reject unauthenticated protected requests, role violations, another customer's booking access and state changes without a valid CSRF token. Verify logout invalidates the session.
- Reconcile daily and per-movie revenue over the same date range against successful payments less successful refunds, each on its own transaction date. Exclude failed payments. In the movie report, verify that net totals of 300, 300 and 200 produce ranks 1, 1 and 2 using `DENSE_RANK()` in SQL.
- Document the normalized schema and SQL objects, compare plans, logical reads and timings on identical data before/after indexing, verify equal query results and demonstrate reduced reads on one query. Restore a test backup and check restored records.


## 10. Approval

This document is a draft baseline for team review before database implementation.
