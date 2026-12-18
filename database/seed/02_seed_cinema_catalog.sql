/*
 * CineBook - 02 Seed Cinema Catalog, Rooms, Seat Types, and Seats
 * Seeds:
 *   - 2 SeatTypes: STANDARD, VIP
 *   - 6 Genres: Action, Adventure, Animation, Comedy, Drama, Science Fiction
 *   - 9 active Movies with multi-genre MovieGenres associations
 *   - 3 active Rooms: ROOM-01, ROOM-02, ROOM-03
 *   - 40 active Seats per room (120 total: rows A-B STANDARD, rows C-D VIP)
 *
 * Prerequisite: database/schema/02_cinema_tables.sql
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

BEGIN TRY
    BEGIN TRANSACTION;

    /* 1. SeatTypes (2 fixed MVP types) */
    INSERT INTO dbo.SeatTypes (TypeCode)
    SELECT v.TypeCode
    FROM (VALUES
        ('STANDARD'),
        ('VIP')
    ) AS v(TypeCode)
    WHERE NOT EXISTS (
        SELECT 1 FROM dbo.SeatTypes st WHERE st.TypeCode = v.TypeCode
    );

    /* 2. Genres (6 seeded genres) */
    INSERT INTO dbo.Genres (GenreName)
    SELECT v.GenreName
    FROM (VALUES
        (N'Action'),
        (N'Adventure'),
        (N'Animation'),
        (N'Comedy'),
        (N'Drama'),
        (N'Science Fiction')
    ) AS v(GenreName)
    WHERE NOT EXISTS (
        SELECT 1 FROM dbo.Genres g WHERE g.GenreName = v.GenreName
    );

    /* 3. Movies (9 active movies) */
    INSERT INTO dbo.Movies (Title, DurationMinutes, ReleaseDate, IsActive)
    SELECT v.Title, v.DurationMinutes, v.ReleaseDate, CAST(1 AS bit)
    FROM (VALUES
        (N'Interstellar',                169, CAST('2014-11-07' AS date)),
        (N'Inception',                   148, CAST('2010-07-16' AS date)),
        (N'Dune: Part Two',              166, CAST('2024-03-01' AS date)),
        (N'Spirited Away',               125, CAST('2001-07-20' AS date)),
        (N'The Dark Knight',             152, CAST('2008-07-18' AS date)),
        (N'Inside Out 2',                 96, CAST('2024-06-14' AS date)),
        (N'Parasite',                    132, CAST('2019-05-30' AS date)),
        (N'Spider-Man: Across the Spider-Verse', 140, CAST('2023-06-02' AS date)),
        (N'The Grand Budapest Hotel',    100, CAST('2014-03-28' AS date))
    ) AS v(Title, DurationMinutes, ReleaseDate)
    WHERE NOT EXISTS (
        SELECT 1
        FROM dbo.Movies m
        WHERE m.Title = v.Title
          AND m.ReleaseDate = v.ReleaseDate
    );

    /* 4. MovieGenres (multi-genre mappings) */
    INSERT INTO dbo.MovieGenres (MovieId, GenreId)
    SELECT m.MovieId, g.GenreId
    FROM (VALUES
        (N'Interstellar',                         N'Science Fiction'),
        (N'Interstellar',                         N'Adventure'),
        (N'Interstellar',                         N'Drama'),
        (N'Inception',                            N'Action'),
        (N'Inception',                            N'Science Fiction'),
        (N'Dune: Part Two',                       N'Action'),
        (N'Dune: Part Two',                       N'Adventure'),
        (N'Dune: Part Two',                       N'Science Fiction'),
        (N'Spirited Away',                        N'Animation'),
        (N'Spirited Away',                        N'Adventure'),
        (N'The Dark Knight',                      N'Action'),
        (N'The Dark Knight',                      N'Drama'),
        (N'Inside Out 2',                         N'Animation'),
        (N'Inside Out 2',                         N'Comedy'),
        (N'Parasite',                             N'Drama'),
        (N'Parasite',                             N'Comedy'),
        (N'Spider-Man: Across the Spider-Verse',  N'Animation'),
        (N'Spider-Man: Across the Spider-Verse',  N'Action'),
        (N'Spider-Man: Across the Spider-Verse',  N'Adventure'),
        (N'The Grand Budapest Hotel',             N'Comedy'),
        (N'The Grand Budapest Hotel',             N'Drama')
    ) AS mg(Title, GenreName)
    JOIN dbo.Movies m ON m.Title = mg.Title
    JOIN dbo.Genres g ON g.GenreName = mg.GenreName
    WHERE NOT EXISTS (
        SELECT 1
        FROM dbo.MovieGenres existing
        WHERE existing.MovieId = m.MovieId
          AND existing.GenreId = g.GenreId
    );

    /* 5. Rooms (3 active screening rooms) */
    INSERT INTO dbo.Rooms (RoomCode, IsActive)
    SELECT v.RoomCode, CAST(1 AS bit)
    FROM (VALUES
        (N'ROOM-01'),
        (N'ROOM-02'),
        (N'ROOM-03')
    ) AS v(RoomCode)
    WHERE NOT EXISTS (
        SELECT 1 FROM dbo.Rooms r WHERE r.RoomCode = v.RoomCode
    );

    /* 6. Seats (40 active seats per room: rows A-B STANDARD, rows C-D VIP) */
    DECLARE @StandardTypeId int = (SELECT SeatTypeId FROM dbo.SeatTypes WHERE TypeCode = 'STANDARD');
    DECLARE @VipTypeId      int = (SELECT SeatTypeId FROM dbo.SeatTypes WHERE TypeCode = 'VIP');

    ;WITH RowsCte AS (
        SELECT RowLetter, SeatTypeId
        FROM (VALUES
            (N'A', @StandardTypeId),
            (N'B', @StandardTypeId),
            (N'C', @VipTypeId),
            (N'D', @VipTypeId)
        ) AS r(RowLetter, SeatTypeId)
    ),
    ColsCte AS (
        SELECT ColNum
        FROM (VALUES (1), (2), (3), (4), (5), (6), (7), (8), (9), (10)) AS c(ColNum)
    ),
    SeatTemplate AS (
        SELECT
            rm.RoomId,
            CAST(rw.RowLetter + RIGHT(N'00' + CAST(cl.ColNum AS nvarchar(2)), 2) AS nvarchar(16)) AS SeatCode,
            rw.SeatTypeId
        FROM dbo.Rooms rm
        CROSS JOIN RowsCte rw
        CROSS JOIN ColsCte cl
        WHERE rm.RoomCode IN (N'ROOM-01', N'ROOM-02', N'ROOM-03')
    )
    INSERT INTO dbo.Seats (RoomId, SeatCode, SeatTypeId, IsActive)
    SELECT st.RoomId, st.SeatCode, st.SeatTypeId, CAST(1 AS bit)
    FROM SeatTemplate st
    WHERE NOT EXISTS (
        SELECT 1
        FROM dbo.Seats existing
        WHERE existing.RoomId = st.RoomId
          AND existing.SeatCode = st.SeatCode
    );

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF @@TRANCOUNT > 0
        ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO
