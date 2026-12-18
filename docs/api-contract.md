# CineBook – REST API Contract

**Version:** 1.0 Draft  
**Task:** TL06  
**Course:** Database Lab

## 1. Overview

This document defines the REST API contract between the CineBook frontend and backend.

CineBook manages a single cinema with multiple screening rooms, Standard and VIP seats, and simulated payment processing.

The seven-day target is 32 required method/path pairs (P0), including the two existing health routes. Sections 6–9 cover 30 planned application endpoints. P1 rows preserve the remaining contract for later work. All paths below are relative to the base URL.

Base URL: `http://localhost:8080/api`

## 2. API Conventions

- REST-based communication.
- JSON request and response bodies.
- camelCase JSON properties.
- Plural resource names.
- Integer resource identifiers.
- ISO 8601 date and time formats.
- Showtime timestamps include a UTC offset.
- Business reporting uses the Asia/Ho_Chi_Minh time zone.
- Monetary amounts are represented in VND using integer JSON values.
- Password hashes and database credentials must never appear in API responses.

## 3. Authentication and Authorization

The application uses session-based authentication with Spring Security.

Supported application roles:

- ADMIN
- STAFF
- CUSTOMER

Authenticated requests use the session cookie issued after successful login.

State-changing requests must include a valid CSRF token on every POST, PUT, PATCH and DELETE, including login, registration and logout.

The CSRF endpoint provides the token and its expected request header name. The frontend must obtain a fresh token after authentication or logout when required.

Authorization must be enforced on the server.

Customers can only access their own private booking records.

Public registration assigns the CUSTOMER role automatically.

## 4. HTTP Status Codes

| Code | Description |
|---|---|
| 200 | Successful request |
| 201 | Resource created |
| 204 | Successful request without a response body |
| 400 | Invalid request or simulated payment failure |
| 401 | Authentication required or invalid credentials |
| 403 | Access denied |
| 404 | Resource not found |
| 409 | Data or business conflict |
| 500 | Unexpected internal server error |
| 503 | Service unavailable |

## 5. Error Response Format

Example:

```json
{
    "code": "SEAT_UNAVAILABLE",
    "message": "One or more selected seats are unavailable."
}
```

Validation errors may include a fieldErrors property.

Internal exception details and SQL statements must not be exposed to clients.

## 6. Authentication and User Management

Owner: Member 1.

| Method | Endpoint | Access | Scope |
|---|---|---|---|
| POST | /auth/register | Public | P0 |
| POST | /auth/login | Public | P0 |
| POST | /auth/logout | Authenticated | P0 |
| GET | /auth/me | Authenticated | P0 |
| GET | /auth/csrf | Public | P0 |
| GET | /users/me | Authenticated | P1 |
| PUT | /users/me | Authenticated | P1 |
| PUT | /users/me/password | Authenticated | P1 |
| GET | /admin/users | ADMIN | P1 |
| GET | /admin/users/{id} | ADMIN | P1 |
| PATCH | /admin/users/{id}/status | ADMIN | P1 |
| PUT | /admin/users/{id}/roles | ADMIN | P1 |
| GET | /admin/roles | ADMIN | P1 |

### 6.1. Register

POST /auth/register

Request:

```json
{
    "username": "customer01",
    "password": "ExamplePassword123!",
    "fullName": "Nguyen Van A",
    "email": "customer@example.com"
}
```

Success: HTTP 201.

```json
{
    "userId": 101,
    "username": "customer01",
    "fullName": "Nguyen Van A",
    "roles": ["CUSTOMER"]
}
```

Errors: VALIDATION_ERROR, USERNAME_ALREADY_EXISTS.

### 6.2. Login

POST /auth/login

Request:

```json
{
    "username": "customer01",
    "password": "ExamplePassword123!"
}
```

Success: HTTP 200.

```json
{
    "userId": 101,
    "username": "customer01",
    "roles": ["CUSTOMER"]
}
```

The server establishes an authenticated session.

Errors: INVALID_CREDENTIALS, ACCESS_DENIED.

### 6.3. CSRF Token

GET /auth/csrf

