-- Include from SQLCMD mode. Local temporary procedure lives only in this connection.
CREATE PROCEDURE #NewBookingFixture
    @minutes int, @show int OUTPUT, @standard int OUTPUT, @vip int OUTPUT
AS
BEGIN
    SET NOCOUNT ON;
    IF DB_NAME() <> N'CineBook_Test' AND DB_NAME() NOT LIKE N'CineBook[_]Test[_]TV3[_]%'
        THROW 53000, 'A disposable CineBook test database is required.', 1;
    DECLARE @room int, @code nvarchar(32) = REPLACE(CONVERT(nvarchar(36),NEWID()),'-','');
    INSERT dbo.Rooms (RoomCode) VALUES (@code);
    SET @room = SCOPE_IDENTITY();
    INSERT dbo.Seats (RoomId,SeatCode,SeatTypeId)
        SELECT @room, TypeCode, SeatTypeId FROM dbo.SeatTypes WHERE TypeCode IN ('STANDARD','VIP');
    SELECT @standard = SeatId FROM dbo.Seats WHERE RoomId = @room AND SeatCode = 'STANDARD';
    SELECT @vip = SeatId FROM dbo.Seats WHERE RoomId = @room AND SeatCode = 'VIP';
    DECLARE @movie int = (SELECT MIN(MovieId) FROM dbo.Movies WHERE IsActive = 1),
        @start datetime2(3) = DATEADD(minute,@minutes,SYSUTCDATETIME()),
        @staff int = (SELECT UserId FROM dbo.Users WHERE Username = N'staff01');
    IF @movie IS NULL OR @standard IS NULL OR @vip IS NULL OR @staff IS NULL
        THROW 53000, 'Missing catalog or auth seed.', 1;
    -- The TV2 procedure creates inventory. Shift the unsold show only for the started case.
    DECLARE @future datetime2(3) = CASE WHEN @minutes <= 0 THEN DATEADD(day,1,@start) ELSE @start END;
    EXEC dbo.CreateShowtime @staff,@movie,@room,@future,70000,110000;
    SELECT @show = ShowtimeId FROM dbo.Showtimes WHERE RoomId = @room;
    IF @minutes <= 0
        UPDATE dbo.Showtimes SET StartUtc = @start, EndUtc = DATEADD(minute,DATEDIFF(minute,StartUtc,EndUtc),@start)
        WHERE ShowtimeId = @show;
END;
GO
