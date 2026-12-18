# CineBook – System Architecture

**Version:** 1.0  
**Course:** Database Lab  
**Status:** Proposed Architecture

## 1. Architecture Overview

CineBook is a web-based cinema management and ticket booking system designed using a three-tier architecture.

The system manages a single cinema with multiple screening rooms and supports three user roles: Admin, Staff, and Customer.

The architecture emphasizes relational database design, data integrity, transaction management, security, and query optimization.

## 2. Three-tier Architecture

### 2.1. Presentation Tier

Technologies:

- HTML
- CSS
- JavaScript
- Bootstrap
- Chart.js (P1 dashboard charts)

Responsibilities:

- Display user interfaces.
- Collect and validate user input.
- Communicate with backend REST APIs.
- Display movie information and showtimes.
- Provide seat selection and booking interfaces.
- Display management forms and daily and per-movie revenue reports.

The frontend must not connect directly to the database.

### 2.2. Application Tier

Technologies:

- Java 25
- Spring Boot 4.2.0
- Spring MVC
- Spring JdbcTemplate
- Spring Security
- Maven

Responsibilities:

- Provide REST API endpoints.
- Authenticate and authorize users.
- Validate incoming requests.
- Coordinate business operations.
- Execute parameterized SQL statements.
- Invoke stored procedures.
- Handle application errors.
- Return structured JSON responses.

### 2.3. Data Tier

Technologies:

- Microsoft SQL Server
- Transact-SQL
- SQL Server Management Studio

Responsibilities:

- Store and manage relational data.
- Enforce primary and foreign key constraints.
- Enforce business-related data constraints.
- Prevent duplicate active seat bookings.
- Prevent conflicting showtimes.
- Manage booking and cancellation transactions.
- Provide reporting queries and database views.
- Maintain indexes and database permissions.

## 3. Backend Layered Architecture

### 3.1. Controller Layer

Receives HTTP requests, validates request formats, invokes service methods, and returns HTTP responses.

### 3.2. Service Layer

Coordinates business operations, validates business conditions, and enforces application-level authorization.

### 3.3. Repository Layer

Communicates with SQL Server using Spring JdbcTemplate.

Repositories execute parameterized SQL queries and invoke stored procedures.

### 3.4. Model Layer

Represents application data structures corresponding to database entities and query results.

### 3.5. DTO Layer

Defines request and response objects for communication between the frontend and backend.

Sensitive database fields must not be exposed through API responses.

## 4. System Modules

| Module | Responsibility | Owner |
|---|---|---|
| Authentication and Authorization | User accounts, login, roles, and permissions | Member 1 |
| Cinema Management | Movies, genres, rooms, seats, and showtimes | Member 2 |
| Booking and Payment | Ticket booking, cancellation, simulated payments, and refunds | Member 3 |
| Reporting and Analytics | Daily and per-movie revenue and query optimization | Member 4 |

## 5. Database Access Strategy

Spring JdbcTemplate is selected as the primary database access mechanism.

This approach provides explicit control over SQL queries and supports the educational objectives of the Database Lab course.

Database access includes:

- Parameterized SQL statements.
- SQL joins and subqueries.
- Aggregation and window functions.
- Views.
- Stored procedures.
- User-defined functions.

Database schema and SQL objects must be maintained through version-controlled SQL scripts.

## 6. Transaction Management

Critical operations must be executed atomically.

### 6.1. Booking Transaction

The booking procedure must:

1. Validate the customer and showtime.
2. Revalidate seat availability.
3. Retrieve authoritative ticket prices.
4. Create booking and ticket records.
5. Process the simulated payment outcome.
6. Confirm the booking and tickets.
7. Commit the transaction.

If any required operation fails, the transaction must be rolled back.

### 6.2. Cancellation Transaction

The cancellation procedure must:

1. Validate booking ownership and status.
2. Validate the cancellation deadline.
3. Cancel the entire booking and all its tickets.
4. Release associated seats.
5. Record one refund for 100% of the successful payment.
6. Commit the transaction.

### 6.3. Showtime Transaction

Showtime creation must validate room availability and enforce a minimum cleaning interval of 15 minutes.

Serialize same-room scheduling writes. After taking the room and screening locks, permit update or cancellation only for a SCHEDULED screening with a future stored start (server UTC time) and no ticket history.

### 6.4. Transaction Ownership

For critical stored procedures, SQL Server is responsible for managing the transaction boundary.

The application must not introduce conflicting transaction boundaries around these procedures.

The [database design](database-design.md#7-transaction-and-concurrency-design) defines the isolation level and lock order.

## 7. Security Architecture

The system applies security at both application and database levels.

### 7.1. Application Security

- Username and password authentication with a server session and CSRF tokens for state-changing requests.
- BCrypt password hashing.
- Role-based access control.
- Server-side authorization.
- Booking ownership validation.
- Input validation.
- Protected administrative endpoints.

### 7.2. Database Security

- Parameterized SQL statements.
- Least-privilege database accounts.
- Database users, roles, and permissions.
- Restricted access to sensitive tables.
- Controlled execution of stored procedures.
- Database credentials stored outside source control.

Application user roles and SQL Server database roles are separate security mechanisms.

## 8. API Communication

The frontend communicates with the backend through REST APIs.

- Protocol: HTTP for local development and HTTPS for public deployment.
- Data format: JSON.
- API prefix: /api.
- Standard HTTP methods: GET, POST, PUT, PATCH, DELETE.

Common response status codes:

| Status | Meaning |
|---|---|
| 200 | Successful request |
| 201 | Resource created |
| 400 | Invalid request |
| 401 | Authentication required |
| 403 | Access denied |
| 404 | Resource not found |
| 409 | Business or data conflict |
| 500 | Internal server error |

## 9. Frontend Deployment

For the initial implementation, the web frontend and Spring Boot backend should be served through the same origin.

This simplifies session-based authentication, API communication, and local development.

The web directory contains the frontend source files. The final integration process will make these files available through the application.

## 10. Development Environment

| Component | Environment |
|---|---|
| Database Server | Local Microsoft SQL Server |
| Database Management | SSMS |
| Backend Server | Spring Boot |
| Backend Build Tool | Maven |
| Frontend | Web Browser |
| API Testing | Postman |
| Version Control | Git and GitHub |

## 11. Architecture Constraints

- The project is a web application only.
- The system manages a single cinema.
- Android and iOS development are outside the project scope.
- Payment processing is simulated.
- No external payment gateway is required.
- Database integrity must not depend solely on frontend validation.
- Sensitive credentials must not be committed to GitHub.

## 12. Architecture Decisions

| ID | Decision | Rationale |
|---|---|---|
| ADR01 | Three-tier architecture | Separate presentation, application, and data responsibilities |
| ADR02 | Spring JdbcTemplate | Explicit SQL control |
| ADR03 | SQL Server stored procedures | Reliable execution of critical database operations |
| ADR04 | REST API and JSON | Standard frontend-backend communication |
| ADR05 | Modular monolithic backend | Reduce deployment and integration complexity |
| ADR06 | Simulated payment | Avoid external payment dependencies |
| ADR07 | Same-origin web deployment | Simplify authentication and integration |
| ADR08 | Session-based authentication | Suitable for a web-only application |

## 13. Pending Technical Decisions

- Remaining API request and response structures outside the finalized contracts.
- Deployment environment.

These details will be finalized during implementation and team review.
