/*
 * CineBook - 01 Verify Schema, Constraints, Composite FKs, and Filtered Index
 * Run ONLY against a disposable test database (e.g. CineBook_Test) after
 * running schema, integrity index, and seed scripts.
 */

SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET NOCOUNT ON;
GO

IF DB_NAME() IN (N'master', N'tempdb', N'model', N'msdb', N'CineBook')
BEGIN
    THROW 50000, 'Run verification tests against a disposable test database (e.g. CineBook_Test), not CineBook or system DBs.', 1;
END;
GO

DECLARE @TableCount int = (
    SELECT COUNT(*)
    FROM sys.tables t
    JOIN sys.schemas s ON s.schema_id = t.schema_id
    WHERE s.name = N'dbo'
);

DECLARE @ColumnCount int = (
    SELECT COUNT(*)
    FROM sys.columns c
    JOIN sys.tables t ON t.object_id = c.object_id
    JOIN sys.schemas s ON s.schema_id = t.schema_id
    WHERE s.name = N'dbo'
);

IF @TableCount <> 14
    THROW 52001, 'FAIL: Expected exactly 14 tables in dbo.', 1;

IF @ColumnCount <> 58
    THROW 52002, 'FAIL: Expected exactly 58 columns across the 14 dbo tables.', 1;

IF NOT EXISTS (
    SELECT 1
    FROM sys.indexes
    WHERE name = N'UX_Tickets_ActiveSeat'
      AND object_id = OBJECT_ID(N'dbo.Tickets')
      AND is_unique = 1
      AND has_filter = 1
)
    THROW 52003, 'FAIL: Missing unique filtered index UX_Tickets_ActiveSeat.', 1;

PRINT 'PASS T01: 14 tables, 58 columns, and UX_Tickets_ActiveSeat verified.';

/* T02: Case-insensitive UNIQUE Username rejects ADMIN when admin exists */
BEGIN TRY
    INSERT INTO dbo.Users (Username, PasswordHash, FullName)
    VALUES (N'ADMIN', '$2a$10$dummyhashfortestingonly123456789012345678901234567890', N'Duplicate Admin');
    THROW 52004, 'FAIL T02: Expected case-insensitive duplicate Username rejection.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() NOT IN (2627, 2601) THROW;
    PRINT 'PASS T02: Case-insensitive duplicate Username rejected (Error ' + CAST(ERROR_NUMBER() AS varchar(10)) + ').';
END CATCH;

/* T03: Binary collation CHECK rejects lowercase coded literals */
BEGIN TRY
    INSERT INTO dbo.Roles (RoleCode) VALUES ('admin');
    THROW 52005, 'FAIL T03a: Expected lowercase RoleCode rejection.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() <> 547 THROW;
    PRINT 'PASS T03a: Lowercase RoleCode rejected by binary CHECK constraint.';
END CATCH;

BEGIN TRY
    INSERT INTO dbo.SeatTypes (TypeCode) VALUES ('standard');
    THROW 52006, 'FAIL T03b: Expected lowercase TypeCode rejection.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() <> 547 THROW;
    PRINT 'PASS T03b: Lowercase SeatTypes.TypeCode rejected by binary CHECK constraint.';
END CATCH;

/* T04: Movies.DurationMinutes <= 0 rejected */
BEGIN TRY
    INSERT INTO dbo.Movies (Title, DurationMinutes) VALUES (N'Bad Movie', 0);
    THROW 52007, 'FAIL T04: Expected nonpositive DurationMinutes rejection.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() <> 547 THROW;
    PRINT 'PASS T04: Nonpositive Movies.DurationMinutes rejected.';
END CATCH;

/* T05: Duplicate RoomCode and duplicate (RoomId, SeatCode) rejected */
BEGIN TRY
    INSERT INTO dbo.Rooms (RoomCode) VALUES (N'ROOM-01');
    THROW 52008, 'FAIL T05a: Expected duplicate RoomCode rejection.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() NOT IN (2627, 2601) THROW;
    PRINT 'PASS T05a: Duplicate RoomCode rejected.';
END CATCH;

