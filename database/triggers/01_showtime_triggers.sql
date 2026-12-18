/*
 * CineBook - 01 Showtime Integrity Trigger
 * Enforces cross-row and cross-table scheduling invariants at the table level
 * even if DML bypasses dbo.CreateShowtime / dbo.UpdateShowtime / dbo.CancelShowtime:
 *   - BR26 / BR27: Rejects UPDATE or DELETE on any showtime that has ticket history
 *                  (including CANCELLED tickets).
 *   - BR22 / BR53: Rejects INSERT or UPDATE of SCHEDULED showtimes that overlap or
 *                  leave less than a 15-minute cleaning interval in the same room.
 *
 * Prerequisite: database/schema/02_cinema_tables.sql, database/schema/03_booking_payment_tables.sql
 */

SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
GO

IF DB_NAME() IN (N'master', N'tempdb', N'model', N'msdb')
BEGIN
    THROW 50000, 'Select a CineBook database (e.g. CineBook or CineBook_Test) before running this script.', 1;
END;
GO

CREATE OR ALTER TRIGGER dbo.trg_Showtimes_EnforceScheduleIntegrity
ON dbo.Showtimes
AFTER INSERT, UPDATE, DELETE
AS
BEGIN
    IF @@ROWCOUNT = 0
        RETURN;

    SET NOCOUNT ON;

    /* 1. Reject DELETE on any showtime with ticket history (BR26/BR27) */
    IF EXISTS (SELECT 1 FROM deleted) AND NOT EXISTS (SELECT 1 FROM inserted)
    BEGIN
        IF EXISTS (
            SELECT 1
            FROM deleted d
            JOIN dbo.Tickets t ON t.ShowtimeId = d.ShowtimeId
        )
        BEGIN
            THROW 51006, 'SHOWTIME_CONFLICT: Cannot delete a showtime that has ticket history.', 1;
        END;
        RETURN;
    END;

    /* 2. Reject UPDATE on any showtime that already has ticket history (any status) */
    IF EXISTS (SELECT 1 FROM inserted) AND EXISTS (SELECT 1 FROM deleted)
    BEGIN
        IF EXISTS (
            SELECT 1
            FROM inserted i
            JOIN dbo.Tickets t ON t.ShowtimeId = i.ShowtimeId
        )
        BEGIN
            THROW 51006, 'SHOWTIME_CONFLICT: Cannot modify a showtime that already has ticket history.', 1;
        END;
    END;

    /* 3. Reject overlapping SCHEDULED showtimes or < 15-minute cleaning interval in the same room */
    IF EXISTS (
        SELECT 1
        FROM inserted i
        JOIN dbo.Showtimes s
          ON s.RoomId = i.RoomId
         AND s.ShowtimeId <> i.ShowtimeId
         AND s.Status = 'SCHEDULED'
        WHERE i.Status = 'SCHEDULED'
          AND i.StartUtc < DATEADD(minute, 15, s.EndUtc)
          AND s.StartUtc < DATEADD(minute, 15, i.EndUtc)
    )
    BEGIN
        THROW 51006, 'SHOWTIME_CONFLICT: Overlapping showtime or less than 15-minute cleaning interval in the same room.', 1;
    END;
END;
GO
