/*
 * CineBook - 01 Seed Authentication Roles and Demo Accounts
 * Priority TV1 handoff: seeds ADMIN, STAFF, CUSTOMER roles and active demo users
 * using BCrypt ($2a$10) password hashes generated with Spring Security BCryptPasswordEncoder.
 *
 * Safety & Idempotency Guarantees:
 *   - Never grants ADMIN, STAFF, or CUSTOMER roles to pre-existing accounts that share
 *     a demo username unless they match the seeded demo account state.
 *   - Safe to re-run when the database already contains the exact seeded demo accounts
 *     and their expected role memberships (idempotent no-op).
 *   - Raises a clear error (50001) and rolls back if any pre-existing account conflicts
 *     with a demo username (different password hash, inactive status, or mismatched/missing
 *     seeded role), preventing silent privilege escalation.
 *
 * Prerequisite: database/schema/01_auth_tables.sql
 * Note: No plaintext credentials or SQL Server login passwords are stored here.
 *       See database/README.md for demo account usernames and local test instructions.
 */

SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET NOCOUNT ON;
SET XACT_ABORT ON;
GO

IF DB_NAME() IN (N'master', N'tempdb', N'model', N'msdb')
BEGIN
    THROW 50000, 'Select a CineBook database (e.g. CineBook or CineBook_Test) before running this script.', 1;
END;
GO