DECLARE @Room1Id int = (SELECT RoomId FROM dbo.Rooms WHERE RoomCode = N'ROOM-01');
DECLARE @Room2Id int = (SELECT RoomId FROM dbo.Rooms WHERE RoomCode = N'ROOM-02');
DECLARE @StdTypeId int = (SELECT SeatTypeId FROM dbo.SeatTypes WHERE TypeCode = 'STANDARD');

BEGIN TRY
    INSERT INTO dbo.Seats (RoomId, SeatCode, SeatTypeId) VALUES (@Room1Id, N'A01', @StdTypeId);
    THROW 52009, 'FAIL T05b: Expected duplicate (RoomId, SeatCode) rejection.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() NOT IN (2627, 2601) THROW;
    PRINT 'PASS T05b: Duplicate (RoomId, SeatCode) rejected.';
END CATCH;

/* T06: Invalid Showtimes prices and EndUtc <= StartUtc rejected */
DECLARE @Movie1Id int = (SELECT TOP (1) MovieId FROM dbo.Movies ORDER BY MovieId);
DECLARE @FutureStart datetime2(3) = DATEADD(day, 10, SYSUTCDATETIME());

BEGIN TRY
    INSERT INTO dbo.Showtimes (MovieId, RoomId, StartUtc, EndUtc, StandardPrice, VipPrice, Status)
    VALUES (@Movie1Id, @Room1Id, @FutureStart, @FutureStart, 75000, 110000, 'SCHEDULED');
    THROW 52010, 'FAIL T06a: Expected EndUtc <= StartUtc rejection.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() <> 547 THROW;
    PRINT 'PASS T06a: Showtimes EndUtc <= StartUtc rejected.';
END CATCH;

BEGIN TRY
    INSERT INTO dbo.Showtimes (MovieId, RoomId, StartUtc, EndUtc, StandardPrice, VipPrice, Status)
    VALUES (@Movie1Id, @Room1Id, @FutureStart, DATEADD(minute, 120, @FutureStart), 0, 110000, 'SCHEDULED');
    THROW 52011, 'FAIL T06b: Expected nonpositive StandardPrice rejection.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() <> 547 THROW;
    PRINT 'PASS T06b: Nonpositive Showtimes.StandardPrice rejected.';
END CATCH;

/* T07: Composite FK on ShowtimeSeats rejects seat belonging to another room */
DECLARE @ShowtimeA int;
DECLARE @ShowtimeB int;
DECLARE @SeatInRoom1 int = (SELECT TOP (1) SeatId FROM dbo.Seats WHERE RoomId = @Room1Id ORDER BY SeatId);
DECLARE @SeatInRoom2 int = (SELECT TOP (1) SeatId FROM dbo.Seats WHERE RoomId = @Room2Id ORDER BY SeatId);
DECLARE @Cust1Id int = (SELECT UserId FROM dbo.Users WHERE Username = N'customer01');
DECLARE @Cust2Id int = (SELECT UserId FROM dbo.Users WHERE Username = N'customer02');

INSERT INTO dbo.Showtimes (MovieId, RoomId, StartUtc, EndUtc, StandardPrice, VipPrice, Status)
VALUES (@Movie1Id, @Room1Id, DATEADD(day, 20, SYSUTCDATETIME()), DATEADD(minute, 120, DATEADD(day, 20, SYSUTCDATETIME())), 75000, 110000, 'SCHEDULED');
SET @ShowtimeA = SCOPE_IDENTITY();

INSERT INTO dbo.Showtimes (MovieId, RoomId, StartUtc, EndUtc, StandardPrice, VipPrice, Status)
VALUES (@Movie1Id, @Room2Id, DATEADD(day, 20, SYSUTCDATETIME()), DATEADD(minute, 120, DATEADD(day, 20, SYSUTCDATETIME())), 75000, 110000, 'SCHEDULED');
SET @ShowtimeB = SCOPE_IDENTITY();

INSERT INTO dbo.ShowtimeSeats (ShowtimeId, SeatId, RoomId) VALUES (@ShowtimeA, @SeatInRoom1, @Room1Id);
INSERT INTO dbo.ShowtimeSeats (ShowtimeId, SeatId, RoomId) VALUES (@ShowtimeB, @SeatInRoom2, @Room2Id);

