/*
 * CineBook - 00 Create Disposable Test Database (CineBook_Test)
 * Drops and recreates a clean CineBook_Test database for repeatable DDL,
 * seed, constraint, procedure, and concurrency testing without touching CineBook.
 */

USE master;
GO

IF DB_ID(N'CineBook_Test') IS NOT NULL
BEGIN
    ALTER DATABASE CineBook_Test SET SINGLE_USER WITH ROLLBACK IMMEDIATE;
    DROP DATABASE CineBook_Test;
END;
GO

CREATE DATABASE CineBook_Test;
GO

USE CineBook_Test;
GO

SELECT
    DB_NAME() AS DatabaseName,
    compatibility_level AS CompatibilityLevel
FROM sys.databases
WHERE database_id = DB_ID();
GO
