-- Apply after the TV2 application role and both TV3 procedures are installed.
-- Run as the setup owner in the selected application database.
IF DB_ID() <= 4 OR DATABASE_PRINCIPAL_ID(N'cinebook_app_role') IS NULL
    THROW 50000, 'Select an application database with the CineBook runtime role.', 1;
SET XACT_ABORT ON;
BEGIN TRANSACTION;
GRANT EXECUTE ON OBJECT::dbo.CreateBooking TO cinebook_app_role;
GRANT EXECUTE ON OBJECT::dbo.CancelBookingAndRefund TO cinebook_app_role;
COMMIT TRANSACTION;