BEGIN TRY
    BEGIN TRANSACTION;

    /* 1. Seed the three required application roles (idempotent) */
    INSERT INTO dbo.Roles (RoleCode)
    SELECT v.RoleCode
    FROM (VALUES
        ('ADMIN'),
        ('STAFF'),
        ('CUSTOMER')
    ) AS v(RoleCode)
    WHERE NOT EXISTS (
        SELECT 1 FROM dbo.Roles r WHERE r.RoleCode = v.RoleCode
    );

    /* 2. Define canonical demo accounts (BCrypt hashes only) */
    DECLARE @DemoAccounts TABLE (
        Username     nvarchar(64)  COLLATE Latin1_General_100_CI_AS NOT NULL PRIMARY KEY,
        PasswordHash varchar(100)  NOT NULL,
        FullName     nvarchar(120) NOT NULL,
        Email        nvarchar(254) NULL,
        IsActive     bit           NOT NULL,
        RoleCode     varchar(8)    COLLATE Latin1_General_100_BIN2 NOT NULL
    );

    INSERT INTO @DemoAccounts (Username, PasswordHash, FullName, Email, IsActive, RoleCode)
    VALUES
        (N'admin',      '$2a$10$G9fNZybGgMI/CmFD17C.SO8kAdD51QUMVS7OOpoKdi9TKBME.DDNy', N'CineBook Administrator', N'admin@cinebook.local',      CAST(1 AS bit), 'ADMIN'),
        (N'staff01',    '$2a$10$Ng6dloE6vHDSoDTdD/I8CuSLiqza9ggqB9zylsNwLnQAHbjmgdFRy', N'Counter Staff 01',       N'staff01@cinebook.local',    CAST(1 AS bit), 'STAFF'),
        (N'customer01', '$2a$10$qLqfm2g7dl0AsBw0.Jmok./2QDN35huvwrFHDaiEjflo4.VObpapq', N'Nguyen Van A',           N'customer01@cinebook.local', CAST(1 AS bit), 'CUSTOMER'),
        (N'customer02', '$2a$10$KMou722D2ZLo.qHiVxKtCuj9kwFvKJBcnv5m.wP/cuY0nuaegCUhW', N'Tran Thi B',             N'customer02@cinebook.local', CAST(1 AS bit), 'CUSTOMER');

    /*
     * 3. Detect conflicts with pre-existing accounts BEFORE writing anything.
     *    An existing account with a demo username is considered a conflict if:
     *      - Its PasswordHash differs from the canonical demo hash (e.g. a real/registered user), OR
     *      - It is inactive, OR
     *      - It does not already hold the expected seeded role (refuse to auto-escalate), OR
     *      - It holds an unexpected extra role.
     */
    DECLARE @Conflicts nvarchar(1000);

    ;WITH ConflictRows AS (
        SELECT
            CAST(u.Username AS nvarchar(64)) COLLATE DATABASE_DEFAULT + N' (' +
            CASE
                WHEN u.PasswordHash <> d.PasswordHash THEN N'existing account has different credentials'
                WHEN u.IsActive <> d.IsActive THEN N'existing account is inactive'
                WHEN NOT EXISTS (
                    SELECT 1
                    FROM dbo.UserRoles ur
                    JOIN dbo.Roles r ON r.RoleId = ur.RoleId
                    WHERE ur.UserId = u.UserId
                      AND r.RoleCode = d.RoleCode
                ) THEN N'existing account lacks expected role ' + (CAST(d.RoleCode AS nvarchar(8)) COLLATE DATABASE_DEFAULT)
                ELSE N'existing account has unexpected role memberships'
            END + N')' AS ConflictDetail
        FROM dbo.Users u WITH (HOLDLOCK)
        JOIN @DemoAccounts d ON d.Username = u.Username
        WHERE u.PasswordHash <> d.PasswordHash
           OR u.IsActive <> d.IsActive
           OR NOT EXISTS (
                SELECT 1
                FROM dbo.UserRoles ur
                JOIN dbo.Roles r ON r.RoleId = ur.RoleId
                WHERE ur.UserId = u.UserId
                  AND r.RoleCode = d.RoleCode
           )
           OR EXISTS (
                SELECT 1
                FROM dbo.UserRoles ur
                JOIN dbo.Roles r ON r.RoleId = ur.RoleId
                WHERE ur.UserId = u.UserId
                  AND r.RoleCode <> d.RoleCode
           )
    )
    SELECT @Conflicts = STRING_AGG(ConflictDetail, N'; ')
    FROM ConflictRows;

    IF @Conflicts IS NOT NULL
    BEGIN
        DECLARE @ErrorMessage nvarchar(2048) =
            N'AUTH_SEED_CONFLICT: Refusing to modify or grant roles to pre-existing account(s): ' + @Conflicts;
        THROW 50001, @ErrorMessage, 1;
    END;

    /* 4. Insert ONLY missing demo accounts and capture newly inserted UserIds */
    DECLARE @InsertedUsers TABLE (
        UserId   int          NOT NULL PRIMARY KEY,
        Username nvarchar(64) COLLATE Latin1_General_100_CI_AS NOT NULL
    );

    INSERT INTO dbo.Users (Username, PasswordHash, FullName, Email, IsActive)
    OUTPUT INSERTED.UserId, INSERTED.Username INTO @InsertedUsers (UserId, Username)
    SELECT d.Username, d.PasswordHash, d.FullName, d.Email, d.IsActive
    FROM @DemoAccounts d
    WHERE NOT EXISTS (
        SELECT 1 FROM dbo.Users u WITH (HOLDLOCK) WHERE u.Username = d.Username
    );

    /* 5. Assign roles ONLY to accounts newly created by this script run */
    INSERT INTO dbo.UserRoles (UserId, RoleId)
    SELECT iu.UserId, r.RoleId
    FROM @InsertedUsers iu
    JOIN @DemoAccounts d ON d.Username = iu.Username
    JOIN dbo.Roles r ON r.RoleCode = d.RoleCode;

    DECLARE @InsertedCount int = (SELECT COUNT(*) FROM @InsertedUsers);

    COMMIT TRANSACTION;

    IF @InsertedCount = 0
        PRINT N'Auth seed already applied (all 4 demo accounts verified); no changes made.';
    ELSE
        PRINT N'Auth seed applied: created ' + CAST(@InsertedCount AS nvarchar(10)) + N' demo account(s) with assigned roles.';
END TRY
BEGIN CATCH
    IF @@TRANCOUNT > 0
        ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO
