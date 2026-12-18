-- Bind @FromUtc and @ToUtcExclusive as datetime2(3). NULL date identifies the header.
WITH postings AS (
    SELECT CONVERT(date, TransactionUtc AT TIME ZONE 'UTC'
                        AT TIME ZONE 'SE Asia Standard Time') AS localDate,
           grossRevenue, refundAmount, netRevenue
    FROM dbo.RevenueLedger
    WHERE TransactionUtc >= @FromUtc AND TransactionUtc < @ToUtcExclusive
    UNION ALL
    SELECT NULL, 0, 0, 0  -- Seed the header for an empty interval.
)
SELECT localDate AS [date], COALESCE(SUM(grossRevenue), 0) AS grossRevenue,
       COALESCE(SUM(refundAmount), 0) AS refundAmount,
       COALESCE(SUM(netRevenue), 0) AS netRevenue
FROM postings
GROUP BY GROUPING SETS ((), (localDate))
HAVING GROUPING(localDate) = 1 OR localDate IS NOT NULL
ORDER BY GROUPING(localDate) DESC, localDate;
