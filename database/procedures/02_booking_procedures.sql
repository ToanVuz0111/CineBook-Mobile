-- Install in the current application database after the TV2 schema and integrity indexes.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
IF DB_ID() <= 4 OR (SELECT compatibility_level FROM sys.databases WHERE database_id = DB_ID()) < 130
BEGIN
    RAISERROR('Select an application database at compatibility level 130 or higher.', 16, 1);
    SET NOEXEC ON;
END;
GO

CREATE OR ALTER PROCEDURE dbo.CreateBooking
    @ActorId int,
    @CustomerId int,
    @IsCounter bit,
    @ShowtimeId int,
    @SeatIdsJson nvarchar(max),
    @PaymentOutcome varchar(8)
AS
BEGIN
    SET NOCOUNT ON;
    -- Reject a caller-owned transaction without dooming it (RAISERROR ignores XACT_ABORT).
    IF @@TRANCOUNT <> 0
    BEGIN
        RAISERROR('CreateBooking requires an autocommit connection.', 16, 1);
        RETURN;
    END;
    SET IMPLICIT_TRANSACTIONS OFF;
    SET XACT_ABORT ON;
    SET TRANSACTION ISOLATION LEVEL READ COMMITTED;

    BEGIN TRY
        IF @IsCounter IS NULL OR @ShowtimeId IS NULL OR @CustomerId IS NULL
            OR @PaymentOutcome IS NULL OR DATALENGTH(@PaymentOutcome) <> 7
            OR @PaymentOutcome COLLATE Latin1_General_100_BIN2 NOT IN ('SUCCESS','FAILURE')
            THROW 51002, 'VALIDATION_ERROR', 1;

        -- ISJSON on compatibility 130 accepts both objects and arrays.
        DECLARE @first int = PATINDEX(N'%[^ ' + NCHAR(9) + NCHAR(10) + NCHAR(13) + N']%',
            COALESCE(@SeatIdsJson, N'') COLLATE Latin1_General_100_BIN2);
        IF ISNULL(ISJSON(@SeatIdsJson), 0) = 0 OR SUBSTRING(@SeatIdsJson,@first,1) <> N'['
            THROW 51011, 'INVALID_SEAT_SELECTION', 1;
        DECLARE @requested TABLE (SeatId int NULL);
        INSERT @requested
        SELECT CASE WHEN [type] = 2 AND DATALENGTH(value) BETWEEN 2 AND 20
                         AND value COLLATE Latin1_General_100_BIN2 NOT LIKE N'%[^0-9]%'
                    THEN TRY_CONVERT(int, LEFT(value,10)) END
        FROM OPENJSON(@SeatIdsJson);
        IF NOT EXISTS (SELECT 1 FROM @requested)
            OR EXISTS (SELECT SeatId FROM @requested GROUP BY SeatId
                       HAVING SeatId IS NULL OR SeatId <= 0 OR COUNT_BIG(*) > 1)
            THROW 51011, 'INVALID_SEAT_SELECTION', 1;

        BEGIN TRANSACTION;
        -- TV2 takes Room locks first. Both modules serialize on the same Showtime lock.
        DECLARE @resource nvarchar(255) = CONCAT(N'Showtime:', @ShowtimeId), @rc int;
        EXEC @rc = sys.sp_getapplock @Resource=@resource, @LockMode='Exclusive',
             @LockOwner='Transaction', @LockTimeout=10000, @DbPrincipal='public';
        IF @rc < 0 THROW 51099, 'Failed to acquire showtime lock.', 1;

        IF (@IsCounter = 0 AND @ActorId <> @CustomerId) OR NOT EXISTS (
            SELECT 1 FROM dbo.Users u WITH (HOLDLOCK)
            JOIN dbo.UserRoles ur WITH (HOLDLOCK) ON ur.UserId = u.UserId
            JOIN dbo.Roles r WITH (HOLDLOCK) ON r.RoleId = ur.RoleId
            WHERE u.UserId = @ActorId AND u.IsActive = 1
              AND r.RoleCode = CASE @IsCounter WHEN 1 THEN 'STAFF' ELSE 'CUSTOMER' END)
            THROW 51001, 'ACCESS_DENIED', 1;
        IF @IsCounter = 1 AND NOT EXISTS (
            SELECT 1 FROM dbo.Users u WITH (HOLDLOCK)
            JOIN dbo.UserRoles ur WITH (HOLDLOCK) ON ur.UserId = u.UserId
            JOIN dbo.Roles r WITH (HOLDLOCK) ON r.RoleId = ur.RoleId
            WHERE u.UserId = @CustomerId AND u.IsActive = 1 AND r.RoleCode = 'CUSTOMER')
            THROW 51008, 'CUSTOMER_NOT_FOUND', 1;

        DECLARE @start datetime2(3), @status varchar(10), @room int, @standard bigint, @vip bigint;
        SELECT @start = StartUtc, @status = Status, @room = RoomId,
               @standard = StandardPrice, @vip = VipPrice
        FROM dbo.Showtimes WITH (HOLDLOCK) WHERE ShowtimeId = @ShowtimeId;
        IF @start IS NULL THROW 51007, 'SHOWTIME_NOT_FOUND', 1;
        IF @status <> 'SCHEDULED' THROW 51010, 'SHOWTIME_CANCELLED', 1;

        DECLARE @seats TABLE (SeatId int PRIMARY KEY, SeatCode nvarchar(16), IsActive bit, Price bigint);
        INSERT @seats
        SELECT s.SeatId, s.SeatCode, s.IsActive,
               CASE st.TypeCode WHEN 'STANDARD' THEN @standard WHEN 'VIP' THEN @vip END
        FROM @requested q
        JOIN dbo.ShowtimeSeats ss WITH (HOLDLOCK) ON ss.SeatId = q.SeatId
            AND ss.ShowtimeId = @ShowtimeId AND ss.RoomId = @room
        JOIN dbo.Seats s WITH (HOLDLOCK) ON s.SeatId = ss.SeatId AND s.RoomId = ss.RoomId
        JOIN dbo.SeatTypes st WITH (HOLDLOCK) ON st.SeatTypeId = s.SeatTypeId;
        DECLARE @now datetime2(3) = SYSUTCDATETIME();
        IF @start <= @now THROW 51009, 'SHOWTIME_STARTED', 1;
        IF (SELECT COUNT_BIG(*) FROM @seats) <> (SELECT COUNT_BIG(*) FROM @requested)
            THROW 51011, 'INVALID_SEAT_SELECTION', 1;
        IF EXISTS (SELECT 1 FROM @seats WHERE IsActive = 0) OR EXISTS (
            SELECT 1 FROM dbo.Tickets t JOIN @seats s ON s.SeatId = t.SeatId
            WHERE t.ShowtimeId = @ShowtimeId AND t.Status = 'CONFIRMED')
            THROW 51012, 'SEAT_UNAVAILABLE', 1;

        INSERT dbo.Bookings (CustomerId, StaffId, ShowtimeId, BookedUtc, Status)
        VALUES (@CustomerId, CASE WHEN @IsCounter = 1 THEN @ActorId END, @ShowtimeId, @now, 'CONFIRMED');
        DECLARE @bookingId int = SCOPE_IDENTITY();
        DECLARE @sold TABLE (TicketId int, SeatId int, Price bigint);
        INSERT dbo.Tickets (BookingId, ShowtimeId, SeatId, Price, Status)
        OUTPUT inserted.TicketId, inserted.SeatId, inserted.Price INTO @sold
        SELECT @bookingId, @ShowtimeId, SeatId, Price, 'CONFIRMED' FROM @seats;
        IF @PaymentOutcome = 'FAILURE' THROW 51013, 'PAYMENT_FAILED', 1;
        DECLARE @total bigint = (SELECT SUM(Price) FROM @sold);
        INSERT dbo.Payments (BookingId, PaymentType, PaymentStatus, Amount, TransactionUtc)
        VALUES (@bookingId, 'PAYMENT', 'SUCCESS', @total, @now);
        COMMIT TRANSACTION;

        SELECT @bookingId AS BookingId, @ShowtimeId AS ShowtimeId, 'CONFIRMED' AS Status, @total AS TotalAmount;
        SELECT t.TicketId, s.SeatCode, t.Price FROM @sold t JOIN @seats s ON s.SeatId = t.SeatId
        ORDER BY t.TicketId;
    END TRY
    BEGIN CATCH
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        IF ERROR_NUMBER() IN (2601,2627)
            AND CHARINDEX('''dbo.Tickets''', ERROR_MESSAGE()) > 0
            AND CHARINDEX('''UX_Tickets_ActiveSeat''', ERROR_MESSAGE()) > 0
            THROW 51012, 'SEAT_UNAVAILABLE', 1;
        THROW;
    END CATCH;
