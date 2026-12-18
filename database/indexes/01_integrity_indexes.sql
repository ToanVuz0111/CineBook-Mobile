/*
 * CineBook - 01 Required Integrity Indexes
 * Enforces BR31: At most one CONFIRMED ticket per (ShowtimeId, SeatId),
 * while permitting resale after cancellation and retaining historical rows.
 *
 * Performance candidate indexes are intentionally excluded here so TV4 can
 * capture a clean Day 5 baseline before measuring optimization candidates.
 *
 * Prerequisite: 01_auth_tables.sql, 02_cinema_tables.sql, 03_booking_payment_tables.sql
 */

SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
GO

IF DB_NAME() IN (N'master', N'tempdb', N'model', N'msdb')
BEGIN
    THROW 50000, 'Select a CineBook database (e.g. CineBook or CineBook_Test) before running this script.', 1;
END;
GO

IF NOT EXISTS (
    SELECT 1
    FROM sys.indexes
    WHERE name = N'UX_Tickets_ActiveSeat'
      AND object_id = OBJECT_ID(N'dbo.Tickets')
)
BEGIN
    CREATE UNIQUE NONCLUSTERED INDEX UX_Tickets_ActiveSeat
        ON dbo.Tickets (ShowtimeId, SeatId)
        WHERE Status = 'CONFIRMED';
END;
GO
