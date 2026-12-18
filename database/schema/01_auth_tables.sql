/*
 * CineBook - 01 Authentication Tables (Priority TV1 handoff)
 * Tables: dbo.Users, dbo.Roles, dbo.UserRoles
 * Reference: docs/database-design.md, docs/data-dictionary.md
 *
 * Run against the target CineBook database (e.g. CineBook or CineBook_Test).
 */

SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
GO

IF DB_NAME() IN (N'master', N'tempdb', N'model', N'msdb')
BEGIN
    THROW 50000, 'Select a CineBook database (e.g. CineBook or CineBook_Test) before running this script.', 1;
END;
GO

DECLARE @CompatLevel tinyint;
SELECT @CompatLevel = compatibility_level
FROM sys.databases
WHERE database_id = DB_ID();

IF @CompatLevel < 130
BEGIN
    THROW 50000, 'Database compatibility level must be 130 or higher to support OPENJSON.', 1;
END;
GO

IF OBJECT_ID(N'dbo.Users', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.Users (
        UserId       int           IDENTITY(1,1) NOT NULL,
        Username     nvarchar(64)  COLLATE Latin1_General_100_CI_AS NOT NULL,
        PasswordHash varchar(100)  NOT NULL,
        FullName     nvarchar(120) NOT NULL,
        Email        nvarchar(254) NULL,
        IsActive     bit           NOT NULL CONSTRAINT DF_Users_IsActive DEFAULT (1),

        CONSTRAINT PK_Users PRIMARY KEY CLUSTERED (UserId),
        CONSTRAINT UQ_Users_Username UNIQUE (Username),
        CONSTRAINT CK_Users_Username_NonBlank CHECK (LEN(LTRIM(RTRIM(Username))) > 0),
        CONSTRAINT CK_Users_PasswordHash_NonBlank CHECK (LEN(LTRIM(RTRIM(PasswordHash))) > 0),
        CONSTRAINT CK_Users_FullName_NonBlank CHECK (LEN(LTRIM(RTRIM(FullName))) > 0)
    );
END;
GO

IF OBJECT_ID(N'dbo.Roles', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.Roles (
        RoleId   int        IDENTITY(1,1) NOT NULL,
        RoleCode varchar(8) COLLATE Latin1_General_100_BIN2 NOT NULL,

        CONSTRAINT PK_Roles PRIMARY KEY CLUSTERED (RoleId),
        CONSTRAINT UQ_Roles_RoleCode UNIQUE (RoleCode),
        CONSTRAINT CK_Roles_RoleCode CHECK (RoleCode IN ('ADMIN', 'STAFF', 'CUSTOMER'))
    );
END;
GO

IF OBJECT_ID(N'dbo.UserRoles', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.UserRoles (
        UserId int NOT NULL,
        RoleId int NOT NULL,

        CONSTRAINT PK_UserRoles PRIMARY KEY CLUSTERED (UserId, RoleId),
        CONSTRAINT FK_UserRoles_Users
            FOREIGN KEY (UserId) REFERENCES dbo.Users (UserId)
            ON DELETE NO ACTION ON UPDATE NO ACTION,
        CONSTRAINT FK_UserRoles_Roles
            FOREIGN KEY (RoleId) REFERENCES dbo.Roles (RoleId)
            ON DELETE NO ACTION ON UPDATE NO ACTION
    );
END;
GO