Success: HTTP 200.

```json
{
    "headerName": "X-CSRF-TOKEN",
    "token": "example-token"
}
```

### Session usage and integration

For same-origin writes, retain the session cookie and send the CSRF token in the header returned by `GET /api/auth/csrf`. Fetch a fresh token after login and after logout.

- Registration creates the user and CUSTOMER membership atomically. The case-insensitive username constraint determines which concurrent registration succeeds. Login changes the session ID and clears the previous CSRF token. Protected requests recheck the session user's active status. A revoked session receives HTTP 401.
- **TV2/TV3/TV4:** On a protected controller method inject `@AuthenticationPrincipal CineBookPrincipal actor`. Pass `actor.userId()` to the service or stored procedure. Use `actor.getUsername()` and `actor.roles().contains(Role.STAFF)` where needed. SQL role codes map to authorities such as `ROLE_STAFF`. For counter sales the selected customer ID is a separate input. TV3 must compare booking ownership to the session actor for customer detail and cancellation. Return response DTOs to the browser.
- `GET /api/auth/me` returns HTTP 200 with the login response fields (`userId`, `username`, `roles`) or HTTP 401 without a valid session. `POST /api/auth/logout` clears the context, invalidates the session and its CSRF token, expires the session cookie and returns HTTP 204 with an empty body.

### 6.4. Update User Roles (P1)

PUT /admin/users/{id}/roles

Request:

```json
{
    "roles": ["STAFF"]
}
```

Success: HTTP 200.

The server validates role names and administrative permissions.

## 7. Movie and Showtime Management

Owner: Member 2.

| Method | Endpoint | Access | Scope |
|---|---|---|---|
| GET | /movies | Public | P0 |
| GET | /movies/{id} | Public | P0 |
| POST | /movies | ADMIN | P0 |
| PUT | /movies/{id} | ADMIN | P0 |
| PATCH | /movies/{id}/status | ADMIN | P0 |
| GET | /genres | Public | P0 |
| POST | /genres | ADMIN | P1 |
| PUT | /genres/{id} | ADMIN | P1 |
| DELETE | /genres/{id} | ADMIN | P1 |
| GET | /rooms | ADMIN, STAFF | P0 |
| GET | /rooms/{id} | ADMIN, STAFF | P1 |
| POST | /rooms | ADMIN | P0 |
| PUT | /rooms/{id} | ADMIN | P1 |
| PATCH | /rooms/{id}/status | ADMIN | P1 |
| GET | /rooms/{id}/seats | ADMIN, STAFF | P0 |
| POST | /rooms/{id}/seats | ADMIN | P0 |
| PUT | /seats/{id} | ADMIN | P1 |
| PATCH | /seats/{id}/status | ADMIN | P1 |
| GET | /seat-types | ADMIN, STAFF | P1 |
| GET | /showtimes | Public | P0 |
| GET | /showtimes/{id} | Public | P0 |
| POST | /showtimes | ADMIN, STAFF | P0 |
| PUT | /showtimes/{id} | ADMIN, STAFF | P0 |
| POST | /showtimes/{id}/cancel | ADMIN, STAFF | P0 |

P0 management screens can list and create rooms and seats, associate movies with seeded genres, and use Standard/VIP reference data. For updates and cancellation, check the stored showtime inside the transaction after acquiring the locks. It must be SCHEDULED, its stored start must be strictly later than current server UTC time, and it must have no ticket history, including cancelled tickets. A failed eligibility check returns SHOWTIME_CONFLICT (409).

### 7.1. Movie Representation

```json
{
    "movieId": 1,
    "title": "Interstellar",
    "durationMinutes": 169,
    "releaseDate": "2014-11-07",
    "genres": ["Science Fiction", "Adventure"],
    "status": "ACTIVE"
}
```

#### 7.1.1. Movies and Genres (P0)

