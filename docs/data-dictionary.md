# CineBook – Data Dictionary

All tables use schema `dbo`. Identity columns use IDENTITY(1,1). A dash means no default or additional column constraint. Grouped PK entries form one composite primary key in listed order. Every FK uses ON DELETE NO ACTION and ON UPDATE NO ACTION. Code lists are CHECK constraints with the exact uppercase literals shown (use binary collation for coded values). All timestamps are UTC. SQL Server datetime2 stores the UTC value without an offset. Bind VND bigint amounts as Java long.

## Users

Application accounts.

| Column | SQL Server type | Nullable | Default | Keys / checks | Meaning |
|---|---|---|---|---|---|
| UserId | int | No | IDENTITY | PK | Generated row identifier |
| Username | nvarchar(64) | No | — | UNIQUE | Unique login name |
| PasswordHash | varchar(100) | No | — | — | BCrypt encoded hash |
| FullName | nvarchar(120) | No | — | — | Display name |
| Email | nvarchar(254) | Yes | — | — | Contact address |
| IsActive | bit | No | 1 | — | Account enabled |

Use a case-insensitive username collation (Latin1_General_100_CI_AS). Trim on registration and login. Email is optional in storage and has no uniqueness requirement.

## Roles

Seeded application roles.

| Column | SQL Server type | Nullable | Default | Keys / checks | Meaning |
|---|---|---|---|---|---|
| RoleId | int | No | IDENTITY | PK | Generated row identifier |
| RoleCode | varchar(8) | No | — | UNIQUE | ADMIN, STAFF or CUSTOMER (CHECK) |

## UserRoles

Roles assigned to each user.

| Column | SQL Server type | Nullable | Default | Keys / checks | Meaning |
|---|---|---|---|---|---|
| UserId | int | No | — | PK, FK | Users.UserId |
| RoleId | int | No | — | PK, FK | Roles.RoleId |

## Movies

Catalog and scheduling duration.

| Column | SQL Server type | Nullable | Default | Keys / checks | Meaning |
|---|---|---|---|---|---|
| MovieId | int | No | IDENTITY | PK | Generated row identifier |
| Title | nvarchar(200) | No | — | — | Public title |
| DurationMinutes | int | No | — | CHECK | Positive runtime in minutes |
| ReleaseDate | date | Yes | — | — | Local calendar release date |
| IsActive | bit | No | 1 | — | Catalog status |

## Genres

Seeded genre list.

| Column | SQL Server type | Nullable | Default | Keys / checks | Meaning |
|---|---|---|---|---|---|
| GenreId | int | No | IDENTITY | PK | Generated row identifier |
| GenreName | nvarchar(80) | No | — | UNIQUE | Public genre name |

## MovieGenres

Movie genre membership.

| Column | SQL Server type | Nullable | Default | Keys / checks | Meaning |
|---|---|---|---|---|---|
| MovieId | int | No | — | PK, FK | Movies.MovieId |
| GenreId | int | No | — | PK, FK | Genres.GenreId |

## Rooms

Screening rooms of the single cinema.

| Column | SQL Server type | Nullable | Default | Keys / checks | Meaning |
|---|---|---|---|---|---|
| RoomId | int | No | IDENTITY | PK | Generated row identifier |
| RoomCode | nvarchar(32) | No | — | UNIQUE | Room label |
| IsActive | bit | No | 1 | — | Eligible for new schedules |

## SeatTypes

Seeded pricing categories.

| Column | SQL Server type | Nullable | Default | Keys / checks | Meaning |
|---|---|---|---|---|---|
| SeatTypeId | int | No | IDENTITY | PK | Generated row identifier |
| TypeCode | varchar(8) | No | — | UNIQUE | STANDARD or VIP (CHECK) |

## Seats

Permanent room layout.

| Column | SQL Server type | Nullable | Default | Keys / checks | Meaning |
|---|---|---|---|---|---|
| SeatId | int | No | IDENTITY | PK | Generated row identifier |
| RoomId | int | No | — | FK | Rooms.RoomId |
| SeatCode | nvarchar(16) | No | — | Composite UNIQUE | Label unique within room |
| SeatTypeId | int | No | — | FK | SeatTypes.SeatTypeId |
| IsActive | bit | No | 1 | — | Seat sellable |

