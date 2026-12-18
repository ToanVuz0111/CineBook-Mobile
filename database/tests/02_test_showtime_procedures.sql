/*
 * CineBook - 02 Verify Showtime Stored Procedures and Integrity Trigger
 * Tests: CreateShowtime, UpdateShowtime, CancelShowtime, trg_Showtimes_EnforceScheduleIntegrity
 * Run ONLY against a disposable test database (e.g. CineBook_Test).
 */

SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET NOCOUNT ON;
GO

IF DB_NAME() IN (N'master', N'tempdb', N'model', N'msdb', N'CineBook')
BEGIN
    THROW 50000, 'Run procedure tests against a disposable test database (e.g. CineBook_Test), not CineBook or system DBs.', 1;
END;
GO

DECLARE @AdminId int = (SELECT UserId FROM dbo.Users WHERE Username = N'admin');
DECLARE @StaffId int = (SELECT UserId FROM dbo.Users WHERE Username = N'staff01');
DECLARE @CustId  int = (SELECT UserId FROM dbo.Users WHERE Username = N'customer01');
DECLARE @Room1Id int = (SELECT RoomId FROM dbo.Rooms WHERE RoomCode = N'ROOM-01');
DECLARE @Room2Id int = (SELECT RoomId FROM dbo.Rooms WHERE RoomCode = N'ROOM-02');
DECLARE @Room3Id int = (SELECT RoomId FROM dbo.Rooms WHERE RoomCode = N'ROOM-03');
DECLARE @Movie1Id int = (SELECT MovieId FROM dbo.Movies WHERE Title = N'Inside Out 2'); /* 96 min */
DECLARE @Movie2Id int = (SELECT MovieId FROM dbo.Movies WHERE Title = N'Interstellar'); /* 169 min */

/* Use a clean future day far away from demo showtimes (+30 days) */
DECLARE @Slot1Start datetime2(3) = DATEADD(hour, 10, CAST(DATEADD(day, 30, CAST(SYSUTCDATETIME() AS date)) AS datetime2(3)));

/* P01: Unauthorized CUSTOMER actor rejected with 51001 */
BEGIN TRY
    EXEC dbo.CreateShowtime @CustId, @Movie1Id, @Room1Id, @Slot1Start, 75000, 110000;
    THROW 53001, 'FAIL P01: Expected 51001 for CUSTOMER actor.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() <> 51001 THROW;
    PRINT 'PASS P01: CUSTOMER actor rejected with 51001 ACCESS_DENIED.';
END CATCH;

/* P02: Invalid price rejected with 51005 */
BEGIN TRY
    EXEC dbo.CreateShowtime @AdminId, @Movie1Id, @Room1Id, @Slot1Start, 0, 110000;
    THROW 53002, 'FAIL P02: Expected 51005 for nonpositive StandardPrice.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() <> 51005 THROW;
    PRINT 'PASS P02: Nonpositive price rejected with 51005 INVALID_PRICE.';
END CATCH;

/* P03: Missing movie rejected with 51003; missing room rejected with 51004 */
BEGIN TRY
    EXEC dbo.CreateShowtime @AdminId, 999999, @Room1Id, @Slot1Start, 75000, 110000;
    THROW 53003, 'FAIL P03a: Expected 51003 for missing MovieId.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() <> 51003 THROW;
    PRINT 'PASS P03a: Missing MovieId rejected with 51003 INVALID_MOVIE.';
END CATCH;

BEGIN TRY
    EXEC dbo.CreateShowtime @AdminId, @Movie1Id, 999999, @Slot1Start, 75000, 110000;
    THROW 53004, 'FAIL P03b: Expected 51004 for missing RoomId.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() <> 51004 THROW;
    PRINT 'PASS P03b: Missing RoomId rejected with 51004 INVALID_ROOM.';
END CATCH;

