USE master;
GO

IF DB_ID(N'CineBook') IS NULL
BEGIN
    CREATE DATABASE CineBook;
END;
GO

USE CineBook;
GO

SELECT DB_NAME() AS DatabaseName;