UNIQUE (RoomId, SeatCode) is an alternate candidate key. UNIQUE (SeatId, RoomId) is the referenced superkey for ShowtimeSeats.

## Showtimes

Scheduled screenings and two tariffs.

| Column | SQL Server type | Nullable | Default | Keys / checks | Meaning |
|---|---|---|---|---|---|
| ShowtimeId | int | No | IDENTITY | PK | Generated row identifier |
| MovieId | int | No | — | FK | Movies.MovieId |
| RoomId | int | No | — | FK | Rooms.RoomId |
| StartUtc | datetime2(3) | No | — | — | Scheduled UTC start |
| EndUtc | datetime2(3) | No | — | CHECK | Scheduled end after StartUtc |
| StandardPrice | bigint | No | — | CHECK | Positive VND for STANDARD |
| VipPrice | bigint | No | — | CHECK | Positive VND for VIP |
| Status | varchar(10) | No | SCHEDULED | CHECK | SCHEDULED or CANCELLED (CHECK) |

UNIQUE (ShowtimeId, RoomId) supports the inventory FK. CHECK (EndUtc > StartUtc).

## ShowtimeSeats

Seat inventory admitted to each screening.

| Column | SQL Server type | Nullable | Default | Keys / checks | Meaning |
|---|---|---|---|---|---|
| ShowtimeId | int | No | — | PK, FK | Showtimes via composite FK |
| SeatId | int | No | — | PK, FK | Seats via composite FK |
| RoomId | int | No | — | FK | Shared room in both composite FKs |

PK (ShowtimeId, SeatId). FK (ShowtimeId, RoomId) → Showtimes (ShowtimeId, RoomId). FK (SeatId, RoomId) → Seats (SeatId, RoomId).

## Bookings

Customer purchase header.

| Column | SQL Server type | Nullable | Default | Keys / checks | Meaning |
|---|---|---|---|---|---|
| BookingId | int | No | IDENTITY | PK | Generated row identifier |
| CustomerId | int | No | — | FK | Users.UserId, active CUSTOMER at sale |
| StaffId | int | Yes | — | FK | Users.UserId, active STAFF for counter sale |
| ShowtimeId | int | No | — | FK | Showtimes.ShowtimeId |
| BookedUtc | datetime2(3) | No | SYSUTCDATETIME() | — | UTC sale timestamp |
| Status | varchar(10) | No | CONFIRMED | CHECK | CONFIRMED or CANCELLED |

UNIQUE (BookingId, ShowtimeId) supports the Tickets FK. NULL StaffId identifies an online sale.

## Tickets

Purchased seat and immutable sale price.

| Column | SQL Server type | Nullable | Default | Keys / checks | Meaning |
|---|---|---|---|---|---|
| TicketId | int | No | IDENTITY | PK | Generated row identifier |
| BookingId | int | No | — | FK | Bookings via composite FK |
| ShowtimeId | int | No | — | FK | Shared screening in both composite FKs |
| SeatId | int | No | — | FK | ShowtimeSeats via composite FK |
| Price | bigint | No | — | CHECK | Positive VND captured at sale |
| Status | varchar(10) | No | CONFIRMED | CHECK | CONFIRMED or CANCELLED |

FK (BookingId, ShowtimeId) → Bookings (BookingId, ShowtimeId). FK (ShowtimeId, SeatId) → ShowtimeSeats (ShowtimeId, SeatId). UNIQUE (BookingId, SeatId). Unique filtered index on (ShowtimeId, SeatId) WHERE Status = 'CONFIRMED'.

## Payments

Successful charge or refund event.

| Column | SQL Server type | Nullable | Default | Keys / checks | Meaning |
|---|---|---|---|---|---|
| PaymentId | int | No | IDENTITY | PK | Generated row identifier |
| BookingId | int | No | — | FK | Bookings.BookingId |
| PaymentType | varchar(7) | No | — | CHECK | PAYMENT or REFUND |
| PaymentStatus | varchar(7) | No | SUCCESS | CHECK | SUCCESS only (CHECK) |
| Amount | bigint | No | — | CHECK | Positive VND posted |
| TransactionUtc | datetime2(3) | No | SYSUTCDATETIME() | — | UTC posting time |

UNIQUE (BookingId, PaymentType) permits one charge and one refund over the lifetime of each booking.
