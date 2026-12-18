# CineBook – MVP entity relationship diagram

Each booking has one customer and optionally one staff seller. Mandatory children describe committed business transactions. Payments comprise one charge and at most one refund. Each showtime seat may have many historical tickets and at most one confirmed ticket. The [data dictionary](../data-dictionary.md) specifies grouped constraints and exact SQL types.

```mermaid
erDiagram
    Users ||--|{ UserRoles : receives
    Roles ||--o{ UserRoles : grants
    Movies ||--o{ MovieGenres : has
    Genres ||--o{ MovieGenres : labels
    Rooms ||--o{ Seats : contains
    SeatTypes ||--o{ Seats : classifies
    Movies ||--o{ Showtimes : screens
    Rooms ||--o{ Showtimes : hosts
    Showtimes ||--o{ ShowtimeSeats : offers
    Seats ||--o{ ShowtimeSeats : supplies
    Users ||--o{ Bookings : owns
    Users o|--o{ Bookings : handles
    Showtimes ||--o{ Bookings : sells
    Bookings ||--|{ Tickets : contains
    ShowtimeSeats ||--o{ Tickets : sold_as
    Bookings ||--|{ Payments : posts
    Users {
        int UserId PK
        nvarchar Username UK
        varchar PasswordHash
        nvarchar FullName
        nvarchar Email
        bit IsActive
    }
    Roles {
        int RoleId PK
        varchar RoleCode UK
    }
    UserRoles {
        int UserId PK, FK
        int RoleId PK, FK
    }
    Movies {
        int MovieId PK
        nvarchar Title
        int DurationMinutes
        date ReleaseDate
        bit IsActive
    }
    Genres {
        int GenreId PK
        nvarchar GenreName UK
    }
    MovieGenres {
        int MovieId PK, FK
        int GenreId PK, FK
    }
    Rooms {
        int RoomId PK
        nvarchar RoomCode UK
        bit IsActive
    }
    SeatTypes {
        int SeatTypeId PK
        varchar TypeCode UK
    }
    Seats {
        int SeatId PK
        int RoomId FK
        nvarchar SeatCode
        int SeatTypeId FK
        bit IsActive
    }
    Showtimes {
        int ShowtimeId PK
        int MovieId FK
        int RoomId FK
        datetime2 StartUtc
        datetime2 EndUtc
        bigint StandardPrice
        bigint VipPrice
        varchar Status
    }
    ShowtimeSeats {
        int ShowtimeId PK, FK
        int SeatId PK, FK
        int RoomId FK
    }
    Bookings {
        int BookingId PK
        int CustomerId FK
        int StaffId FK
        int ShowtimeId FK
        datetime2 BookedUtc
        varchar Status
    }
    Tickets {
        int TicketId PK
        int BookingId FK
        int ShowtimeId FK
        int SeatId FK
        bigint Price
        varchar Status
    }
    Payments {
        int PaymentId PK
        int BookingId FK
        varchar PaymentType
        varchar PaymentStatus
        bigint Amount
        datetime2 TransactionUtc
    }
```
