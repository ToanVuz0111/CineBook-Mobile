/*
 * CineBook - 03 Seed Demo Showtimes (Transactional via dbo.CreateShowtime)
 * Seeds 18 future showtimes across ROOM-01, ROOM-02, ROOM-03 over the next 2 days
 * relative to current server UTC date, automatically generating ShowtimeSeats
 * through dbo.CreateShowtime so all business rules and cleaning gaps are respected.
 *
 * Prerequisites:
 *   - database/seed/01_seed_auth.sql
 *   - database/seed/02_seed_cinema_catalog.sql
 *   - database/procedures/01_showtime_procedures.sql
 *   - database/triggers/01_showtime_triggers.sql
 */

SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET NOCOUNT ON;
GO

IF DB_NAME() IN (N'master', N'tempdb', N'model', N'msdb')
BEGIN
    THROW 50000, 'Select a CineBook database (e.g. CineBook or CineBook_Test) before running this script.', 1;
END;
GO

IF EXISTS (SELECT 1 FROM dbo.Showtimes)
BEGIN
    PRINT N'dbo.Showtimes already contains rows; skipping demo showtime seed.';
    RETURN;
END;

DECLARE @AdminId int = (
    SELECT u.UserId
    FROM dbo.Users u
    JOIN dbo.UserRoles ur ON ur.UserId = u.UserId
    JOIN dbo.Roles r ON r.RoleId = ur.RoleId
    WHERE u.Username = N'admin'
      AND u.IsActive = 1
      AND r.RoleCode = 'ADMIN'
);

IF @AdminId IS NULL
BEGIN
    THROW 50000, 'Seeded active admin account not found. Run database/seed/01_seed_auth.sql first.', 1;
END;

/* Base anchor: tomorrow 02:00:00.000 UTC (09:00 Asia/Ho_Chi_Minh) */
DECLARE @BaseUtc datetime2(3) = DATEADD(hour, 2, CAST(DATEADD(day, 1, CAST(SYSUTCDATETIME() AS date)) AS datetime2(3)));

DECLARE @Schedule TABLE (
    Seq           int           IDENTITY(1,1) PRIMARY KEY,
    MovieTitle    nvarchar(200) NOT NULL,
    RoomCode      nvarchar(32)  NOT NULL,
    OffsetHours   int           NOT NULL,
    StandardPrice bigint        NOT NULL,
    VipPrice      bigint        NOT NULL
);

/* 18 future showtimes: 3 rooms x 3 slots/day x 2 days (4-hour spacing, all movies <= 169 min -> >= 71 min gap) */
INSERT INTO @Schedule (MovieTitle, RoomCode, OffsetHours, StandardPrice, VipPrice)
VALUES
    /* Day +1: ROOM-01 */
    (N'Interstellar',                        N'ROOM-01',  0,  75000, 110000),
    (N'Dune: Part Two',                      N'ROOM-01',  4,  80000, 115000),
    (N'The Dark Knight',                     N'ROOM-01',  8,  75000, 110000),
    /* Day +1: ROOM-02 */
    (N'Inception',                           N'ROOM-02',  0,  75000, 105000),
    (N'Spider-Man: Across the Spider-Verse', N'ROOM-02',  4,  70000, 100000),
    (N'Parasite',                            N'ROOM-02',  8,  75000, 105000),
    /* Day +1: ROOM-03 */
    (N'Spirited Away',                       N'ROOM-03',  0,  65000,  95000),
    (N'Inside Out 2',                        N'ROOM-03',  4,  65000,  95000),
    (N'The Grand Budapest Hotel',            N'ROOM-03',  8,  70000, 100000),

    /* Day +2: ROOM-01 */
    (N'Dune: Part Two',                      N'ROOM-01', 24,  80000, 115000),
    (N'Interstellar',                        N'ROOM-01', 28,  75000, 110000),
    (N'Inception',                           N'ROOM-01', 32,  75000, 110000),
    /* Day +2: ROOM-02 */
    (N'The Dark Knight',                     N'ROOM-02', 24,  75000, 105000),
    (N'Parasite',                            N'ROOM-02', 28,  75000, 105000),
    (N'Spider-Man: Across the Spider-Verse', N'ROOM-02', 32,  70000, 100000),
    /* Day +2: ROOM-03 */
    (N'Inside Out 2',                        N'ROOM-03', 24,  65000,  95000),
    (N'The Grand Budapest Hotel',            N'ROOM-03', 28,  70000, 100000),
    (N'Spirited Away',                       N'ROOM-03', 32,  65000,  95000);

DECLARE @Seq int = 1;
DECLARE @MaxSeq int = (SELECT MAX(Seq) FROM @Schedule);
DECLARE @MovieId int, @RoomId int, @StartUtc datetime2(3), @StdPrice bigint, @VipPrice bigint;

DECLARE @Created TABLE (
    ShowtimeId    int,
    MovieId       int,
    RoomId        int,
    StartUtc      datetime2(3),
    EndUtc        datetime2(3),
    StandardPrice bigint,
    VipPrice      bigint,
    Status        varchar(10)
);

WHILE @Seq <= @MaxSeq
BEGIN
    SELECT
        @MovieId  = m.MovieId,
        @RoomId   = r.RoomId,
        @StartUtc = DATEADD(hour, sc.OffsetHours, @BaseUtc),
        @StdPrice = sc.StandardPrice,
        @VipPrice = sc.VipPrice
    FROM @Schedule sc
    JOIN dbo.Movies m ON m.Title = sc.MovieTitle
    JOIN dbo.Rooms  r ON r.RoomCode = sc.RoomCode
    WHERE sc.Seq = @Seq;

    INSERT INTO @Created
    EXEC dbo.CreateShowtime
        @ActorId       = @AdminId,
        @MovieId       = @MovieId,
        @RoomId        = @RoomId,
        @StartUtc      = @StartUtc,
        @StandardPrice = @StdPrice,
        @VipPrice      = @VipPrice;

    SET @Seq += 1;
END;

SELECT COUNT(*) AS SeededShowtimes FROM @Created;
GO
