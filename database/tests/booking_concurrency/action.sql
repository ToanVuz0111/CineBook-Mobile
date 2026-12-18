-- Same dispatcher in both connections. The first command must commit in every scenario.
CREATE PROCEDURE #RaceAction @scenario varchar(20), @first bit, @show int, @seat int, @booking int
AS
BEGIN
    SET NOCOUNT ON;
    DECLARE @action varchar(10) = 'sale', @expected int=0, @actual int=0;
    IF @scenario='B16' SET @action='refund';
    IF @scenario='counter-counter' OR (@scenario='online-counter' AND @first=0)
        SET @action='counter';
    IF (@scenario='B18-update' AND @first=1) OR (@scenario='B18-sale' AND @first=0)
        SET @action='update';
    IF (@scenario='B19-cancel' AND @first=1) OR (@scenario='B19-sale' AND @first=0)
        SET @action='cancel';
    IF @first=0 SET @expected=CASE @scenario WHEN 'B03' THEN 51012 WHEN 'B16' THEN 51015
        WHEN 'counter-counter' THEN 51012 WHEN 'online-counter' THEN 51012
        WHEN 'B18-sale' THEN 51006 WHEN 'B19-sale' THEN 51006 WHEN 'B19-cancel' THEN 51010 ELSE 0 END;

    DECLARE @customer int=(SELECT UserId FROM dbo.Users WHERE Username=
        CASE WHEN @scenario='B03' AND @first=0 THEN N'customer02' ELSE N'customer01' END),
        @staff int=(SELECT UserId FROM dbo.Users WHERE Username=N'staff01'),
        @json nvarchar(32)=CONCAT('[',@seat,']');
    BEGIN TRY
        IF @action='sale' EXEC dbo.CreateBooking @customer,@customer,0,@show,@json,'SUCCESS';
        IF @action='counter' EXEC dbo.CreateBooking @staff,@customer,1,@show,@json,'SUCCESS';
        IF @action='refund' EXEC dbo.CancelBookingAndRefund @customer,@booking;
        IF @action='cancel' EXEC dbo.CancelShowtime @staff,@show;
        IF @action='update'
        BEGIN
            DECLARE @movie int,@room int,@start datetime2(3);
            SELECT @movie=MovieId,@room=RoomId,@start=StartUtc FROM dbo.Showtimes WHERE ShowtimeId=@show;
            EXEC dbo.UpdateShowtime @staff,@show,@movie,@room,@start,99000,119000;
        END;
    END TRY
    BEGIN CATCH
        SET @actual=ERROR_NUMBER();
        IF @actual<>@expected THROW;
    END CATCH;
    IF @actual<>@expected OR @@TRANCOUNT<>0 THROW 53102,'Unexpected race outcome or open transaction.',1;
    PRINT CONCAT(@scenario,' first=',@first,' ',@action,' expected=',@expected,' actual=',@actual);
END;
GO
