:on error exit
-- Load action.sql in this connection before running.
SET NOCOUNT ON;
SET XACT_ABORT ON;
IF DB_NAME()<>N'CineBook_Test' AND DB_NAME() NOT LIKE N'CineBook[_]Test[_]TV3[_]%'
    THROW 53100,'Select the disposable test database.',1;
DECLARE @startup datetime2=DATEADD(second,30,SYSUTCDATETIME());
WHILE OBJECT_ID('tempdb..##CineBookTV3Race') IS NULL
BEGIN
    IF SYSUTCDATETIME()>@startup THROW 53100,'Start Session A first.',1;
    WAITFOR DELAY '00:00:00.100';
END;
GO
DECLARE @step int=1,@case varchar(20),@show int,@seat int,@booking int,
        @gate nvarchar(255),@resource nvarchar(255),@limit datetime2,@rc int,@count bigint;
WHILE @step<=8
BEGIN
    SET @limit=DATEADD(second,30,SYSUTCDATETIME());
    WHILE NOT EXISTS (SELECT 1 FROM ##CineBookTV3Race WHERE Step=@step AND DbId=DB_ID())
    BEGIN
        IF SYSUTCDATETIME()>@limit THROW 53101,'Session A did not publish fixture for this database.',1;
        WAITFOR DELAY '00:00:00.050';
    END;
    SELECT @show=ShowtimeId,@case=Scenario,@seat=SeatId,@booking=BookingId
    FROM ##CineBookTV3Race WHERE Step=@step AND DbId=DB_ID();
    SET @gate=CONCAT('TV3-test-ready:',@show);
    SET @resource=CONCAT('Showtime:',@show);

    -- Hold A inside the production procedure after its Showtime lock, at its first ticket access.
    -- The session-owned *test* lock signals readiness without publishing uncommitted fixture rows.
    BEGIN TRY
        BEGIN TRANSACTION;
        SELECT @count=COUNT_BIG(*) FROM dbo.Tickets WITH (TABLOCKX,HOLDLOCK);
        EXEC @rc=sys.sp_getapplock @Resource=@gate,@LockMode='Exclusive',@LockOwner='Session',
            @LockTimeout=0,@DbPrincipal='public';
        IF @rc<0 THROW 53101,'Cannot signal test gate.',1;
        WHILE APPLOCK_TEST('public',@resource,'Exclusive','Session')=1
        BEGIN
            IF SYSUTCDATETIME()>@limit THROW 53101,'First command did not take the Showtime lock.',1;
            WAITFOR DELAY '00:00:00.050';
        END;
        COMMIT TRANSACTION;
        EXEC #RaceAction @case,0,@show,@seat,@booking;
        EXEC sys.sp_releaseapplock @Resource=@gate,@LockOwner='Session',@DbPrincipal='public';
        UPDATE ##CineBookTV3Race SET Done=1 WHERE Step=@step;
    END TRY
    BEGIN CATCH
        IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
        IF APPLOCK_MODE('public',@gate,'Session')<>'NoLock'
            EXEC sys.sp_releaseapplock @Resource=@gate,@LockOwner='Session',@DbPrincipal='public';
        THROW;
    END CATCH;
    SET @step+=1;
END;
GO