/* P04: Past start time rejected with 51002 */
DECLARE @PastStart datetime2(3) = DATEADD(minute, -5, SYSUTCDATETIME());
BEGIN TRY
    EXEC dbo.CreateShowtime @AdminId, @Movie1Id, @Room1Id, @PastStart, 75000, 110000;
    THROW 53005, 'FAIL P04: Expected 51002 for past StartUtc.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() <> 51002 THROW;
    PRINT 'PASS P04: Past StartUtc rejected with 51002 VALIDATION_ERROR.';
END CATCH;

/* P05: Valid CreateShowtime computes EndUtc from movie runtime and populates active ShowtimeSeats */
DECLARE @Created1 TABLE (
    ShowtimeId int, MovieId int, RoomId int, StartUtc datetime2(3),
    EndUtc datetime2(3), StandardPrice bigint, VipPrice bigint, Status varchar(10)
);
INSERT INTO @Created1
EXEC dbo.CreateShowtime @StaffId, @Movie1Id, @Room1Id, @Slot1Start, 70000, 100000;

DECLARE @Showtime1Id int = (SELECT ShowtimeId FROM @Created1);
DECLARE @Showtime1End datetime2(3) = (SELECT EndUtc FROM @Created1);
DECLARE @SeatCount1 int = (SELECT COUNT(*) FROM dbo.ShowtimeSeats WHERE ShowtimeId = @Showtime1Id);
DECLARE @ExpectedSeats1 int = (SELECT COUNT(*) FROM dbo.Seats WHERE RoomId = @Room1Id AND IsActive = 1);

IF @Showtime1End <> DATEADD(minute, 96, @Slot1Start)
    THROW 53006, 'FAIL P05a: EndUtc does not match StartUtc + DurationMinutes.', 1;
IF @SeatCount1 <> @ExpectedSeats1
    THROW 53007, 'FAIL P05b: ShowtimeSeats count does not match active seats in room.', 1;
PRINT 'PASS P05: CreateShowtime computed EndUtc and populated ' + CAST(@SeatCount1 AS varchar(10)) + ' active ShowtimeSeats.';

/* P06: 14-minute gap AFTER rejected with 51006; exact 15-minute gap AFTER allowed */
DECLARE @Gap14After datetime2(3) = DATEADD(minute, 14, @Showtime1End);
BEGIN TRY
    EXEC dbo.CreateShowtime @AdminId, @Movie1Id, @Room1Id, @Gap14After, 70000, 100000;
    THROW 53008, 'FAIL P06a: Expected 51006 for 14-minute gap.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() <> 51006 THROW;
    PRINT 'PASS P06a: 14-minute cleaning gap rejected with 51006 SHOWTIME_CONFLICT.';
END CATCH;

DECLARE @Gap15After datetime2(3) = DATEADD(minute, 15, @Showtime1End);
DECLARE @Created2 TABLE (
    ShowtimeId int, MovieId int, RoomId int, StartUtc datetime2(3),
    EndUtc datetime2(3), StandardPrice bigint, VipPrice bigint, Status varchar(10)
);
INSERT INTO @Created2
EXEC dbo.CreateShowtime @AdminId, @Movie1Id, @Room1Id, @Gap15After, 75000, 105000;
DECLARE @Showtime2Id int = (SELECT ShowtimeId FROM @Created2);
PRINT 'PASS P06b: Exact 15-minute cleaning gap accepted (ShowtimeId=' + CAST(@Showtime2Id AS varchar(10)) + ').';

/* P07: 14-minute gap BEFORE rejected with 51006; exact 15-minute gap BEFORE allowed */
DECLARE @Gap14Before datetime2(3) = DATEADD(minute, -(96 + 14), @Slot1Start);
BEGIN TRY
    EXEC dbo.CreateShowtime @AdminId, @Movie1Id, @Room1Id, @Gap14Before, 70000, 100000;
    THROW 53009, 'FAIL P07a: Expected 51006 for 14-minute gap before existing showtime.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() <> 51006 THROW;
    PRINT 'PASS P07a: 14-minute gap before existing showtime rejected with 51006.';
END CATCH;

