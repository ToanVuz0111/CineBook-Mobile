/*
 * CineBook - 01 Showtime Scheduling Stored Procedures
 * Procedures:
 *   - dbo.CreateShowtime
 *   - dbo.UpdateShowtime
 *   - dbo.CancelShowtime
 *
 * Reference: docs/database-design.md (Sections 7-8), docs/api-contract.md (Section 7.2)
 *
 * Locking Protocol:
 *   - Exclusive transaction-owned sys.sp_getapplock with @DbPrincipal = 'public'
 *   - Acquire Room:<RoomId> in ascending numeric order (both rooms for room move)
 *   - Then acquire Showtime:<ShowtimeId> for existing screenings
 *   - Booking/cancellation procedures acquire only Showtime:<ShowtimeId>, preventing deadlocks
 *
 * Error Codes:
 *   51001 ACCESS_DENIED (403)
 *   51002 VALIDATION_ERROR (400)
 *   51003 INVALID_MOVIE (400)
 *   51004 INVALID_ROOM (400)
 *   51005 INVALID_PRICE (400)
 *   51006 SHOWTIME_CONFLICT (409)
 *   51007 SHOWTIME_NOT_FOUND (404)
 */

SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
GO

IF DB_NAME() IN (N'master', N'tempdb', N'model', N'msdb')
BEGIN
    THROW 50000, 'Select a CineBook database (e.g. CineBook or CineBook_Test) before running this script.', 1;
END;
GO

/* ============================================================================
 * 1. dbo.CreateShowtime
 * ============================================================================ */
CREATE OR ALTER PROCEDURE dbo.CreateShowtime
    @ActorId       int,
    @MovieId       int,
    @RoomId        int,
    @StartUtc      datetime2(3),
    @StandardPrice bigint,
    @VipPrice      bigint
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    SET TRANSACTION ISOLATION LEVEL READ COMMITTED;

    IF @ActorId IS NULL OR @ActorId <= 0
        THROW 51001, 'ACCESS_DENIED: Active ADMIN or STAFF actor is required.', 1;

    IF @MovieId IS NULL OR @RoomId IS NULL OR @StartUtc IS NULL
        OR @StandardPrice IS NULL OR @VipPrice IS NULL
        THROW 51002, 'VALIDATION_ERROR: Required scheduling input is missing.', 1;

    IF @StandardPrice <= 0 OR @VipPrice <= 0
        THROW 51005, 'INVALID_PRICE: StandardPrice and VipPrice must be greater than zero.', 1;

    DECLARE @LockResource    nvarchar(255) = N'Room:' + CAST(@RoomId AS nvarchar(20));
    DECLARE @LockResult      int;
    DECLARE @DurationMinutes int;
    DECLARE @NowUtc          datetime2(3);
    DECLARE @EndUtc          datetime2(3);
    DECLARE @ShowtimeId      int;

    BEGIN TRY
        BEGIN TRANSACTION;

        EXEC @LockResult = sys.sp_getapplock
            @Resource    = @LockResource,
            @LockMode    = 'Exclusive',
            @LockOwner   = 'Transaction',
            @LockTimeout = 10000,
            @DbPrincipal = 'public';

        IF @LockResult < 0
            THROW 51099, 'Failed to acquire room scheduling lock.', 1;

        /* Verify active actor with ADMIN or STAFF role */
        IF NOT EXISTS (
            SELECT 1
            FROM dbo.Users u WITH (HOLDLOCK)
            JOIN dbo.UserRoles ur WITH (HOLDLOCK) ON ur.UserId = u.UserId
            JOIN dbo.Roles r WITH (HOLDLOCK) ON r.RoleId = ur.RoleId
            WHERE u.UserId = @ActorId
              AND u.IsActive = 1
              AND r.RoleCode IN ('ADMIN', 'STAFF')
        )
            THROW 51001, 'ACCESS_DENIED: Actor is inactive or lacks ADMIN/STAFF role.', 1;

        /* Verify active movie and read runtime under HOLDLOCK */
        SELECT @DurationMinutes = m.DurationMinutes
        FROM dbo.Movies m WITH (HOLDLOCK)
        WHERE m.MovieId = @MovieId
          AND m.IsActive = 1;

        IF @DurationMinutes IS NULL
            THROW 51003, 'INVALID_MOVIE: Movie does not exist or is inactive.', 1;

        /* Verify active room under HOLDLOCK */
        IF NOT EXISTS (
            SELECT 1
            FROM dbo.Rooms r WITH (HOLDLOCK)
            WHERE r.RoomId = @RoomId
              AND r.IsActive = 1
        )
            THROW 51004, 'INVALID_ROOM: Room does not exist or is inactive.', 1;

        /* Capture server UTC time after acquiring locks */
        SET @NowUtc = SYSUTCDATETIME();

        IF @StartUtc <= @NowUtc
            THROW 51002, 'VALIDATION_ERROR: Showtime start time must be in the future.', 1;

        SET @EndUtc = DATEADD(minute, @DurationMinutes, @StartUtc);

        /* Enforce no-overlap and minimum 15-minute cleaning interval (equality allowed) */
        IF EXISTS (
            SELECT 1
            FROM dbo.Showtimes s
            WHERE s.RoomId = @RoomId
              AND s.Status = 'SCHEDULED'
              AND @StartUtc < DATEADD(minute, 15, s.EndUtc)
              AND s.StartUtc < DATEADD(minute, 15, @EndUtc)
        )
            THROW 51006, 'SHOWTIME_CONFLICT: Room schedule overlaps or violates the 15-minute cleaning interval.', 1;

        INSERT INTO dbo.Showtimes (MovieId, RoomId, StartUtc, EndUtc, StandardPrice, VipPrice, Status)
        VALUES (@MovieId, @RoomId, @StartUtc, @EndUtc, @StandardPrice, @VipPrice, 'SCHEDULED');

        SET @ShowtimeId = CAST(SCOPE_IDENTITY() AS int);

        /* Snapshot active seat layout of the target room */
        INSERT INTO dbo.ShowtimeSeats (ShowtimeId, SeatId, RoomId)
        SELECT @ShowtimeId, s.SeatId, s.RoomId
        FROM dbo.Seats s WITH (HOLDLOCK)
        WHERE s.RoomId = @RoomId
          AND s.IsActive = 1;

        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF @@TRANCOUNT > 0
            ROLLBACK TRANSACTION;
        THROW;
    END CATCH;

    SELECT
        ShowtimeId,
        MovieId,
        RoomId,
        StartUtc,
        EndUtc,
        StandardPrice,
        VipPrice,
        Status
    FROM dbo.Showtimes
    WHERE ShowtimeId = @ShowtimeId;