END;
GO

CREATE OR ALTER PROCEDURE dbo.CancelBookingAndRefund
    @ActorId int,
    @BookingId int
AS
BEGIN
    SET NOCOUNT ON;
    IF @@TRANCOUNT <> 0
    BEGIN
        RAISERROR('CancelBookingAndRefund requires an autocommit connection.', 16, 1);
        RETURN;
    END;
    SET IMPLICIT_TRANSACTIONS OFF;
    SET XACT_ABORT ON;
    SET TRANSACTION ISOLATION LEVEL READ COMMITTED;

    BEGIN TRY
        IF @BookingId IS NULL THROW 51002, 'VALIDATION_ERROR', 1;
        -- Discovery only. This read ends before acquiring any transaction-owned locks.
        DECLARE @showtimeId int = (SELECT ShowtimeId FROM dbo.Bookings WHERE BookingId = @BookingId);
        IF @showtimeId IS NULL THROW 51014, 'BOOKING_NOT_FOUND', 1;
        BEGIN TRANSACTION;
        DECLARE @resource nvarchar(255) = CONCAT(N'Showtime:', @showtimeId), @rc int;
        EXEC @rc = sys.sp_getapplock @Resource=@resource, @LockMode='Exclusive',
             @LockOwner='Transaction', @LockTimeout=10000, @DbPrincipal='public';
        IF @rc < 0 THROW 51099, 'Failed to acquire showtime lock.', 1;

        DECLARE @owner int, @status varchar(10), @start datetime2(3);
        SELECT @owner = b.CustomerId, @status = b.Status, @start = s.StartUtc
        FROM dbo.Bookings b WITH (UPDLOCK,HOLDLOCK)
        JOIN dbo.Showtimes s WITH (HOLDLOCK) ON s.ShowtimeId = b.ShowtimeId
        WHERE b.BookingId = @BookingId AND b.ShowtimeId = @showtimeId;
        IF @owner IS NULL THROW 51014, 'BOOKING_NOT_FOUND', 1;
        IF @owner <> @ActorId OR NOT EXISTS (
            SELECT 1 FROM dbo.Users u WITH (HOLDLOCK)
            JOIN dbo.UserRoles ur WITH (HOLDLOCK) ON ur.UserId = u.UserId
            JOIN dbo.Roles r WITH (HOLDLOCK) ON r.RoleId = ur.RoleId
            WHERE u.UserId = @ActorId AND u.IsActive = 1 AND r.RoleCode = 'CUSTOMER')
            THROW 51001, 'ACCESS_DENIED', 1;
        IF @status <> 'CONFIRMED' THROW 51015, 'BOOKING_ALREADY_CANCELLED', 1;
        DECLARE @now datetime2(3) = SYSUTCDATETIME();
        IF NOT (@start >= DATEADD(minute, 30, @now))
            THROW 51016, 'CANCELLATION_DEADLINE_PASSED', 1;

        DECLARE @refund bigint = (SELECT Amount FROM dbo.Payments WITH (HOLDLOCK)
            WHERE BookingId = @BookingId AND PaymentType = 'PAYMENT' AND PaymentStatus = 'SUCCESS');
        -- A confirmed sale with no successful charge is a database invariant failure.
        IF @refund IS NULL THROW 50000, 'Confirmed booking is missing its successful payment.', 1;
        UPDATE dbo.Bookings SET Status = 'CANCELLED' WHERE BookingId = @BookingId;
        UPDATE dbo.Tickets SET Status = 'CANCELLED' WHERE BookingId = @BookingId;
        INSERT dbo.Payments (BookingId, PaymentType, PaymentStatus, Amount, TransactionUtc)
        VALUES (@BookingId, 'REFUND', 'SUCCESS', @refund, @now);
        COMMIT TRANSACTION;
        SELECT @BookingId AS BookingId, 'CANCELLED' AS Status, @refund AS RefundAmount;
    END TRY
    BEGIN CATCH
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO
SET NOEXEC OFF;
GO
