:on error exit
-- Run booking_fixture.sql first in this connection.

CREATE PROCEDURE #ExpectError
    @label varchar(64), @expected int, @actor int, @customer int = NULL, @counter bit = 0,
    @show int = NULL, @json nvarchar(max) = NULL, @outcome varchar(8) = 'SUCCESS',
    @cancel int = NULL
AS
BEGIN
    SET NOCOUNT ON;
    SELECT * INTO #headers FROM dbo.Bookings;
    SELECT * INTO #tickets FROM dbo.Tickets;
    SELECT * INTO #postings FROM dbo.Payments;
    DECLARE @actual int;
    BEGIN TRY
        IF @cancel IS NULL EXEC dbo.CreateBooking @actor,@customer,@counter,@show,@json,@outcome;
        ELSE EXEC dbo.CancelBookingAndRefund @actor,@cancel;
    END TRY
    BEGIN CATCH
        SET @actual = ERROR_NUMBER();
        IF @actual <> @expected THROW;
    END CATCH;
    IF @actual IS NULL OR @@TRANCOUNT <> 0 OR XACT_STATE() <> 0
        THROW 53001, 'Missing rejection or leaked transaction.', 1;
    -- PKs make count + one-way set difference sufficient for exact row equality.
    IF (SELECT COUNT_BIG(*) FROM #headers) <> (SELECT COUNT_BIG(*) FROM dbo.Bookings)
        OR EXISTS (SELECT * FROM #headers EXCEPT SELECT * FROM dbo.Bookings)
        OR (SELECT COUNT_BIG(*) FROM #tickets) <> (SELECT COUNT_BIG(*) FROM dbo.Tickets)
        OR EXISTS (SELECT * FROM #tickets EXCEPT SELECT * FROM dbo.Tickets)
        OR (SELECT COUNT_BIG(*) FROM #postings) <> (SELECT COUNT_BIG(*) FROM dbo.Payments)
        OR EXISTS (SELECT * FROM #postings EXCEPT SELECT * FROM dbo.Payments)
        THROW 53002, 'Rejected call changed booking, ticket or payment rows.', 1;
    PRINT CONCAT('PASS ', @label, ' expected=', @expected, ' actual=', @actual);
END;
GO
SET NOCOUNT ON;
DECLARE @one int = (SELECT UserId FROM dbo.Users WHERE Username=N'customer01'),
        @two int = (SELECT UserId FROM dbo.Users WHERE Username=N'customer02'),
        @staff int = (SELECT UserId FROM dbo.Users WHERE Username=N'staff01'),
        @admin int = (SELECT UserId FROM dbo.Users WHERE Username=N'admin');
IF @one IS NULL OR @two IS NULL OR @staff IS NULL OR @admin IS NULL THROW 53000,'Missing auth seed.',1;
DECLARE @show int,@s int,@v int,@other int,@foreign int,@unused int;
EXEC #NewBookingFixture 4320,@show OUTPUT,@s OUTPUT,@v OUTPUT;
EXEC #NewBookingFixture -5,@other OUTPUT,@foreign OUTPUT,@unused OUTPUT;
DECLARE @single nvarchar(max)=CONCAT('[',@s,']'), @pair nvarchar(max)=CONCAT('[',@s,',',@v,']'),
        @mixed nvarchar(max)=CONCAT('[',@s,',2147483647]'), @dup nvarchar(max)=CONCAT('[',@s,',',@s,']'),
        @away nvarchar(max)=CONCAT('[',@foreign,']');
IF EXISTS (SELECT 1 FROM dbo.Seats WHERE SeatId=2147483647) THROW 53000,'Missing-seat fixture collision.',1;
EXEC #ExpectError 'B04 mixed',51011,@one,@one,0,@show,@mixed;
EXEC #ExpectError 'B05 duplicate',51011,@one,@one,0,@show,@dup;
EXEC #ExpectError 'B06 wrong room',51011,@one,@one,0,@show,@away;
EXEC #ExpectError 'B07 started',51009,@one,@one,0,@other,@away;
EXEC #ExpectError 'B09 rollback',51013,@one,@one,0,@show,@pair,'FAILURE';

DECLARE @invalid TABLE (n int IDENTITY, sample nvarchar(max));
INSERT @invalid VALUES (NULL),(''),('['),('{}'),('[]'),('[1,"2"]'),('[true]'),('[null]'),
    ('[{}]'),('[[1]]'),('[1.25]'),('[1e1]'),('[0]'),('[-1]'),('[2147483648]');
DECLARE @i int=1,@sample nvarchar(max);
WHILE @i <= (SELECT COUNT(*) FROM @invalid)
BEGIN
    SELECT @sample=sample FROM @invalid WHERE n=@i;
    EXEC #ExpectError 'JSON element/shape',51011,@one,@one,0,@show,@sample;
    SET @i+=1;
END;
EXEC #ExpectError 'invalid outcome',51002,@one,@one,0,@show,@single,'success';
EXEC #ExpectError 'missing showtime',51007,@one,@one,0,-1,@single;
EXEC #ExpectError 'missing booking',51014,@one,@cancel=-1;
EXEC #ExpectError 'impersonation',51001,@one,@two,0,@show,@single;
EXEC #ExpectError 'wrong role',51001,@admin,@one,1,@show,@single;
EXEC #ExpectError 'B11 missing customer',51008,@staff,-1,1,@show,@single;
EXEC #ExpectError 'B11 noncustomer',51008,@staff,@staff,1,@show,@single;
-- Make a private inactive customer, leaving the seed accounts available to other fixtures.
INSERT dbo.Users (Username,PasswordHash,FullName,IsActive)
SELECT CONVERT(nvarchar(36),NEWID()), PasswordHash, N'TV3 inactive fixture', 0 FROM dbo.Users WHERE UserId=@one;
DECLARE @inactive int=SCOPE_IDENTITY();
INSERT dbo.UserRoles SELECT @inactive,RoleId FROM dbo.Roles WHERE RoleCode='CUSTOMER';
EXEC #ExpectError 'B11 inactive customer',51008,@staff,@inactive,1,@show,@single;
EXEC #ExpectError 'inactive actor',51001,@inactive,@inactive,0,@show,@single;
UPDATE dbo.Seats SET IsActive=0 WHERE SeatId=@s;
EXEC #ExpectError 'inactive seat',51012,@one,@one,0,@show,@single;
UPDATE dbo.Seats SET IsActive=1 WHERE SeatId=@s;

-- Buy both seats that were free before the failed payment.
EXEC dbo.CreateBooking @one,@one,0,@show,@pair,'SUCCESS';
DECLARE @booking int=(SELECT BookingId FROM dbo.Bookings WHERE ShowtimeId=@show);
IF @booking IS NULL OR NOT EXISTS (SELECT 1 FROM dbo.Bookings WHERE BookingId=@booking AND
    CustomerId=@one AND StaffId IS NULL AND Status='CONFIRMED')
    OR (SELECT COUNT(*) FROM dbo.Tickets WHERE BookingId=@booking AND Status='CONFIRMED')<>2
    OR NOT EXISTS (SELECT 1 FROM dbo.Tickets WHERE BookingId=@booking AND SeatId=@s AND Price=70000)
    OR NOT EXISTS (SELECT 1 FROM dbo.Tickets WHERE BookingId=@booking AND SeatId=@v AND Price=110000)
    OR NOT EXISTS (SELECT 1 FROM dbo.Payments WHERE BookingId=@booking AND PaymentType='PAYMENT'
        AND PaymentStatus='SUCCESS' AND Amount=(SELECT SUM(Price) FROM dbo.Tickets WHERE BookingId=@booking))
    THROW 53003,'B02 ticket prices, owner or charge mismatch.',1;
PRINT 'PASS B02 multi-seat purchase';
EXEC #ExpectError 'sold seat',51012,@two,@two,0,@show,@single;
EXEC #ExpectError 'B15 wrong owner',51001,@two,@cancel=@booking;
EXEC #ExpectError 'staff cancellation',51001,@staff,@cancel=@booking;
SELECT * INTO #originalCharge FROM dbo.Payments WHERE BookingId=@booking;
SELECT TicketId,SeatId,Price INTO #originalTickets FROM dbo.Tickets WHERE BookingId=@booking;
-- Change the private layout's classification after sale. Refund and old tickets retain purchase values.
UPDATE dbo.Seats SET SeatTypeId=(SELECT SeatTypeId FROM dbo.SeatTypes WHERE TypeCode='VIP') WHERE SeatId=@s;
EXEC dbo.CancelBookingAndRefund @one,@booking;
IF NOT EXISTS (SELECT 1 FROM dbo.Bookings WHERE BookingId=@booking AND Status='CANCELLED')
    OR (SELECT COUNT(*) FROM dbo.Tickets WHERE BookingId=@booking AND Status='CANCELLED')<>2
    OR NOT EXISTS (SELECT 1 FROM dbo.Payments WHERE BookingId=@booking AND PaymentType='REFUND'
        AND PaymentStatus='SUCCESS' AND Amount=180000)
    OR EXISTS (SELECT * FROM #originalCharge EXCEPT SELECT * FROM dbo.Payments)
    OR EXISTS (SELECT * FROM #originalTickets EXCEPT SELECT TicketId,SeatId,Price FROM dbo.Tickets WHERE BookingId=@booking)
    THROW 53004,'B12 refund/history mismatch.',1;
PRINT 'PASS B12 whole-booking refund and historical prices';
EXEC #ExpectError 'repeat cancellation',51015,@one,@cancel=@booking;

EXEC dbo.CreateBooking @staff,@two,1,@show,@single,'SUCCESS';
IF NOT EXISTS (SELECT 1 FROM dbo.Bookings b JOIN dbo.Tickets t ON t.BookingId=b.BookingId
    JOIN dbo.Payments p ON p.BookingId=b.BookingId WHERE b.ShowtimeId=@show AND b.StaffId=@staff
    AND b.CustomerId=@two AND b.Status='CONFIRMED' AND t.Status='CONFIRMED' AND t.SeatId=@s
    AND t.Price=110000 AND p.PaymentType='PAYMENT' AND p.Amount=t.Price)
    OR (SELECT COUNT(*) FROM dbo.Tickets WHERE ShowtimeId=@show AND SeatId=@s)<>2
    THROW 53005,'B10/B17 resale mismatch.',1;
PRINT 'PASS B10/B17 counter sale, seller attribution and resale';

DECLARE @near int,@nearSeat int;
EXEC #NewBookingFixture 15,@near OUTPUT,@nearSeat OUTPUT,@unused OUTPUT;
SET @single=CONCAT('[',@nearSeat,']');
EXEC dbo.CreateBooking @one,@one,0,@near,@single,'SUCCESS';
SET @booking=(SELECT BookingId FROM dbo.Bookings WHERE ShowtimeId=@near AND CustomerId=@one AND StaffId IS NULL AND Status='CONFIRMED');
IF @booking IS NULL OR (SELECT COUNT(*) FROM dbo.Tickets WHERE BookingId=@booking)<>1
    OR NOT EXISTS (SELECT 1 FROM dbo.Tickets WHERE BookingId=@booking AND SeatId=@nearSeat AND Price=70000 AND Status='CONFIRMED')
    OR (SELECT COUNT(*) FROM dbo.Payments WHERE BookingId=@booking)<>1
    OR NOT EXISTS (SELECT 1 FROM dbo.Payments WHERE BookingId=@booking AND PaymentType='PAYMENT' AND Amount=70000)
    THROW 53006,'B01 single-seat sale mismatch.',1;
PRINT 'PASS B01 online standard seat';
EXEC #ExpectError 'B14 late cancellation',51016,@one,@cancel=@booking;
DECLARE @clock datetime2(3)='2030-01-01T11:30:00.000', @edge datetime2(3)='2030-01-01T12:00:00.000';
IF NOT (@edge >= DATEADD(minute,30,@clock)) OR DATEADD(millisecond,-1,@edge)>=DATEADD(minute,30,@clock)
    THROW 53007,'B13 exact cutoff predicate failed.',1;
PRINT 'PASS B13 fixed datetime2(3) predicate only';

EXEC #NewBookingFixture 4320,@other OUTPUT,@foreign OUTPUT,@unused OUTPUT;
EXEC dbo.CancelShowtime @staff,@other;
SET @away=CONCAT('[',@foreign,']');
EXEC #ExpectError 'B08 cancelled show',51010,@one,@one,0,@other,@away;

-- Fixture corruption in the private test database exercises an unexpected write failure
-- after the cancellation updates. Preserve the original SQL error and every pre-call row.
EXEC #NewBookingFixture 4320,@other OUTPUT,@foreign OUTPUT,@unused OUTPUT;
SET @away=CONCAT('[',@foreign,']');
EXEC dbo.CreateBooking @one,@one,0,@other,@away,'SUCCESS';
SET @booking=(SELECT BookingId FROM dbo.Bookings WHERE ShowtimeId=@other);
INSERT dbo.Payments (BookingId,PaymentType,PaymentStatus,Amount)
SELECT BookingId,'REFUND',PaymentStatus,Amount FROM dbo.Payments WHERE BookingId=@booking;
EXEC #ExpectError 'refund uniqueness rollback',2627,@one,@cancel=@booking;
DELETE dbo.Payments WHERE BookingId=@booking AND PaymentType='REFUND';
EXEC dbo.CancelBookingAndRefund @one,@booking;
IF @@TRANCOUNT <> 0 THROW 53008,'Open transaction at end of suite.',1;
GO