- `GET /movies` (Public): supports `page` (default `0`, must be `>= 0`), `size` (default `20`, `1..100`), optional `search` (title substring, max 200 chars), and optional `status` (`ACTIVE` or `INACTIVE`). Returns HTTP 200 with the paginated envelope in Section 10 (`items`, `page`, `size`, `totalElements`, `totalPages`), ordered by `movieId ASC`. Requests past the end of the result set return `items: []` without error.
- `GET /movies/{id}` (Public): returns HTTP 200 with the Movie Representation above, or `404 MOVIE_NOT_FOUND`.
- `POST /movies` (`ADMIN`, CSRF required) and `PUT /movies/{id}` (`ADMIN`, CSRF required): accept the request below and create/update the movie and its `MovieGenres` associations atomically. `POST` returns HTTP 201; `PUT` returns HTTP 200 (or `404 MOVIE_NOT_FOUND`).

```json
{
    "title": "Interstellar",
    "durationMinutes": 169,
    "releaseDate": "2014-11-07",
    "genreIds": [2, 6]
}
```

Validation: `title` nonblank (max 200), `durationMinutes` integer `1..1440`, `releaseDate` optional ISO date (`YYYY-MM-DD`), `genreIds` 1–20 distinct positive existing genre IDs.

- `PATCH /movies/{id}/status` (`ADMIN`, CSRF required): accepts `{"status": "ACTIVE"}` or `{"status": "INACTIVE"}` and returns HTTP 200 with the updated Movie Representation (or `404 MOVIE_NOT_FOUND`).
- `GET /genres` (Public): returns HTTP 200 with the seeded genre list ordered by `genreName ASC, genreId ASC`:

```json
[
    { "genreId": 1, "genreName": "Action" },
    { "genreId": 2, "genreName": "Adventure" }
]
```

#### 7.1.2. Rooms and Seats (P0)

- `GET /rooms` (`ADMIN`, `STAFF`): returns HTTP 200 with all screening rooms ordered by `roomCode ASC, roomId ASC`:

```json
[
    {
        "roomId": 1,
        "roomCode": "ROOM-01",
        "status": "ACTIVE",
        "seatCount": 40
    }
]
```

- `POST /rooms` (`ADMIN`, CSRF required): accepts `{"roomCode": "ROOM-04"}` (nonblank, max 32 chars) and returns HTTP 201 with the created room object (`seatCount: 0`), or `409 ROOM_CODE_ALREADY_EXISTS`.
- `GET /rooms/{id}/seats` (`ADMIN`, `STAFF`): returns HTTP 200 with the room layout ordered by `seatCode ASC, seatId ASC` (or `404 ROOM_NOT_FOUND`):

```json
{
    "roomId": 1,
    "roomCode": "ROOM-01",
    "status": "ACTIVE",
    "seats": [
        {
            "seatId": 1,
            "roomId": 1,
            "seatCode": "A01",
            "seatType": "STANDARD",
            "status": "ACTIVE"
        }
    ]
}
```

- `POST /rooms/{id}/seats` (`ADMIN`, CSRF required): atomically adds 1–200 seats to an existing room (`seatCode` nonblank max 16 chars, distinct case-insensitively within the request; `seatType` must be `STANDARD` or `VIP`). Any duplicate against existing room seats rolls back the entire batch and returns `409 SEAT_CODE_ALREADY_EXISTS`.

Request:

```json
{
    "seats": [
        { "seatCode": "E01", "seatType": "STANDARD" },
        { "seatCode": "E02", "seatType": "VIP" }
    ]
}
```

Success: HTTP 201.

```json
{
    "roomId": 1,
    "roomCode": "ROOM-01",
    "addedSeats": [
        {
            "seatId": 121,
            "roomId": 1,
            "seatCode": "E01",
            "seatType": "STANDARD",
            "status": "ACTIVE"
        },
        {
            "seatId": 122,
            "roomId": 1,
            "seatCode": "E02",
            "seatType": "VIP",
            "status": "ACTIVE"
        }
    ]
}
```

#### 7.1.3. Catalog, Room, and Seat Error Codes

