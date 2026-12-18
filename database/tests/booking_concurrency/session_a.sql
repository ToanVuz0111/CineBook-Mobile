:on error exit
-- Load booking_fixture.sql and action.sql in this connection before running.
SET NOCOUNT ON;
IF DB_NAME()<>N'CineBook_Test' AND DB_NAME() NOT LIKE N'CineBook[_]Test[_]TV3[_]%'
    THROW 53100,'Select the disposable test database.',1;
IF (SELECT is_read_committed_snapshot_on FROM sys.databases WHERE database_id=DB_ID())=1
    THROW 53100,'The test gate needs locking READ COMMITTED on this disposable database.',1;

-- A single suite per instance. An existing coordinator makes CREATE fail without replacing it.
CREATE TABLE ##CineBookTV3Race (
    Step int PRIMARY KEY, DbId int, Scenario varchar(20), ShowtimeId int, SeatId int, BookingId int, Done bit
);
DECLARE @cases TABLE (Step int PRIMARY KEY, Scenario varchar(20));
INSERT @cases VALUES (1,'B03'),(2,'B16'),(3,'B18-sale'),(4,'B18-update'),(5,'B19-sale'),(6,'B19-cancel');
INSERT @cases VALUES (7,'online-counter'),(8,'counter-counter');
DECLARE @step int=1,@case varchar(20),@show int,@seat int,@vip int,@booking int,@gate nvarchar(255),
        @limit datetime2,@one int=(SELECT UserId FROM dbo.Users WHERE Username=N'customer01');
WHILE @step<=8
BEGIN
    SELECT @case=Scenario FROM @cases WHERE Step=@step;
    EXEC #NewBookingFixture 4320,@show OUTPUT,@seat OUTPUT,@vip OUTPUT;
    SET @booking=NULL;
    IF @case='B16'
    BEGIN
        DECLARE @json nvarchar(32)=CONCAT('[',@seat,']');
        EXEC dbo.CreateBooking @one,@one,0,@show,@json,'SUCCESS';
        SELECT @booking=BookingId FROM dbo.Bookings WHERE ShowtimeId=@show;
    END;
    INSERT ##CineBookTV3Race VALUES (@step,DB_ID(),@case,@show,@seat,@booking,0);
    RAISERROR('Fixture ready for Session B, step %d',10,1,@step) WITH NOWAIT;
    SET @gate=CONCAT('TV3-test-ready:',@show);
    SET @limit=DATEADD(second,90,SYSUTCDATETIME());
    WHILE APPLOCK_TEST('public',@gate,'Exclusive','Session')=1
    BEGIN
        IF SYSUTCDATETIME()>@limit THROW 53101,'Session B did not establish the gate.',1;
        WAITFOR DELAY '00:00:00.050';
    END;

    EXEC #RaceAction @case,1,@show,@seat,@booking;
    WHILE NOT EXISTS (SELECT 1 FROM ##CineBookTV3Race WHERE Step=@step AND Done=1)
    BEGIN
        IF SYSUTCDATETIME()>@limit THROW 53101,'Session B did not finish; inspect its output.',1;
        WAITFOR DELAY '00:00:00.050';
    END;

    DECLARE @sales int=CASE WHEN @case='B19-cancel' THEN 0 ELSE 1 END,
            @price bigint=CASE WHEN @case='B18-update' THEN 99000 ELSE 70000 END,
            @status varchar(10)=CASE WHEN @case='B16' THEN 'CANCELLED' ELSE 'CONFIRMED' END;
    IF NOT EXISTS (SELECT 1 FROM dbo.Showtimes WHERE ShowtimeId=@show AND StandardPrice=@price AND
        Status=CASE WHEN @case='B19-cancel' THEN 'CANCELLED' ELSE 'SCHEDULED' END)
        OR (SELECT COUNT(*) FROM dbo.Bookings WHERE ShowtimeId=@show)<>@sales
        OR EXISTS (SELECT 1 FROM dbo.Bookings WHERE ShowtimeId=@show AND
            (CustomerId<>@one OR Status<>@status OR
             ISNULL(StaffId,-1)<>CASE WHEN @case='counter-counter' THEN
                (SELECT UserId FROM dbo.Users WHERE Username=N'staff01') ELSE -1 END))
        OR (SELECT COUNT(*) FROM dbo.Tickets WHERE ShowtimeId=@show)<>@sales
        OR EXISTS (SELECT 1 FROM dbo.Tickets WHERE ShowtimeId=@show AND
            (SeatId<>@seat OR Price<>@price OR Status<>@status))
        OR (SELECT COUNT(*) FROM dbo.Payments p JOIN dbo.Bookings b ON b.BookingId=p.BookingId
            WHERE b.ShowtimeId=@show AND p.PaymentType='PAYMENT')<>@sales
        OR (SELECT COUNT(*) FROM dbo.Payments p JOIN dbo.Bookings b ON b.BookingId=p.BookingId
            WHERE b.ShowtimeId=@show AND p.PaymentType='REFUND')<>CASE WHEN @case='B16' THEN 1 ELSE 0 END
        OR EXISTS (SELECT 1 FROM dbo.Payments p JOIN dbo.Bookings b ON b.BookingId=p.BookingId
            WHERE b.ShowtimeId=@show AND (p.Amount<>@price OR p.PaymentStatus<>'SUCCESS'))
        THROW 53103,'Committed screening, header, ticket or ledger differs from expected.',1;
    PRINT CONCAT('PASS ',@case,' show=',@show,' bookings=',@sales,' ticket price=',@price);
    SET @step+=1;
END;
DROP TABLE ##CineBookTV3Race;
GO