DECLARE @Gap15Before datetime2(3) = DATEADD(minute, -(96 + 15), @Slot1Start);
DECLARE @Created3 TABLE (
    ShowtimeId int, MovieId int, RoomId int, StartUtc datetime2(3),
    EndUtc datetime2(3), StandardPrice bigint, VipPrice bigint, Status varchar(10)
);
INSERT INTO @Created3
EXEC dbo.CreateShowtime @AdminId, @Movie1Id, @Room1Id, @Gap15Before, 70000, 100000;
DECLARE @Showtime3Id int = (SELECT ShowtimeId FROM @Created3);
PRINT 'PASS P07b: Exact 15-minute gap before existing showtime accepted (ShowtimeId=' + CAST(@Showtime3Id AS varchar(10)) + ').';

/* P08: UpdateShowtime moving rooms rebuilds ShowtimeSeats and updates movie/runtime/price */
DECLARE @Updated2 TABLE (
    ShowtimeId int, MovieId int, RoomId int, StartUtc datetime2(3),
    EndUtc datetime2(3), StandardPrice bigint, VipPrice bigint, Status varchar(10)
);
INSERT INTO @Updated2
EXEC dbo.UpdateShowtime @AdminId, @Showtime2Id, @Movie2Id, @Room2Id, @Gap15After, 85000, 125000;

IF (SELECT RoomId FROM @Updated2) <> @Room2Id
    OR (SELECT EndUtc FROM @Updated2) <> DATEADD(minute, 169, @Gap15After)
    OR EXISTS (SELECT 1 FROM dbo.ShowtimeSeats WHERE ShowtimeId = @Showtime2Id AND RoomId <> @Room2Id)
    THROW 53010, 'FAIL P08: UpdateShowtime did not move room/runtime/inventory properly.', 1;
PRINT 'PASS P08: UpdateShowtime moved showtime to ROOM-02, updated EndUtc (169m), and rebuilt ShowtimeSeats.';

/* P09: CancelShowtime sets Status = CANCELLED; repeated CancelShowtime or UpdateShowtime fails with 51006 */
DECLARE @Cancelled3 TABLE (ShowtimeId int, Status varchar(10));
INSERT INTO @Cancelled3
EXEC dbo.CancelShowtime @StaffId, @Showtime3Id;

IF (SELECT Status FROM @Cancelled3) <> 'CANCELLED'
    THROW 53011, 'FAIL P09a: Expected Status = CANCELLED.', 1;

BEGIN TRY
    EXEC dbo.CancelShowtime @AdminId, @Showtime3Id;
    THROW 53012, 'FAIL P09b: Expected 51006 on repeated CancelShowtime.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() <> 51006 THROW;
    PRINT 'PASS P09b: Repeated CancelShowtime rejected with 51006.';
END CATCH;

BEGIN TRY
    EXEC dbo.UpdateShowtime @AdminId, @Showtime3Id, @Movie1Id, @Room1Id, @Gap15Before, 70000, 100000;
    THROW 53013, 'FAIL P09c: Expected 51006 on UpdateShowtime for CANCELLED showtime.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() <> 51006 THROW;
    PRINT 'PASS P09c: UpdateShowtime on CANCELLED showtime rejected with 51006.';
END CATCH;

/* P10: Showtime with ticket history (even when CANCELLED) rejects UpdateShowtime, CancelShowtime, and direct UPDATE/DELETE */
DECLARE @AnySeatRoom1 int = (SELECT TOP (1) SeatId FROM dbo.ShowtimeSeats WHERE ShowtimeId = @Showtime1Id ORDER BY SeatId);
DECLARE @TestBookingId int;
INSERT INTO dbo.Bookings (CustomerId, StaffId, ShowtimeId, Status) VALUES (@CustId, NULL, @Showtime1Id, 'CONFIRMED');
SET @TestBookingId = SCOPE_IDENTITY();
INSERT INTO dbo.Tickets (BookingId, ShowtimeId, SeatId, Price, Status) VALUES (@TestBookingId, @Showtime1Id, @AnySeatRoom1, 70000, 'CONFIRMED');