| Error code | HTTP | Condition |
|---|---|---|
| VALIDATION_ERROR | 400 | Invalid query/path/body field (includes `fieldErrors` when bean validation fails) |
| INVALID_GENRE | 400 | One or more requested `genreIds` do not exist |
| MOVIE_NOT_FOUND | 404 | The requested movie does not exist |
| ROOM_NOT_FOUND | 404 | The requested room does not exist |
| ROOM_CODE_ALREADY_EXISTS | 409 | Duplicate `roomCode` |
| SEAT_CODE_ALREADY_EXISTS | 409 | One or more `seatCode` values already exist in the target room (entire batch rolled back) |
| SERVICE_UNAVAILABLE | 503 | Transient database unavailability |

### 7.2. Create Showtime

POST /showtimes

Request:

```json
{
    "movieId": 1,
    "roomId": 2,
    "startTime": "2026-12-20T19:00:00+07:00",
    "standardPrice": 75000,
    "vipPrice": 110000
}
```

The server calculates the showtime end time using the movie duration.

A minimum cleaning interval of 15 minutes is required between consecutive showtimes in the same room.

Create returns HTTP 201. Update (`PUT /showtimes/{id}`) takes the same request fields and returns HTTP 200. Both return the following JSON shape. SQL StartUtc and EndUtc map to startTime and endTime in ISO 8601 with a timezone offset.

```json
{
    "showtimeId": 501,
    "movieId": 1,
    "roomId": 2,
    "startTime": "2026-12-20T19:00:00+07:00",
    "endTime": "2026-12-20T21:49:00+07:00",
    "standardPrice": 75000,
    "vipPrice": 110000,
    "status": "SCHEDULED"
}
```

Cancel (`POST /showtimes/{id}/cancel`) returns HTTP 200 with `{"showtimeId":501,"status":"CANCELLED"}`.

| Scheduling error | HTTP | Condition |
|---|---|---|
| SHOWTIME_NOT_FOUND | 404 | The requested showtime does not exist |
| SHOWTIME_CONFLICT | 409 | Scheduling overlap or an existing showtime is ineligible for update/cancellation |
| INVALID_ROOM | 400 | Missing or inactive room |
| INVALID_MOVIE | 400 | Missing or inactive movie |
| INVALID_PRICE | 400 | Nonpositive ticket price |
| VALIDATION_ERROR | 400 | Invalid request, including a proposed start time that is not in the future |
| ACCESS_DENIED | 403 | Actor lacks permission |

### 7.3. Search Showtimes

GET /showtimes?movieId=1&date=2026-12-20

Optional query parameters:
- `movieId`: positive integer movie filter.
- `roomId`: positive integer room filter.
- `date`: local calendar date (`YYYY-MM-DD`, interpreted in `Asia/Ho_Chi_Minh` and queried as a half-open UTC interval `[fromUtc, toUtc)`).
- `status`: `SCHEDULED` (default when omitted), `CANCELLED`, or `ALL`.

Returns HTTP 200 with a JSON array of showtime objects (Section 7.2 shape) ordered by `startTime ASC, showtimeId ASC`. `GET /showtimes/{id}` returns a single showtime object (HTTP 200) or `404 SHOWTIME_NOT_FOUND`.

## 8. Booking and Payment

Owner: Member 3.

| Method | Endpoint | Access | Scope |
|---|---|---|---|
| GET | /showtimes/{id}/seats | Public | P0 |
| POST | /bookings | CUSTOMER | P0 |
| GET | /bookings/me | CUSTOMER | P0 |
| GET | /bookings/{id} | Owner, ADMIN, STAFF | P0 |
| POST | /bookings/{id}/cancel | Owner | P0 |
| GET | /bookings/{id}/tickets | Owner, ADMIN, STAFF | P1 |
| GET | /bookings/{id}/payments | Owner, ADMIN, STAFF | P1 |
| GET | /staff/customers | STAFF | P0 |
| POST | /staff/bookings | STAFF | P0 |
| GET | /admin/bookings | ADMIN, STAFF | P0 |

Owner means the authenticated customer who owns the booking. The P0 booking detail includes tickets and the payment/refund summary. Staff customer lookup returns existing active customers for counter sales.

### 8.1. Available Seats

A scheduled screening that has already started returns its inventory with every seat marked `available: false`. The booking procedure checks the start time again when processing a sale.

