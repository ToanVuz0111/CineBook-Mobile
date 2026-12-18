/*
 * CineBook - 00 Minimum Authentication Grants Template (TV1 3-Table Quick Path)
 *
 * Purpose:
 *   Grants the minimum object-level permissions required by TV1's Spring Boot
 *   authentication module when ONLY the 3 authentication tables
 *   (dbo.Users, dbo.Roles, dbo.UserRoles) have been initialized.
 *
 * Prerequisites:
 *   - database/schema/01_auth_tables.sql
 *   - database/seed/01_seed_auth.sql
 *   - Local SQL Login and database user [cinebook_app] created outside source control
 *
 * Security Notes:
 *   - Does NOT grant db_owner, UPDATE, or DELETE on authentication tables for runtime use.
 *   - Never commit real SQL Server login passwords to GitHub.
 *   - For TV1's SqlServerRegistrationTests on a DISPOSABLE test database (e.g. CineBook_Test),
 *     grant cleanup DELETE on dbo.UserRoles and dbo.Users ONLY to the disposable test principal
 *     (never on the production/demo CineBook database).
 */

SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
GO

IF DB_NAME() IN (N'master', N'tempdb', N'model', N'msdb')
BEGIN
    THROW 50000, 'Select a CineBook database (e.g. CineBook or CineBook_Test) before running this script.', 1;
END;
GO

IF OBJECT_ID(N'dbo.Users', N'U') IS NULL
   OR OBJECT_ID(N'dbo.Roles', N'U') IS NULL
   OR OBJECT_ID(N'dbo.UserRoles', N'U') IS NULL
BEGIN
    THROW 50000, 'Authentication tables (dbo.Users, dbo.Roles, dbo.UserRoles) must exist before applying auth grants.', 1;
END;
GO

IF DATABASE_PRINCIPAL_ID(N'cinebook_app_role') IS NULL
BEGIN
    CREATE ROLE cinebook_app_role;
END;
GO

/* Minimum runtime permissions required by AccountRepository (login, /me, active check, register) */
GRANT SELECT, INSERT ON dbo.Users     TO cinebook_app_role;
GRANT SELECT         ON dbo.Roles     TO cinebook_app_role;
GRANT SELECT, INSERT ON dbo.UserRoles TO cinebook_app_role;
GO

/* Map local runtime database user if it already exists */
IF DATABASE_PRINCIPAL_ID(N'cinebook_app') IS NOT NULL
BEGIN
    ALTER ROLE cinebook_app_role ADD MEMBER cinebook_app;
END;
GO
