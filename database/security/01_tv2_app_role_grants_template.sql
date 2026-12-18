/*
 * CineBook - Least-Privilege Application Role Grants Template (TV1 + TV2 Day 2 Objects)
 *
 * Purpose:
 *   Demonstrates minimum object-level permissions required by the Spring Boot runtime
 *   account (e.g. database user [cinebook_app]) for Authentication and Cinema Management
 *   objects delivered in Day 2, WITHOUT granting db_owner or direct write access to
 *   procedure-protected tables (Showtimes, ShowtimeSeats, Bookings, Tickets, Payments).
 *
 * Security Notes:
 *   - Do NOT commit real SQL Server login passwords to source control.
 *   - Create the SQL Login and map the Database User [cinebook_app] locally in SSMS/sqlcmd
 *     before running this grant script.
 *   - TV1 owns final security hardening and will extend this role as TV3/TV4 procedures
 *     and reporting views are delivered.
 */

SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
GO

IF DB_NAME() IN (N'master', N'tempdb', N'model', N'msdb')
BEGIN
    THROW 50000, 'Select a CineBook database (e.g. CineBook or CineBook_Test) before running this script.', 1;
END;
GO

IF DATABASE_PRINCIPAL_ID(N'cinebook_app_role') IS NULL
BEGIN
    CREATE ROLE cinebook_app_role;
END;
GO

/* Authentication (TV1): read/insert Users & UserRoles, read Roles */
GRANT SELECT, INSERT ON dbo.Users     TO cinebook_app_role;
GRANT SELECT         ON dbo.Roles     TO cinebook_app_role;
GRANT SELECT, INSERT ON dbo.UserRoles TO cinebook_app_role;

/* Cinema catalog & layout (TV2): read + authorized catalog writes */
GRANT SELECT, INSERT, UPDATE         ON dbo.Movies      TO cinebook_app_role;
GRANT SELECT                         ON dbo.Genres      TO cinebook_app_role;
GRANT SELECT, INSERT, DELETE         ON dbo.MovieGenres TO cinebook_app_role;
GRANT SELECT, INSERT                 ON dbo.Rooms       TO cinebook_app_role;
GRANT SELECT                         ON dbo.SeatTypes   TO cinebook_app_role;
GRANT SELECT, INSERT                 ON dbo.Seats       TO cinebook_app_role;

/* Scheduling & transactional tables: READ ONLY directly; writes go through stored procedures */
GRANT SELECT ON dbo.Showtimes     TO cinebook_app_role;
GRANT SELECT ON dbo.ShowtimeSeats TO cinebook_app_role;
GRANT SELECT ON dbo.Bookings      TO cinebook_app_role;
GRANT SELECT ON dbo.Tickets       TO cinebook_app_role;
GRANT SELECT ON dbo.Payments      TO cinebook_app_role;

/* Execute permissions on TV2 scheduling stored procedures */
GRANT EXECUTE ON dbo.CreateShowtime TO cinebook_app_role;
GRANT EXECUTE ON dbo.UpdateShowtime TO cinebook_app_role;
GRANT EXECUTE ON dbo.CancelShowtime TO cinebook_app_role;
GO

/*
 * Map your local application database user (after creating the SQL Login locally):
 *
 *   IF DATABASE_PRINCIPAL_ID(N'cinebook_app') IS NOT NULL
 *       ALTER ROLE cinebook_app_role ADD MEMBER cinebook_app;
 */
IF DATABASE_PRINCIPAL_ID(N'cinebook_app') IS NOT NULL
BEGIN
    ALTER ROLE cinebook_app_role ADD MEMBER cinebook_app;
END;
GO