GET /showtimes/{id}/seats

Success: HTTP 200.

```json
{
    "showtimeId": 501,
    "seats": [
        {
            "seatId": 1,
            "seatCode": "A01",
            "seatType": "STANDARD",
            "price": 75000,
            "available": true
        }
    ]
}
```

### 8.2. Create Booking

POST /bookings

Request:

```json
{
    "showtimeId": 501,
    "seatIds": [1, 3],
    "paymentOutcome": "SUCCESS"
}
```

Success: HTTP 201.

```json
{
    "bookingId": 1001,
    "showtimeId": 501,
    "status": "CONFIRMED",
    "totalAmount": 185000,
    "tickets": [
        {
            "ticketId": 2001,
            "seatCode": "A01",
            "price": 75000
        },
        {
            "ticketId": 2002,
            "seatCode": "A03",
            "price": 110000
        }
    ]
}
```

Business requirements:

- The customer identifier is obtained from the authenticated session.
- Selected seats must belong to the selected showtime.
- Duplicate seat identifiers are rejected.
- Seat availability is revalidated within the booking transaction.
- Prices are retrieved from the database.
- The booking must succeed or fail as a whole.
- Failed simulated payments must roll back the booking transaction.
- Concurrent requests must not create duplicate active seat bookings.

Both online and counter booking require `paymentOutcome` to be `SUCCESS` or `FAILURE`. Any other value returns VALIDATION_ERROR (400). `FAILURE` simulates a payment failure, rolls back the entire booking and returns PAYMENT_FAILED (400). The database never stores this input as a payment or audit record.

### 8.3. Counter Booking

POST /staff/bookings

Request:

```json
{
    "customerId": 101,
    "showtimeId": 501,
    "seatIds": [4, 5],
    "paymentOutcome": "SUCCESS"
}
```

Success: HTTP 201.

The selected customer must have an existing active account.

The responsible staff member is identified through the authenticated session.

Counter bookings reuse the same transactional booking logic as online bookings.

### 8.4. Cancel Booking

POST /bookings/{id}/cancel

Success: HTTP 200.

```json
{
    "bookingId": 1001,
    "status": "CANCELLED",
    "refundAmount": 185000
}
```

Only the owner can cancel the entire confirmed booking. The server allows cancellation when at least 30 minutes remain, including exactly 30 minutes. Refund 100% of the successful payment.

Cancellation, seat release, and refund recording must be atomic. A repeat request returns 409 without issuing a second refund.

#### Customer lookup and booking management responses

Both lists accept `page`, `size` and optional `search`. A search with no matches returns an empty `items` array.

`GET /api/staff/customers?search=customer01` (STAFF), HTTP 200:

```json
{"items":[{"customerId":3,"username":"customer01","fullName":"Nguyen Van A"}],"page":0,"size":20,"totalElements":1,"totalPages":1}
```

`GET /api/admin/bookings?search=41` (ADMIN or STAFF), HTTP 200:

```json
{"items":[{"booking":{"bookingId":41,"showtimeId":7,"movieTitle":"Interstellar","startTime":"2026-12-20T02:00:00Z","bookedUtc":"2026-12-18T04:15:00Z","status":"CONFIRMED","totalAmount":75000},"customer":{"customerId":3,"username":"customer01","fullName":"Nguyen Van A"},"staffId":null}],"page":0,"size":20,"totalElements":1,"totalPages":1}
```

`staffId` is null for online sales and contains the staff user ID for counter sales.

### 8.5. Booking Error Codes

| Error Code | HTTP Status |
|---|---|
| SHOWTIME_NOT_FOUND | 404 |
| VALIDATION_ERROR | 400 |
| SEAT_UNAVAILABLE | 409 |
| SHOWTIME_STARTED | 409 |
| SHOWTIME_CANCELLED | 409 |
| INVALID_SEAT_SELECTION | 400 |
| PAYMENT_FAILED | 400 |
| CUSTOMER_NOT_FOUND | 404 |
| BOOKING_NOT_FOUND | 404 |
| CANCELLATION_DEADLINE_PASSED | 409 |
| BOOKING_ALREADY_CANCELLED | 409 |
| ACCESS_DENIED | 403 |

