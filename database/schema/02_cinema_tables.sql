/*
 * CineBook - 02 Cinema Management Tables
 * Tables: dbo.Movies, dbo.Genres, dbo.MovieGenres, dbo.Rooms,
 *         dbo.SeatTypes, dbo.Seats, dbo.Showtimes, dbo.ShowtimeSeats
 * Reference: docs/database-design.md, docs/data-dictionary.md
 *
 * Prerequisite: 01_auth_tables.sql
 */

SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
GO

IF DB_NAME() IN (N'master', N'tempdb', N'model', N'msdb')
BEGIN
    THROW 50000, 'Select a CineBook database (e.g. CineBook or CineBook_Test) before running this script.', 1;
END;
GO

IF OBJECT_ID(N'dbo.Movies', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.Movies (
        MovieId         int           IDENTITY(1,1) NOT NULL,
        Title           nvarchar(200) NOT NULL,
        DurationMinutes int           NOT NULL,
        ReleaseDate     date          NULL,
        IsActive        bit           NOT NULL CONSTRAINT DF_Movies_IsActive DEFAULT (1),

        CONSTRAINT PK_Movies PRIMARY KEY CLUSTERED (MovieId),
        CONSTRAINT CK_Movies_Title_NonBlank CHECK (LEN(LTRIM(RTRIM(Title))) > 0),
        CONSTRAINT CK_Movies_DurationMinutes CHECK (DurationMinutes > 0)
    );
END;
GO

IF OBJECT_ID(N'dbo.Genres', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.Genres (
        GenreId   int          IDENTITY(1,1) NOT NULL,
        GenreName nvarchar(80) NOT NULL,

        CONSTRAINT PK_Genres PRIMARY KEY CLUSTERED (GenreId),
        CONSTRAINT UQ_Genres_GenreName UNIQUE (GenreName),
        CONSTRAINT CK_Genres_GenreName_NonBlank CHECK (LEN(LTRIM(RTRIM(GenreName))) > 0)
    );
END;
GO

IF OBJECT_ID(N'dbo.MovieGenres', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.MovieGenres (
        MovieId int NOT NULL,
        GenreId int NOT NULL,

        CONSTRAINT PK_MovieGenres PRIMARY KEY CLUSTERED (MovieId, GenreId),
        CONSTRAINT FK_MovieGenres_Movies
            FOREIGN KEY (MovieId) REFERENCES dbo.Movies (MovieId)
            ON DELETE NO ACTION ON UPDATE NO ACTION,
        CONSTRAINT FK_MovieGenres_Genres
            FOREIGN KEY (GenreId) REFERENCES dbo.Genres (GenreId)
            ON DELETE NO ACTION ON UPDATE NO ACTION
    );
END;
GO

IF OBJECT_ID(N'dbo.Rooms', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.Rooms (
        RoomId   int          IDENTITY(1,1) NOT NULL,
        RoomCode nvarchar(32) NOT NULL,
        IsActive bit          NOT NULL CONSTRAINT DF_Rooms_IsActive DEFAULT (1),

        CONSTRAINT PK_Rooms PRIMARY KEY CLUSTERED (RoomId),
        CONSTRAINT UQ_Rooms_RoomCode UNIQUE (RoomCode),
        CONSTRAINT CK_Rooms_RoomCode_NonBlank CHECK (LEN(LTRIM(RTRIM(RoomCode))) > 0)
    );
END;
GO

IF OBJECT_ID(N'dbo.SeatTypes', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.SeatTypes (
        SeatTypeId int        IDENTITY(1,1) NOT NULL,
        TypeCode   varchar(8) COLLATE Latin1_General_100_BIN2 NOT NULL,

        CONSTRAINT PK_SeatTypes PRIMARY KEY CLUSTERED (SeatTypeId),
        CONSTRAINT UQ_SeatTypes_TypeCode UNIQUE (TypeCode),
        CONSTRAINT CK_SeatTypes_TypeCode CHECK (TypeCode IN ('STANDARD', 'VIP'))
    );
END;
GO

IF OBJECT_ID(N'dbo.Seats', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.Seats (
        SeatId     int          IDENTITY(1,1) NOT NULL,
        RoomId     int          NOT NULL,
        SeatCode   nvarchar(16) NOT NULL,
        SeatTypeId int          NOT NULL,
        IsActive   bit          NOT NULL CONSTRAINT DF_Seats_IsActive DEFAULT (1),

        CONSTRAINT PK_Seats PRIMARY KEY CLUSTERED (SeatId),
        CONSTRAINT UQ_Seats_RoomId_SeatCode UNIQUE (RoomId, SeatCode),
        CONSTRAINT UQ_Seats_SeatId_RoomId UNIQUE (SeatId, RoomId),
        CONSTRAINT FK_Seats_Rooms
            FOREIGN KEY (RoomId) REFERENCES dbo.Rooms (RoomId)
            ON DELETE NO ACTION ON UPDATE NO ACTION,
        CONSTRAINT FK_Seats_SeatTypes
            FOREIGN KEY (SeatTypeId) REFERENCES dbo.SeatTypes (SeatTypeId)
            ON DELETE NO ACTION ON UPDATE NO ACTION,
        CONSTRAINT CK_Seats_SeatCode_NonBlank CHECK (LEN(LTRIM(RTRIM(SeatCode))) > 0)
    );
END;
GO

IF OBJECT_ID(N'dbo.Showtimes', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.Showtimes (
        ShowtimeId    int          IDENTITY(1,1) NOT NULL,
        MovieId       int          NOT NULL,
        RoomId        int          NOT NULL,
        StartUtc      datetime2(3) NOT NULL,
        EndUtc        datetime2(3) NOT NULL,
        StandardPrice bigint       NOT NULL,
        VipPrice      bigint       NOT NULL,
        Status        varchar(10)  COLLATE Latin1_General_100_BIN2 NOT NULL
                      CONSTRAINT DF_Showtimes_Status DEFAULT ('SCHEDULED'),

        CONSTRAINT PK_Showtimes PRIMARY KEY CLUSTERED (ShowtimeId),
        CONSTRAINT UQ_Showtimes_ShowtimeId_RoomId UNIQUE (ShowtimeId, RoomId),
        CONSTRAINT FK_Showtimes_Movies
            FOREIGN KEY (MovieId) REFERENCES dbo.Movies (MovieId)
            ON DELETE NO ACTION ON UPDATE NO ACTION,
        CONSTRAINT FK_Showtimes_Rooms
            FOREIGN KEY (RoomId) REFERENCES dbo.Rooms (RoomId)
            ON DELETE NO ACTION ON UPDATE NO ACTION,
        CONSTRAINT CK_Showtimes_TimeRange CHECK (EndUtc > StartUtc),
        CONSTRAINT CK_Showtimes_StandardPrice CHECK (StandardPrice > 0),
        CONSTRAINT CK_Showtimes_VipPrice CHECK (VipPrice > 0),
        CONSTRAINT CK_Showtimes_Status CHECK (Status IN ('SCHEDULED', 'CANCELLED'))
    );
END;
GO

IF OBJECT_ID(N'dbo.ShowtimeSeats', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.ShowtimeSeats (
        ShowtimeId int NOT NULL,
        SeatId     int NOT NULL,
        RoomId     int NOT NULL,

        CONSTRAINT PK_ShowtimeSeats PRIMARY KEY CLUSTERED (ShowtimeId, SeatId),
        CONSTRAINT FK_ShowtimeSeats_Showtimes
            FOREIGN KEY (ShowtimeId, RoomId) REFERENCES dbo.Showtimes (ShowtimeId, RoomId)
            ON DELETE NO ACTION ON UPDATE NO ACTION,
        CONSTRAINT FK_ShowtimeSeats_Seats
            FOREIGN KEY (SeatId, RoomId) REFERENCES dbo.Seats (SeatId, RoomId)
            ON DELETE NO ACTION ON UPDATE NO ACTION
    );
END;
GO
