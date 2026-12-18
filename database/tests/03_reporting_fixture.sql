-- Run as setup user after the TV2 scripts. The reserved room identifies this fixture.
SET NOCOUNT ON;
SET QUOTED_IDENTIFIER ON;
SET XACT_ABORT ON;
IF DB_NAME() NOT IN (N'CineBook_Test', N'CineBook_Reporting_Test')
    THROW 52000, 'Reporting fixture requires a designated test database.', 1;

BEGIN TRANSACTION;
IF EXISTS (SELECT 1 FROM dbo.Rooms WITH (UPDLOCK, HOLDLOCK) WHERE RoomCode = N'TV4-RECON')
BEGIN
    COMMIT;
    PRINT 'Fixture room already present. Run verification to check its contents.';
    RETURN;
END;

INSERT dbo.Rooms (RoomCode) VALUES (N'TV4-RECON');
DECLARE @Room int = SCOPE_IDENTITY();
INSERT dbo.Seats (RoomId, SeatCode, SeatTypeId)
SELECT @Room, CASE TypeCode WHEN 'STANDARD' THEN 'A01' ELSE 'C01' END, SeatTypeId
FROM dbo.SeatTypes;
IF @@ROWCOUNT <> 2 THROW 52001, 'Apply cinema catalog seed first.', 1;

DECLARE @Customer int = (SELECT UserId FROM dbo.Users WHERE Username = N'customer01');
DECLARE @Shows TABLE (
    title nvarchar(200), startUtc datetime2(3), standardPrice bigint, vipPrice bigint,
    paidUtc datetime2(3), refundUtc datetime2(3), amount bigint
);
INSERT @Shows VALUES
(N'Interstellar', '2026-12-10T02:00:00', 85000, 100000, '2026-12-01T08:00:00', '2026-12-01T17:00:00', 185000),
(N'Inception', '2026-12-10T06:00:00', 185000, 200000, '2026-12-01T09:00:00', NULL, 185000),
(N'Dune: Part Two', '2026-12-10T10:00:00', 50000, 65000, '2026-12-01T10:00:00', '2026-12-01T16:59:59.999', 50000);

INSERT dbo.Showtimes (MovieId, RoomId, StartUtc, EndUtc, StandardPrice, VipPrice)
SELECT m.MovieId, @Room, f.startUtc, DATEADD(minute, m.DurationMinutes, f.startUtc),
       f.standardPrice, f.vipPrice
FROM @Shows AS f JOIN dbo.Movies AS m ON m.Title = f.title;
IF @@ROWCOUNT <> 3 THROW 52002, 'Expected exactly three fixture movies.', 1;

INSERT dbo.ShowtimeSeats (ShowtimeId, SeatId, RoomId)
SELECT s.ShowtimeId, seat.SeatId, @Room
FROM dbo.Showtimes AS s JOIN dbo.Seats AS seat ON seat.RoomId = s.RoomId
WHERE s.RoomId = @Room;

INSERT dbo.Bookings (CustomerId, ShowtimeId, BookedUtc, Status)
SELECT @Customer, s.ShowtimeId, f.paidUtc,
       CASE WHEN f.refundUtc IS NULL THEN 'CONFIRMED' ELSE 'CANCELLED' END
FROM @Shows AS f JOIN dbo.Showtimes AS s ON s.StartUtc = f.startUtc AND s.RoomId = @Room;

INSERT dbo.Tickets (BookingId, ShowtimeId, SeatId, Price, Status)
SELECT b.BookingId, s.ShowtimeId, seat.SeatId,
       CASE seat.SeatCode WHEN 'A01' THEN s.StandardPrice ELSE s.VipPrice END, b.Status
FROM dbo.Bookings AS b JOIN dbo.Showtimes AS s ON s.ShowtimeId = b.ShowtimeId
JOIN dbo.Seats AS seat ON seat.RoomId = s.RoomId
JOIN @Shows AS f ON f.startUtc = s.StartUtc
WHERE s.RoomId = @Room AND (seat.SeatCode = 'A01' OR f.title = N'Interstellar');

INSERT dbo.Payments (BookingId, PaymentType, Amount, TransactionUtc)
SELECT b.BookingId, p.kind, f.amount, p.postedUtc
FROM @Shows AS f JOIN dbo.Showtimes AS s ON s.StartUtc = f.startUtc AND s.RoomId = @Room
JOIN dbo.Bookings AS b ON b.ShowtimeId = s.ShowtimeId
CROSS APPLY (VALUES ('PAYMENT', f.paidUtc), ('REFUND', f.refundUtc)) AS p(kind, postedUtc)
WHERE p.postedUtc IS NOT NULL;
COMMIT;
PRINT 'Reporting fixture created.';