BEGIN TRY
    INSERT INTO dbo.ShowtimeSeats (ShowtimeId, SeatId, RoomId) VALUES (@ShowtimeA, @SeatInRoom2, @Room1Id);
    THROW 52012, 'FAIL T07: Expected composite FK rejection for wrong-room seat.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() <> 547 THROW;
    PRINT 'PASS T07: Composite FK rejected ShowtimeSeats row with seat from another room.';
END CATCH;

/* T08: Composite FK on Tickets rejects cross-screening ticket */
DECLARE @Booking1 int;
DECLARE @Booking2 int;

INSERT INTO dbo.Bookings (CustomerId, StaffId, ShowtimeId, Status) VALUES (@Cust1Id, NULL, @ShowtimeA, 'CONFIRMED');
SET @Booking1 = SCOPE_IDENTITY();

INSERT INTO dbo.Bookings (CustomerId, StaffId, ShowtimeId, Status) VALUES (@Cust2Id, NULL, @ShowtimeA, 'CONFIRMED');
SET @Booking2 = SCOPE_IDENTITY();

BEGIN TRY
    INSERT INTO dbo.Tickets (BookingId, ShowtimeId, SeatId, Price, Status)
    VALUES (@Booking1, @ShowtimeB, @SeatInRoom2, 75000, 'CONFIRMED');
    THROW 52013, 'FAIL T08: Expected composite FK rejection for cross-screening ticket.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() <> 547 THROW;
    PRINT 'PASS T08: Composite FK rejected cross-screening ticket.';
END CATCH;

/* T09: UX_Tickets_ActiveSeat rejects duplicate CONFIRMED seat, then allows resale after CANCELLED */
INSERT INTO dbo.Tickets (BookingId, ShowtimeId, SeatId, Price, Status)
VALUES (@Booking1, @ShowtimeA, @SeatInRoom1, 75000, 'CONFIRMED');

BEGIN TRY
    INSERT INTO dbo.Tickets (BookingId, ShowtimeId, SeatId, Price, Status)
    VALUES (@Booking2, @ShowtimeA, @SeatInRoom1, 75000, 'CONFIRMED');
    THROW 52014, 'FAIL T09a: Expected UX_Tickets_ActiveSeat rejection for duplicate CONFIRMED seat.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() NOT IN (2601, 2627) THROW;
    PRINT 'PASS T09a: UX_Tickets_ActiveSeat rejected duplicate CONFIRMED ticket for same (ShowtimeId, SeatId).';
END CATCH;

UPDATE dbo.Tickets SET Status = 'CANCELLED' WHERE BookingId = @Booking1;

INSERT INTO dbo.Tickets (BookingId, ShowtimeId, SeatId, Price, Status)
VALUES (@Booking2, @ShowtimeA, @SeatInRoom1, 75000, 'CONFIRMED');
PRINT 'PASS T09b: Cancelled seat released and resold while preserving historical cancelled ticket.';

/* T10: Payments rejects FAILURE status and rejects duplicate REFUND for same BookingId */
BEGIN TRY
    INSERT INTO dbo.Payments (BookingId, PaymentType, PaymentStatus, Amount)
    VALUES (@Booking1, 'PAYMENT', 'FAILURE', 75000);
    THROW 52015, 'FAIL T10a: Expected Payments CHECK rejection for PaymentStatus = FAILURE.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() <> 547 THROW;
    PRINT 'PASS T10a: Payments CHECK rejected PaymentStatus = FAILURE.';
END CATCH;

INSERT INTO dbo.Payments (BookingId, PaymentType, PaymentStatus, Amount) VALUES (@Booking1, 'PAYMENT', 'SUCCESS', 75000);
INSERT INTO dbo.Payments (BookingId, PaymentType, PaymentStatus, Amount) VALUES (@Booking1, 'REFUND',  'SUCCESS', 75000);

BEGIN TRY
    INSERT INTO dbo.Payments (BookingId, PaymentType, PaymentStatus, Amount) VALUES (@Booking1, 'REFUND', 'SUCCESS', 75000);
    THROW 52016, 'FAIL T10b: Expected UQ_Payments_BookingId_PaymentType rejection for second REFUND.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() NOT IN (2601, 2627) THROW;
    PRINT 'PASS T10b: UQ_Payments_BookingId_PaymentType rejected duplicate REFUND.';
END CATCH;

PRINT 'ALL SCHEMA AND CONSTRAINT VERIFICATION TESTS PASSED.';
GO