END;
GO

/* ============================================================================
 * 2. dbo.UpdateShowtime
 * ============================================================================ */
CREATE OR ALTER PROCEDURE dbo.UpdateShowtime
    @ActorId       int,
    @ShowtimeId    int,
    @MovieId       int,
    @RoomId        int,
    @StartUtc      datetime2(3),
    @StandardPrice bigint,
    @VipPrice      bigint
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    SET TRANSACTION ISOLATION LEVEL READ COMMITTED;

    IF @ActorId IS NULL OR @ActorId <= 0
        THROW 51001, 'ACCESS_DENIED: Active ADMIN or STAFF actor is required.', 1;

    IF @ShowtimeId IS NULL OR @MovieId IS NULL OR @RoomId IS NULL
        OR @StartUtc IS NULL OR @StandardPrice IS NULL OR @VipPrice IS NULL
        THROW 51002, 'VALIDATION_ERROR: Required scheduling input is missing.', 1;

    IF @StandardPrice <= 0 OR @VipPrice <= 0
        THROW 51005, 'INVALID_PRICE: StandardPrice and VipPrice must be greater than zero.', 1;

    /* Preliminary actor check so unauthorized callers cannot probe ShowtimeId existence */
    IF NOT EXISTS (
        SELECT 1
        FROM dbo.Users u
        JOIN dbo.UserRoles ur ON ur.UserId = u.UserId
        JOIN dbo.Roles r ON r.RoleId = ur.RoleId
        WHERE u.UserId = @ActorId
          AND u.IsActive = 1
          AND r.RoleCode IN ('ADMIN', 'STAFF')
    )
        THROW 51001, 'ACCESS_DENIED: Actor is inactive or lacks ADMIN/STAFF role.', 1;

    DECLARE @OldRoomId        int;
    DECLARE @FirstRoomId      int;
    DECLARE @SecondRoomId     int;
    DECLARE @FirstRoomLock    nvarchar(255);
    DECLARE @SecondRoomLock   nvarchar(255);
    DECLARE @ShowtimeLock     nvarchar(255) = N'Showtime:' + CAST(@ShowtimeId AS nvarchar(20));
    DECLARE @LockResult       int;
    DECLARE @CurrentRoomId    int;
    DECLARE @CurrentStartUtc  datetime2(3);
    DECLARE @CurrentStatus    varchar(10);
    DECLARE @DurationMinutes  int;
    DECLARE @NowUtc           datetime2(3);
    DECLARE @EndUtc           datetime2(3);
    DECLARE @Attempt          int = 0;
    DECLARE @MaxAttempts      int = 5;
    DECLARE @Done             bit = 0;

    /* Discover current room with an ordinary committed read before locking */
    SELECT @OldRoomId = s.RoomId
    FROM dbo.Showtimes s
    WHERE s.ShowtimeId = @ShowtimeId;

    IF @OldRoomId IS NULL
        THROW 51007, 'SHOWTIME_NOT_FOUND: Showtime does not exist.', 1;

    WHILE @Done = 0
    BEGIN
        SET @Attempt += 1;
        IF @Attempt > @MaxAttempts
            THROW 51099, 'Concurrent room changes prevented acquiring consistent scheduling locks.', 1;

        SET @FirstRoomId  = CASE WHEN @OldRoomId <= @RoomId THEN @OldRoomId ELSE @RoomId END;
        SET @SecondRoomId = CASE WHEN @OldRoomId <= @RoomId THEN @RoomId ELSE @OldRoomId END;
        SET @FirstRoomLock  = N'Room:' + CAST(@FirstRoomId AS nvarchar(20));
        SET @SecondRoomLock = N'Room:' + CAST(@SecondRoomId AS nvarchar(20));

        BEGIN TRY
            BEGIN TRANSACTION;

            /* Acquire room locks in ascending numeric RoomId order, then Showtime lock */
            EXEC @LockResult = sys.sp_getapplock
                @Resource    = @FirstRoomLock,
                @LockMode    = 'Exclusive',
                @LockOwner   = 'Transaction',
                @LockTimeout = 10000,
                @DbPrincipal = 'public';
            IF @LockResult < 0
                THROW 51099, 'Failed to acquire primary room scheduling lock.', 1;

            IF @SecondRoomId <> @FirstRoomId
            BEGIN
                EXEC @LockResult = sys.sp_getapplock
                    @Resource    = @SecondRoomLock,
                    @LockMode    = 'Exclusive',
                    @LockOwner   = 'Transaction',
                    @LockTimeout = 10000,
                    @DbPrincipal = 'public';
                IF @LockResult < 0
                    THROW 51099, 'Failed to acquire secondary room scheduling lock.', 1;
            END;

            EXEC @LockResult = sys.sp_getapplock
                @Resource    = @ShowtimeLock,
                @LockMode    = 'Exclusive',
                @LockOwner   = 'Transaction',
                @LockTimeout = 10000,
                @DbPrincipal = 'public';
            IF @LockResult < 0
                THROW 51099, 'Failed to acquire showtime lock.', 1;

            /* Re-read stored showtime under locks */
            SET @CurrentRoomId = NULL;
            SELECT
                @CurrentRoomId   = s.RoomId,
                @CurrentStartUtc = s.StartUtc,
                @CurrentStatus   = s.Status
            FROM dbo.Showtimes s
            WHERE s.ShowtimeId = @ShowtimeId;

            IF @CurrentRoomId IS NULL
                THROW 51007, 'SHOWTIME_NOT_FOUND: Showtime does not exist.', 1;

            /* If another transaction moved the showtime to a different room while waiting, restart with new pair */
            IF @CurrentRoomId <> @OldRoomId
            BEGIN
                ROLLBACK TRANSACTION;
                SET @OldRoomId = @CurrentRoomId;
                CONTINUE;
            END;

            /* Re-verify active actor with ADMIN or STAFF role under HOLDLOCK */
            IF NOT EXISTS (
                SELECT 1
                FROM dbo.Users u WITH (HOLDLOCK)
                JOIN dbo.UserRoles ur WITH (HOLDLOCK) ON ur.UserId = u.UserId
                JOIN dbo.Roles r WITH (HOLDLOCK) ON r.RoleId = ur.RoleId
                WHERE u.UserId = @ActorId
                  AND u.IsActive = 1
                  AND r.RoleCode IN ('ADMIN', 'STAFF')
            )
                THROW 51001, 'ACCESS_DENIED: Actor is inactive or lacks ADMIN/STAFF role.', 1;

            /* Capture server UTC time after acquiring locks */
            SET @NowUtc = SYSUTCDATETIME();

            /* Enforce BR26 against the stored showtime */
            IF @CurrentStatus <> 'SCHEDULED'
                THROW 51006, 'SHOWTIME_CONFLICT: Only SCHEDULED showtimes can be updated.', 1;

            IF @CurrentStartUtc <= @NowUtc
                THROW 51006, 'SHOWTIME_CONFLICT: Showtime has already started and cannot be updated.', 1;

            IF EXISTS (
                SELECT 1
                FROM dbo.Tickets t
                WHERE t.ShowtimeId = @ShowtimeId
            )
                THROW 51006, 'SHOWTIME_CONFLICT: Showtime has ticket history and cannot be updated.', 1;

            /* Validate target active movie and read runtime under HOLDLOCK */
            SET @DurationMinutes = NULL;
            SELECT @DurationMinutes = m.DurationMinutes
            FROM dbo.Movies m WITH (HOLDLOCK)
            WHERE m.MovieId = @MovieId
              AND m.IsActive = 1;

            IF @DurationMinutes IS NULL
                THROW 51003, 'INVALID_MOVIE: Movie does not exist or is inactive.', 1;

            /* Validate target active room under HOLDLOCK */
            IF NOT EXISTS (
                SELECT 1
                FROM dbo.Rooms r WITH (HOLDLOCK)
                WHERE r.RoomId = @RoomId
                  AND r.IsActive = 1
            )
                THROW 51004, 'INVALID_ROOM: Room does not exist or is inactive.', 1;

            /* Validate proposed future start time */
            IF @StartUtc <= @NowUtc
                THROW 51002, 'VALIDATION_ERROR: Proposed start time must be in the future.', 1;

            SET @EndUtc = DATEADD(minute, @DurationMinutes, @StartUtc);

            /* Enforce no-overlap and minimum 15-minute cleaning interval, excluding this showtime */
            IF EXISTS (
                SELECT 1
                FROM dbo.Showtimes s
                WHERE s.RoomId = @RoomId
                  AND s.ShowtimeId <> @ShowtimeId
                  AND s.Status = 'SCHEDULED'
                  AND @StartUtc < DATEADD(minute, 15, s.EndUtc)
                  AND s.StartUtc < DATEADD(minute, 15, @EndUtc)
            )
                THROW 51006, 'SHOWTIME_CONFLICT: Room schedule overlaps or violates the 15-minute cleaning interval.', 1;

            /* Remove unsold inventory before changing room/fields, then rebuild from active layout */
            DELETE FROM dbo.ShowtimeSeats
            WHERE ShowtimeId = @ShowtimeId;

            UPDATE dbo.Showtimes
            SET MovieId       = @MovieId,
                RoomId        = @RoomId,
                StartUtc      = @StartUtc,
                EndUtc        = @EndUtc,
                StandardPrice = @StandardPrice,
                VipPrice      = @VipPrice
            WHERE ShowtimeId = @ShowtimeId;

            INSERT INTO dbo.ShowtimeSeats (ShowtimeId, SeatId, RoomId)
            SELECT @ShowtimeId, s.SeatId, s.RoomId
            FROM dbo.Seats s WITH (HOLDLOCK)
            WHERE s.RoomId = @RoomId
              AND s.IsActive = 1;

            COMMIT TRANSACTION;
            SET @Done = 1;
        END TRY
        BEGIN CATCH
            IF @@TRANCOUNT > 0
                ROLLBACK TRANSACTION;
            THROW;
        END CATCH;
    END;

    SELECT
        ShowtimeId,
        MovieId,
        RoomId,
        StartUtc,
        EndUtc,
        StandardPrice,
        VipPrice,
        Status
    FROM dbo.Showtimes
    WHERE ShowtimeId = @ShowtimeId;
