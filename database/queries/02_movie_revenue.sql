-- Bind the same UTC bounds as the daily query. NULL movieId identifies the header.
WITH postings AS (
    SELECT m.MovieId, m.Title, l.grossRevenue, l.refundAmount, l.netRevenue
    FROM dbo.RevenueLedger AS l
    JOIN dbo.Bookings AS b ON b.BookingId = l.BookingId
    JOIN dbo.Showtimes AS s ON s.ShowtimeId = b.ShowtimeId
    JOIN dbo.Movies AS m ON m.MovieId = s.MovieId
    WHERE l.TransactionUtc >= @FromUtc AND l.TransactionUtc < @ToUtcExclusive
    UNION ALL
    SELECT NULL, NULL, 0, 0, 0  -- Seed the header for an empty interval.
), totals AS (
    SELECT MovieId, Title, GROUPING(MovieId) AS isHeader,
           SUM(grossRevenue) AS grossRevenue, SUM(refundAmount) AS refundAmount,
           SUM(netRevenue) AS netRevenue
    FROM postings
    GROUP BY GROUPING SETS ((), (MovieId, Title))
    HAVING GROUPING(MovieId) = 1 OR MovieId IS NOT NULL
), ranked AS (
    SELECT *, CASE WHEN isHeader = 0 THEN
        DENSE_RANK() OVER (PARTITION BY isHeader ORDER BY netRevenue DESC)
    END AS [rank]
    FROM totals
)
SELECT MovieId AS movieId, Title AS title, grossRevenue, refundAmount, netRevenue, [rank]
FROM ranked
ORDER BY isHeader DESC, [rank], MovieId;
