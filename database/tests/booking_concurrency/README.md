# SQL Server concurrency tests with two connections

Use a dedicated test database with the schema, seed data, showtime procedures and booking procedures installed. The suite requires READ_COMMITTED_SNAPSHOT OFF so the fixture’s table lock blocks reads from the other session. Each run creates its own rooms, seats and showtimes. Open two fresh query windows connected to the same instance and database. Run one suite at a time per instance because the sessions share a global temporary table in tempdb.

In SSMS, enable **Query → SQLCMD Mode** and select the test database in both query windows. In both blocks below, replace `<repo-root>` with the absolute path to your local CineBook repository (the directory containing `database`). Run the first block in **Session A**.

```sql
:on error exit
:r "<repo-root>\database\tests\booking_fixture.sql"
:r "<repo-root>\database\tests\booking_concurrency\action.sql"
:r "<repo-root>\database\tests\booking_concurrency\session_a.sql"
```

When A prints `Fixture ready for Session B`, start **Session B** within 90 seconds.

```sql
:on error exit
:r "<repo-root>\database\tests\booking_concurrency\action.sql"
:r "<repo-root>\database\tests\booking_concurrency\session_b.sql"
```

B takes an exclusive lock on Tickets inside the fixture transaction and signals readiness with a separate application lock. A then calls the production procedure. B uses APPLOCK_TEST to confirm that A holds the Showtime lock, releases Tickets and issues the competing command in autocommit mode. Each session checks the error code expected for its execution order. A waits for B to finish, then checks Showtimes, Bookings, Tickets and Payments. If the suite times out, inspect both windows for errors, close both connections to release temporary objects and rerun with fresh connections.

| Case | Session A command | Session B command | Expected result |
|---|---|---|---|
| B03 | Customer 1 buys a seat | Customer 2 buys the same seat | One ticket and one PAYMENT. B receives 51012. |
| B16 | Owner cancels the booking | Owner cancels the booking again | One REFUND. B receives 51015. |
| B18-sale | Buy a seat | Change the price | The ticket retains the original price of 70000. B receives 51006. |
| B18-update | Change the price | Buy a seat | Both commands succeed. The ticket and PAYMENT are each 99000. |
| B19-sale | Buy a seat | Cancel the showtime | The showtime remains SCHEDULED. B receives 51006. |
| B19-cancel | Cancel the showtime | Buy a seat | The showtime is CANCELLED with zero bookings. B receives 51010. |
| online-counter | Buy online | Sell the same seat at the counter | One online ticket and charge. B receives 51012. |
| counter-counter | Sell at the counter | Sell the same seat at the counter | One ticket and charge attributed to the staff seller. B receives 51012. |

For a manual check after both sessions finish, copy the ShowtimeId from A’s PASS output. Query tickets and ledger entries separately so a multi-seat PAYMENT appears only once.

```sql
DECLARE @show int = 46; -- Replace with the ShowtimeId from this run.
SELECT ShowtimeId, Status, StandardPrice, VipPrice FROM dbo.Showtimes WHERE ShowtimeId=@show;
SELECT BookingId, CustomerId, StaffId, Status FROM dbo.Bookings WHERE ShowtimeId=@show;
SELECT TicketId, BookingId, SeatId, Status, Price FROM dbo.Tickets WHERE ShowtimeId=@show;
SELECT p.BookingId, p.PaymentType, p.PaymentStatus, p.Amount, p.TransactionUtc
FROM dbo.Payments p JOIN dbo.Bookings b ON b.BookingId=p.BookingId
WHERE b.ShowtimeId=@show ORDER BY p.PaymentId;
```
