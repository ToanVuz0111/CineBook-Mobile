-- sqlcmd -b, from repository root. Temporary procedures execute the shipping queries.
SET NOCOUNT ON;
SET XACT_ABORT ON;
IF DB_NAME() NOT IN (N'CineBook_Test', N'CineBook_Reporting_Test')
    THROW 52003, 'Verification requires a reporting test database.', 1;
GO
CREATE PROCEDURE #Daily @FromUtc datetime2(3), @ToUtcExclusive datetime2(3) AS
:r database/queries/01_daily_revenue.sql
GO
CREATE PROCEDURE #Movies @FromUtc datetime2(3), @ToUtcExclusive datetime2(3) AS
:r database/queries/02_movie_revenue.sql
GO
DECLARE @Room int = (SELECT RoomId FROM dbo.Rooms WHERE RoomCode = N'TV4-RECON');
SELECT p.PaymentId, ROW_NUMBER() OVER (ORDER BY p.TransactionUtc, p.PaymentId) AS posting
INTO #Fixture
FROM dbo.Payments p JOIN dbo.Bookings b ON b.BookingId = p.BookingId
JOIN dbo.Showtimes s ON s.ShowtimeId = b.ShowtimeId WHERE s.RoomId = @Room;

IF (SELECT COUNT(*) FROM #Fixture) <> 5 THROW 52004, 'Expected five fixture postings.', 1;
IF EXISTS (
    SELECT p.PaymentId FROM #Fixture p LEFT JOIN dbo.RevenueLedger l ON l.PaymentId = p.PaymentId
    GROUP BY p.PaymentId HAVING COUNT(l.PaymentId) <> 1
) THROW 52005, 'Ledger must contain each fixture posting once.', 1;

SELECT m.Title, COUNT(t.TicketId) AS seats, SUM(t.Price) AS price
INTO #TicketCounts
FROM dbo.Showtimes s JOIN dbo.Movies m ON m.MovieId = s.MovieId
JOIN dbo.Tickets t ON t.ShowtimeId = s.ShowtimeId WHERE s.RoomId = @Room
GROUP BY m.Title;
IF EXISTS (
    SELECT * FROM (VALUES (N'Interstellar',2,185000),(N'Inception',1,185000),(N'Dune: Part Two',1,50000)) v(title,seats,price)
    EXCEPT SELECT Title,seats,price FROM #TicketCounts
) THROW 52006, 'Ticket counts or historical prices differ from fixture.', 1;

-- keepPostings selects the Day 1 precondition. Subsets exist only inside a rolled-back transaction.
DECLARE @Cases TABLE (id varchar(8), fromDate date, toDate date, keepPostings varchar(5));
INSERT @Cases VALUES
('R01','20261201','20261201','2'), ('R02','20261201','20261201','1'),
('R03','20261201','20261201','123'), ('R04','20261201','20261201','34'),
('R05','20261201','20261202','15'), ('Dec1','20261201','20261201','12345'),
('Dec2','20261202','20261202','12345'), ('Both','20261201','20261202','12345'),
('Empty','20261203','20261203','12345');

DECLARE @Days TABLE (id varchar(8), localDate date, gross bigint, refund bigint);
INSERT @Days VALUES
('R01','20261201',185000,0), ('R02','20261201',185000,0), ('R03','20261201',420000,0),
('R04','20261201',50000,50000), ('R05','20261201',185000,0), ('R05','20261202',0,185000),
('Dec1','20261201',420000,50000), ('Dec2','20261202',0,185000),
('Both','20261201',420000,50000), ('Both','20261202',0,185000);

DECLARE @Films TABLE (id varchar(8), title nvarchar(200), gross bigint, refund bigint, pos int);
INSERT @Films VALUES
('R01','Inception',185000,0,1), ('R02','Interstellar',185000,0,1),
('R03','Interstellar',185000,0,1), ('R03','Inception',185000,0,1), ('R03','Dune: Part Two',50000,0,2),
('R04','Dune: Part Two',50000,50000,1), ('R05','Interstellar',185000,185000,1),
('Dec1','Interstellar',185000,0,1), ('Dec1','Inception',185000,0,1), ('Dec1','Dune: Part Two',50000,50000,2),
('Dec2','Interstellar',0,185000,1), ('Both','Interstellar',185000,185000,2),
('Both','Inception',185000,0,1), ('Both','Dune: Part Two',50000,50000,2);

CREATE TABLE #D (localDate date, gross decimal(38,0), refund decimal(38,0), net decimal(38,0));
CREATE TABLE #M (movieId int, title nvarchar(200), gross decimal(38,0), refund decimal(38,0), net decimal(38,0), pos bigint);
DECLARE @Id varchar(8), @From date, @To date, @Keep varchar(5);
DECLARE scenarios CURSOR LOCAL FAST_FORWARD FOR SELECT id, fromDate, toDate, keepPostings FROM @Cases;
OPEN scenarios;
FETCH NEXT FROM scenarios INTO @Id, @From, @To, @Keep;
WHILE @@FETCH_STATUS = 0
BEGIN
    BEGIN TRANSACTION;
    DELETE p FROM dbo.Payments p JOIN #Fixture f ON f.PaymentId = p.PaymentId
    WHERE CHARINDEX(CONVERT(varchar(1), f.posting), @Keep) = 0;

    DECLARE @FromUtc datetime2(3) = CAST(@From AS datetime2) AT TIME ZONE 'SE Asia Standard Time' AT TIME ZONE 'UTC';
    DECLARE @ToUtc datetime2(3) = CAST(DATEADD(day,1,@To) AS datetime2) AT TIME ZONE 'SE Asia Standard Time' AT TIME ZONE 'UTC';
    INSERT #D EXEC #Daily @FromUtc, @ToUtc;
    INSERT #M EXEC #Movies @FromUtc, @ToUtc;

    DECLARE @Gross bigint, @Refund bigint;
    SELECT @Gross = COALESCE(SUM(gross),0), @Refund = COALESCE(SUM(refund),0) FROM @Days WHERE id = @Id;
    PRINT CONCAT('Scenario ', @Id);
    SELECT * FROM #D ORDER BY localDate;
    SELECT * FROM #M ORDER BY pos, movieId;
    IF (SELECT COUNT(*) FROM #D) <> 1 + (SELECT COUNT(*) FROM @Days WHERE id = @Id)
       OR (SELECT COUNT(*) FROM #M) <> 1 + (SELECT COUNT(*) FROM @Films WHERE id = @Id)
       OR NOT EXISTS (SELECT 1 FROM #D WHERE localDate IS NULL AND gross=@Gross AND refund=@Refund AND net=@Gross-@Refund)
       OR NOT EXISTS (SELECT 1 FROM #M WHERE movieId IS NULL AND pos IS NULL AND gross=@Gross AND refund=@Refund AND net=@Gross-@Refund)
       OR EXISTS (
            SELECT localDate, gross, refund, gross-refund FROM @Days WHERE id=@Id
            EXCEPT SELECT localDate, gross, refund, net FROM #D
       )
       OR EXISTS (
            SELECT (SELECT MovieId FROM dbo.Movies WHERE Title=f.title), title, gross, refund, gross-refund, pos
            FROM @Films f WHERE id=@Id
            EXCEPT SELECT movieId, title, gross, refund, net, pos FROM #M
       )
    BEGIN
        ROLLBACK;
        THROW 52007, 'FAIL: reporting results differ from expected rows.', 1;
    END;
    ROLLBACK;
    PRINT CONCAT('PASS ', @Id);
    FETCH NEXT FROM scenarios INTO @Id, @From, @To, @Keep;
END;
CLOSE scenarios;
DEALLOCATE scenarios;