END;
GO

/* ============================================================================
 * 3. dbo.CancelShowtime
 * ============================================================================ */
CREATE OR ALTER PROCEDURE dbo.CancelShowtime
    @ActorId    int,
    @ShowtimeId int
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    SET TRANSACTION ISOLATION LEVEL READ COMMITTED;

    IF @ActorId IS NULL OR @ActorId <= 0
        THROW 51001, 'ACCESS_DENIED: Active ADMIN or STAFF actor is required.', 1;

    IF @ShowtimeId IS NULL
        THROW 51002, 'VALIDATION_ERROR: ShowtimeId is required.', 1;

    /* Preliminary actor check so unauthorized callers cannot probe ShowtimeId existence */
    IF NOT EXISTS (
        SELECT 1
        FROM dbo.Users u
        JOIN dbo.UserRoles ur ON ur.UserId = u.UserId
        JOIN dbo.Roles r ON r.RoleId = ur.RoleId
        WHERE u.UserId = @ActorId
          AND u.IsActive = 1
          AND r.RoleCode IN ('ADMIN', 'STAFF')
    )
        THROW 51001, 'ACCESS_DENIED: Actor is inactive or lacks ADMIN/STAFF role.', 1;

    DECLARE @RoomId          int;
    DECLARE @RoomLock        nvarchar(255);
    DECLARE @ShowtimeLock    nvarchar(255) = N'Showtime:' + CAST(@ShowtimeId AS nvarchar(20));
    DECLARE @LockResult      int;
    DECLARE @CurrentRoomId   int;
    DECLARE @CurrentStartUtc datetime2(3);
    DECLARE @CurrentStatus   varchar(10);
    DECLARE @NowUtc          datetime2(3);
    DECLARE @Attempt         int = 0;
    DECLARE @MaxAttempts     int = 5;
    DECLARE @Done            bit = 0;

    SELECT @RoomId = s.RoomId
    FROM dbo.Showtimes s
    WHERE s.ShowtimeId = @ShowtimeId;

    IF @RoomId IS NULL
        THROW 51007, 'SHOWTIME_NOT_FOUND: Showtime does not exist.', 1;

    WHILE @Done = 0
    BEGIN
        SET @Attempt += 1;
        IF @Attempt > @MaxAttempts
            THROW 51099, 'Concurrent room changes prevented acquiring consistent scheduling locks.', 1;

        SET @RoomLock = N'Room:' + CAST(@RoomId AS nvarchar(20));

        BEGIN TRY
            BEGIN TRANSACTION;

            EXEC @LockResult = sys.sp_getapplock
                @Resource    = @RoomLock,
                @LockMode    = 'Exclusive',
                @LockOwner   = 'Transaction',
                @LockTimeout = 10000,
                @DbPrincipal = 'public';
            IF @LockResult < 0
                THROW 51099, 'Failed to acquire room scheduling lock.', 1;

            EXEC @LockResult = sys.sp_getapplock
                @Resource    = @ShowtimeLock,
                @LockMode    = 'Exclusive',
                @LockOwner   = 'Transaction',
                @LockTimeout = 10000,
                @DbPrincipal = 'public';
            IF @LockResult < 0
                THROW 51099, 'Failed to acquire showtime lock.', 1;

            SET @CurrentRoomId = NULL;
            SELECT
                @CurrentRoomId   = s.RoomId,
                @CurrentStartUtc = s.StartUtc,
                @CurrentStatus   = s.Status
            FROM dbo.Showtimes s
            WHERE s.ShowtimeId = @ShowtimeId;

            IF @CurrentRoomId IS NULL
                THROW 51007, 'SHOWTIME_NOT_FOUND: Showtime does not exist.', 1;

            IF @CurrentRoomId <> @RoomId
            BEGIN
                ROLLBACK TRANSACTION;
                SET @RoomId = @CurrentRoomId;
                CONTINUE;
            END;

            /* Re-verify active actor with ADMIN or STAFF role under HOLDLOCK */
            IF NOT EXISTS (
                SELECT 1
                FROM dbo.Users u WITH (HOLDLOCK)
                JOIN dbo.UserRoles ur WITH (HOLDLOCK) ON ur.UserId = u.UserId
                JOIN dbo.Roles r WITH (HOLDLOCK) ON r.RoleId = ur.RoleId
                WHERE u.UserId = @ActorId
                  AND u.IsActive = 1
                  AND r.RoleCode IN ('ADMIN', 'STAFF')
            )
                THROW 51001, 'ACCESS_DENIED: Actor is inactive or lacks ADMIN/STAFF role.', 1;

            SET @NowUtc = SYSUTCDATETIME();

            /* Enforce BR27 against the stored showtime */
            IF @CurrentStatus <> 'SCHEDULED'
                THROW 51006, 'SHOWTIME_CONFLICT: Only SCHEDULED showtimes can be cancelled.', 1;

            IF @CurrentStartUtc <= @NowUtc
                THROW 51006, 'SHOWTIME_CONFLICT: Showtime has already started and cannot be cancelled.', 1;

            IF EXISTS (
                SELECT 1
                FROM dbo.Tickets t
                WHERE t.ShowtimeId = @ShowtimeId
            )
                THROW 51006, 'SHOWTIME_CONFLICT: Showtime has ticket history and cannot be cancelled.', 1;

            /* Cancel by updating Status only */
            UPDATE dbo.Showtimes
            SET Status = 'CANCELLED'
            WHERE ShowtimeId = @ShowtimeId;

            COMMIT TRANSACTION;
            SET @Done = 1;
        END TRY
        BEGIN CATCH
            IF @@TRANCOUNT > 0
                ROLLBACK TRANSACTION;
            THROW;
        END CATCH;
    END;

    SELECT
        ShowtimeId,
        Status
    FROM dbo.Showtimes
    WHERE ShowtimeId = @ShowtimeId;
END;
GO