## 9. Reporting and Analytics

Owner: Member 4.

| Method | Endpoint | Access | Scope |
|---|---|---|---|
| GET | /reports/dashboard | ADMIN | P1 |
| GET | /reports/revenue/daily | ADMIN | P0 |
| GET | /reports/revenue/monthly | ADMIN | P1 |
| GET | /reports/revenue/movies | ADMIN | P0 |
| GET | /reports/revenue/rooms | ADMIN | P1 |
| GET | /reports/ticket-sales | ADMIN | P1 |
| GET | /reports/occupancy | ADMIN | P1 |
| GET | /reports/movie-rankings | ADMIN | P1 |
| GET | /reports/export | ADMIN | P1 |
| GET | /admin/audit-logs | ADMIN | P1 |

### 9.1. Reporting Parameters

| Parameter | Description |
|---|---|
| from | Start date, inclusive |
| to | End date, inclusive |
| movieId | P1 filter by movie |
| roomId | P1 filter by room |

Convert inclusive Asia/Ho_Chi_Minh reporting dates to a half-open UTC interval. Count each successful payment or refund on its own transaction date.

Both P0 reports accept `from` and `to`. The movie report uses the daily report envelope. Each `items` entry contains `movieId`, `title`, `netRevenue` and `rank`. Member 4 first aggregates net revenue by movie over the selected period, then applies `DENSE_RANK() OVER (ORDER BY netRevenue DESC)` to those totals. Equal totals share a rank and the next rank is consecutive. Return rows by rank, then `movieId` for stable ordering. The existing movie revenue table displays this field.

### 9.2. Daily Revenue

GET /reports/revenue/daily?from=2026-12-01&to=2026-12-31

Success: HTTP 200.

```json
{
    "from": "2026-12-01",
    "to": "2026-12-31",
    "grossRevenue": 15000000,
    "refundAmount": 500000,
    "netRevenue": 14500000,
    "items": [
        {
            "date": "2026-12-01",
            "netRevenue": 6500000
        },
        {
            "date": "2026-12-02",
            "netRevenue": 8000000
        }
    ]
}
```

Net revenue equals successful payment amounts minus successful refund amounts.

Failed payments must not contribute to revenue.

## 10. Pagination and Search

Large collection endpoints should support pagination.

Proposed parameters:

- page: zero-based page number, default 0.
- size: page size, default 20, maximum 100.
- search: optional search keyword.

Example:

GET /movies?page=0&size=20&search=Interstellar

Paginated response:

```json
{
    "items": [],
    "page": 0,
    "size": 20,
    "totalElements": 0,
    "totalPages": 0
}
```

The server must validate pagination and search parameters.

## 11. Health Endpoints

Owner: Member 1. Both routes exist in the foundation.

| Method | Endpoint | Access | Scope |
|---|---|---|---|
| GET | /health | Public | P0 |
| GET | /health/database | Public, development environment | P0 |

Database connectivity response:

```json
{
    "status": "UP",
    "connected": true,
    "database": "CineBook"
}
```

Detailed database health information should be restricted in production.

## 12. Database Integration

- Repositories use Spring JdbcTemplate.
- User-supplied SQL values must be parameterized.
- Critical database operations use stored procedures.
- Booking, cancellation, and showtime transactions must enforce database integrity.
- Reporting APIs use SQL queries, views, functions, and window functions.
- API responses must use DTOs rather than exposing sensitive database records directly.

## 13. API Change Management

- API changes must be documented before implementation.
- Changes affecting another module require review from its owner.
- Breaking changes require approval from the team leader.
- Database schema changes must be coordinated with the database design owner.
- Frontend and backend implementations must follow the approved API contract.

## 14. Pending Decisions

- Complete request and response DTO definitions for remaining endpoints.
- OpenAPI specification and automated API documentation.

All example records and monetary values in this document are illustrative.

The [stored procedure contracts](database-design.md#8-stored-procedure-contracts) map database errors to the API codes above.
