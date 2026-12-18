# CineBook – Project Plan

## 1. Project Information

| Item | Description |
|---|---|
| Project Name | CineBook |
| Project Type | Cinema Management and Ticket Booking System |
| Course | Database Lab |
| Team Size | 4 members |
| Duration | 7 implementation days after the Sprint 1 foundation |
| Development Approach | Database-first |
| Application Type | Web Application |

## 2. Project Objectives

- Design and implement a normalized relational database.
- Ensure data integrity and consistency.
- Manage movies, rooms, seats, and showtimes at a single cinema.
- Implement a reliable ticket booking system.
- Prevent duplicate seat bookings and overlapping showtimes.
- Provide revenue reports and business statistics.
- Apply advanced SQL techniques.
- Evaluate database performance and query optimization.
- Develop a functional web application connected to SQL Server.

## 3. Technology Stack

| Component | Technology |
|---|---|
| Database | Microsoft SQL Server |
| Database Management | SSMS |
| Query Language | T-SQL |
| Backend | Java 25, Spring Boot 4.2.0 |
| Database Access | Spring JdbcTemplate |
| Security | Spring Security |
| Frontend | HTML, CSS, JavaScript |
| UI Framework | Bootstrap |
| Data Visualization | Chart.js (P1) |
| API Testing | Postman |
| Version Control | Git and GitHub |
| Project Management | GitHub Projects |

## 4. Team Responsibilities

### Member 1 – Team Leader & System Architect

- Project planning and requirement analysis.
- System architecture.
- Backend initialization.
- User management and username authentication.
- Application and database authorization.
- API contract management.
- System integration.
- Security testing and documentation.

### Member 2 – Database Design & Management

- Conceptual and logical database design.
- ER diagrams and relational schema.
- Functional dependencies and normalization.
- Database constraints and seed data.
- Movie, room, seat, and showtime management.
- Showtime conflict prevention.
- Database integrity testing.

### Member 3 – Booking & Transaction

- Booking workflow and business rules.
- Booking, ticket, and payment database design.
- Stored procedures for booking and cancellation.
- Transaction and concurrency management.
- Simulated payment processing.
- Customer website.
- Booking and rollback testing.

### Member 4 – Analytics & Database Optimization

- Reporting requirements.
- Advanced SQL queries.
- Views and functions.
- Window functions.
- Index design and query optimization.
- Admin revenue page (daily and by movie).
- Performance evaluation.
- Integration testing and database backup.

## 5. Development Roadmap

The Sprint 1 documentation and backend scaffold are the starting point. Only the database creation script and health routes are present for setup. Use the P0 rows in the [requirements](requirements.md) and [API contract](api-contract.md) as the delivery checklist.

| Day | Member 1 · Security & integration | Member 2 · Schema & management | Member 3 · Transactions & booking | Member 4 · Reports & optimization |
|---|---|---|---|---|
| 1 | Confirm roles, session/CSRF flow and DTOs | Lead ERD, keys, 3NF, data dictionary and status review | Agree inventory keys, refund constraints, locks and procedure signatures with M2 | Map transaction dates to ledger fields and prepare expected totals |
| 2 | Implement registration, login, logout, identity and CSRF | Write schema, constraints and seed users, roles, genres, rooms and seat types | Build booking procedure against agreed keys and authoritative prices | Prepare report fixtures, expected sums and baseline query |
| 3 | Enforce route roles and wire same-origin login | Implement movies, room/seat lists and creation, genre lookup | Wire seat availability, online booking, history and detail | Implement both revenue APIs and rank movies by net revenue with `DENSE_RANK()` |
| 4 | Integrate management forms and test role boundaries | Implement showtime inventory and serialized schedule writes with cleaning gap | Implement cancellation/refund, staff lookup, counter booking and staff search | Build admin revenue page and reconcile refunds against ledger |
| 5 | Integrate browser flows, session renewal and error handling | Exercise schedule races, invalid keys and booked-showtime guards | Connect customer and counter screens; exercise seat races, failures and refund retries | Capture query plans/reads/timings, tune index and compare results |
| 6 | Run role, CSRF and end-to-end checks; coordinate fixes | Rebuild database from scripts and verify constraints and permissions | Verify rollback, cancellation boundaries, historical prices and seat reuse | Verify report boundaries, backup and restore; collect actual evidence |
| 7 | Run clean setup and lead demo | Present ERD, normalization, SQL objects and schedule enforcement | Demonstrate online/counter sales, a conflict and cancellation | Present reconciled revenue and measured optimization; finish evidence |

**Day 1 handoff.** Use the [finalized MVP database choices](business-rules.md#10-finalized-mvp-database-choices) to design the schema and procedures. M2 and the affected owners record the agreed schema, inventory keys, active-ticket uniqueness and historical prices. M3 and M4 verify that payments and refunds support both revenue queries. Agree the locking strategy and procedure inputs, outputs and errors before implementing dependent writes.

## 6. Git Workflow

Use `main` for reviewed releases and `develop` for integration. Each member works on one primary feature branch throughout the seven days.

| Member | Feature branch |
|---|---|
| 1 | `feature/authentication` |
| 2 | `feature/cinema-management` |
| 3 | `feature/booking` |
| 4 | `feature/reporting` |

Group related commits into a pull request to `develop` and have a teammate review it before merging. GitHub Issues are optional for tracking blockers or coordinating work across members.

Database schema changes require approval from the database design owner and affected module owners.

## 7. Definition of Done

A task is considered complete when:

- Its acceptance criteria are satisfied.
- Source code or documentation is committed.
- Relevant tests have passed.
- A Pull Request has been reviewed.
- Required evidence is recorded.
- The changes are merged into develop.

## 8. Success Criteria

- No duplicate active seat bookings in concurrency tests.
- No overlapping active showtimes in the same room.
- Failed booking transactions leave no partial data.
- Database integrity tests pass.
- Revenue reports match transaction records.
- Unauthorized operations are rejected.
- At least one relevant query demonstrates reduced logical reads after index optimization.
- All mandatory features are completed.

## 9. Final Deliverables

- Database design documentation.
- SQL implementation scripts.
- Spring Boot backend.
- Web frontend.
- API documentation.
- Database testing report.
- Performance evaluation report.
- Installation and user guides.
- Final presentation.
- Live demonstration and backup video.

## 10. Project Status

Sprint 1 foundation prepared. The seven-day schedule is planned work.

The project plan is subject to team review and approval.
