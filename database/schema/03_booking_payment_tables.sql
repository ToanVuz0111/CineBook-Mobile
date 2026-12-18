/*
 * CineBook - 03 Booking and Payment Tables
 * Tables: dbo.Bookings, dbo.Tickets, dbo.Payments
 * Reference: docs/database-design.md, docs/data-dictionary.md
 *
 * Prerequisites: 01_auth_tables.sql, 02_cinema_tables.sql
 */

SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
GO

IF DB_NAME() IN (N'master', N'tempdb', N'model', N'msdb')
BEGIN
    THROW 50000, 'Select a CineBook database (e.g. CineBook or CineBook_Test) before running this script.', 1;
END;
GO

IF OBJECT_ID(N'dbo.Bookings', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.Bookings (
        BookingId  int          IDENTITY(1,1) NOT NULL,
        CustomerId int          NOT NULL,
        StaffId    int          NULL,
        ShowtimeId int          NOT NULL,
        BookedUtc  datetime2(3) NOT NULL CONSTRAINT DF_Bookings_BookedUtc DEFAULT (SYSUTCDATETIME()),
        Status     varchar(10)  COLLATE Latin1_General_100_BIN2 NOT NULL
                   CONSTRAINT DF_Bookings_Status DEFAULT ('CONFIRMED'),

        CONSTRAINT PK_Bookings PRIMARY KEY CLUSTERED (BookingId),
        CONSTRAINT UQ_Bookings_BookingId_ShowtimeId UNIQUE (BookingId, ShowtimeId),
        CONSTRAINT FK_Bookings_Customer
            FOREIGN KEY (CustomerId) REFERENCES dbo.Users (UserId)
            ON DELETE NO ACTION ON UPDATE NO ACTION,
        CONSTRAINT FK_Bookings_Staff
            FOREIGN KEY (StaffId) REFERENCES dbo.Users (UserId)
            ON DELETE NO ACTION ON UPDATE NO ACTION,
        CONSTRAINT FK_Bookings_Showtimes
            FOREIGN KEY (ShowtimeId) REFERENCES dbo.Showtimes (ShowtimeId)
            ON DELETE NO ACTION ON UPDATE NO ACTION,
        CONSTRAINT CK_Bookings_Status CHECK (Status IN ('CONFIRMED', 'CANCELLED'))
    );
END;
GO

IF OBJECT_ID(N'dbo.Tickets', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.Tickets (
        TicketId   int         IDENTITY(1,1) NOT NULL,
        BookingId  int         NOT NULL,
        ShowtimeId int         NOT NULL,
        SeatId     int         NOT NULL,
        Price      bigint      NOT NULL,
        Status     varchar(10) COLLATE Latin1_General_100_BIN2 NOT NULL
                   CONSTRAINT DF_Tickets_Status DEFAULT ('CONFIRMED'),

        CONSTRAINT PK_Tickets PRIMARY KEY CLUSTERED (TicketId),
        CONSTRAINT UQ_Tickets_BookingId_SeatId UNIQUE (BookingId, SeatId),
        CONSTRAINT FK_Tickets_Bookings
            FOREIGN KEY (BookingId, ShowtimeId) REFERENCES dbo.Bookings (BookingId, ShowtimeId)
            ON DELETE NO ACTION ON UPDATE NO ACTION,
        CONSTRAINT FK_Tickets_ShowtimeSeats
            FOREIGN KEY (ShowtimeId, SeatId) REFERENCES dbo.ShowtimeSeats (ShowtimeId, SeatId)
            ON DELETE NO ACTION ON UPDATE NO ACTION,
        CONSTRAINT CK_Tickets_Price CHECK (Price > 0),
        CONSTRAINT CK_Tickets_Status CHECK (Status IN ('CONFIRMED', 'CANCELLED'))
    );
END;
GO

IF OBJECT_ID(N'dbo.Payments', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.Payments (
        PaymentId      int          IDENTITY(1,1) NOT NULL,
        BookingId      int          NOT NULL,
        PaymentType    varchar(7)   COLLATE Latin1_General_100_BIN2 NOT NULL,
        PaymentStatus  varchar(7)   COLLATE Latin1_General_100_BIN2 NOT NULL
                       CONSTRAINT DF_Payments_PaymentStatus DEFAULT ('SUCCESS'),
        Amount         bigint       NOT NULL,
        TransactionUtc datetime2(3) NOT NULL CONSTRAINT DF_Payments_TransactionUtc DEFAULT (SYSUTCDATETIME()),

        CONSTRAINT PK_Payments PRIMARY KEY CLUSTERED (PaymentId),
        CONSTRAINT UQ_Payments_BookingId_PaymentType UNIQUE (BookingId, PaymentType),
        CONSTRAINT FK_Payments_Bookings
            FOREIGN KEY (BookingId) REFERENCES dbo.Bookings (BookingId)
            ON DELETE NO ACTION ON UPDATE NO ACTION,
        CONSTRAINT CK_Payments_PaymentType CHECK (PaymentType IN ('PAYMENT', 'REFUND')),
        CONSTRAINT CK_Payments_PaymentStatus CHECK (PaymentStatus = 'SUCCESS'),
        CONSTRAINT CK_Payments_Amount CHECK (Amount > 0)
    );
END;
GO