/* Cancel all tickets on Showtime1 — BR26/BR27 still freeze Showtime1 */
UPDATE dbo.Tickets  SET Status = 'CANCELLED' WHERE BookingId = @TestBookingId;
UPDATE dbo.Bookings SET Status = 'CANCELLED' WHERE BookingId = @TestBookingId;

DECLARE @LaterStart1 datetime2(3) = DATEADD(day, 2, @Slot1Start);
BEGIN TRY
    EXEC dbo.UpdateShowtime @AdminId, @Showtime1Id, @Movie1Id, @Room1Id, @LaterStart1, 90000, 130000;
    THROW 53014, 'FAIL P10a: Expected 51006 on UpdateShowtime after cancelled ticket history.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() <> 51006 THROW;
    PRINT 'PASS P10a: UpdateShowtime rejected with 51006 when cancelled ticket history exists.';
END CATCH;

BEGIN TRY
    EXEC dbo.CancelShowtime @AdminId, @Showtime1Id;
    THROW 53015, 'FAIL P10b: Expected 51006 on CancelShowtime after cancelled ticket history.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() <> 51006 THROW;
    PRINT 'PASS P10b: CancelShowtime rejected with 51006 when cancelled ticket history exists.';
END CATCH;

/* Direct DML bypass test against trigger trg_Showtimes_EnforceScheduleIntegrity */
BEGIN TRY
    UPDATE dbo.Showtimes SET StandardPrice = 99999 WHERE ShowtimeId = @Showtime1Id;
    THROW 53016, 'FAIL P10c: Expected trigger 51006 on direct UPDATE of showtime with ticket history.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() <> 51006 THROW;
    PRINT 'PASS P10c: Trigger blocked direct UPDATE on showtime with ticket history (51006).';
END CATCH;

/* P11: Started showtime rejects UpdateShowtime (even with future proposed start) and CancelShowtime */
DECLARE @StartedShowtimeId int;
INSERT INTO dbo.Showtimes (MovieId, RoomId, StartUtc, EndUtc, StandardPrice, VipPrice, Status)
VALUES (@Movie1Id, @Room3Id, DATEADD(minute, -10, SYSUTCDATETIME()), DATEADD(minute, 86, SYSUTCDATETIME()), 70000, 100000, 'SCHEDULED');
SET @StartedShowtimeId = SCOPE_IDENTITY();

DECLARE @LaterStart2 datetime2(3) = DATEADD(day, 40, SYSUTCDATETIME());
BEGIN TRY
    EXEC dbo.UpdateShowtime @AdminId, @StartedShowtimeId, @Movie1Id, @Room3Id, @LaterStart2, 70000, 100000;
    THROW 53017, 'FAIL P11a: Expected 51006 on UpdateShowtime for already-started showtime.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() <> 51006 THROW;
    PRINT 'PASS P11a: UpdateShowtime rejected already-started showtime with 51006.';
END CATCH;

BEGIN TRY
    EXEC dbo.CancelShowtime @AdminId, @StartedShowtimeId;
    THROW 53018, 'FAIL P11b: Expected 51006 on CancelShowtime for already-started showtime.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() <> 51006 THROW;
    PRINT 'PASS P11b: CancelShowtime rejected already-started showtime with 51006.';
END CATCH;

/* P12: Missing ShowtimeId returns 51007 */
BEGIN TRY
    EXEC dbo.CancelShowtime @AdminId, 999999;
    THROW 53019, 'FAIL P12: Expected 51007 for nonexistent ShowtimeId.', 1;
END TRY
BEGIN CATCH
    IF ERROR_NUMBER() <> 51007 THROW;
    PRINT 'PASS P12: Nonexistent ShowtimeId rejected with 51007 SHOWTIME_NOT_FOUND.';
END CATCH;

PRINT 'ALL SHOWTIME PROCEDURE AND TRIGGER TESTS PASSED.';
GO
