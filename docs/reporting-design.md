# TV4 · Revenue reports and optimization

The two P0 reports answer how much was collected and refunded during a local date range, and which films earned that net revenue. Both use the same successful ledger postings. The [API contract, §9](api-contract.md#9-reporting-and-analytics) owns the response fields. The [data dictionary](data-dictionary.md) owns the following columns and types.

## Ledger and reporting period

| Relation | Columns used | Grain and join |
|---|---|---|
| dbo.Payments | PaymentId int PK, BookingId int FK, PaymentType varchar(7), PaymentStatus varchar(7), Amount bigint, TransactionUtc datetime2(3) | One row per posting. UNIQUE (BookingId, PaymentType) allows a charge and a later refund. Begin both reports here. |
| dbo.Bookings | BookingId int PK, ShowtimeId int FK | Each posting joins to one booking by BookingId. |
| dbo.Showtimes | ShowtimeId int PK, MovieId int FK | Each booking joins to one screening by ShowtimeId. |
| dbo.Movies | MovieId int PK, Title nvarchar(200) | Each screening joins to one movie by MovieId. Group by identifier and title so films sharing a title remain distinct. |

Count a successful PAYMENT as positive gross and a successful REFUND as positive refund amount. **Net revenue = gross revenue − refund amount.** Recognize each posting on its own TransactionUtc. A sale on Monday and its full refund on Tuesday increase Monday's net and reduce Tuesday's net. Both survive a filter spanning both days. Filtering on current booking status would erase the original sale. Joining Tickets would repeat a posting for every seat purchased. Neither is needed. Simulated failures roll back and contribute no rows.

For both GET routes require an active ADMIN session. Validate `from` and `to` as inclusive local dates with from ≤ to. In Java use Asia/Ho_Chi_Minh to convert midnight on from and midnight on the day after to into UTC parameters. Filter TransactionUtc **at or after the first bound and strictly before the second**. Keep the stored time column bare in the range predicate. Convert qualifying timestamps to local dates for daily grouping. Sum integer VND using a wide exact accumulator such as decimal(38,0) in SQL; preserve integer JSON values without floating-point conversion.

## Query and response handoff

| Route | Query stages | Contract output |
|---|---|---|
| GET /api/reports/revenue/daily | Filter successful Payments by UTC range. Group by local posting date. Aggregate charge and refund amounts separately, then subtract. Order days chronologically. | 200 with from, to, grossRevenue, refundAmount, netRevenue, items. Each item has date and netRevenue. |
| GET /api/reports/revenue/movies | Filter the same ledger, join its three parents, then GROUP BY MovieId and Title. Compute gross, refunds and net for each film. Apply `DENSE_RANK() OVER (ORDER BY netRevenue DESC)` to the grouped rows. Sort the final rows by rank and MovieId. | Same envelope. Each item has movieId, title, netRevenue and rank. Gross and refunds are used internally and in the header. |

Compute header totals from the same grouped values as the items, keeping the response consistent if another sale commits during the request. For an empty interval return zero totals and empty items. A group with actual postings and zero net still has an item. Tied movies share a rank; MovieId is only the final display tie-breaker. Invalid dates return 400, missing authentication 401, and a non-admin session 403.

**Day 2 SQL objects.** Plan one reusable reporting view projecting one row per successful posting with the original UTC timestamp, charge and refund components. The daily query groups that projection directly. The movie query adds the many-to-one joins and a CTE or subquery separating aggregation from ranking. Two bound JdbcTemplate queries suffice. The range bounds are computed once per request and the inline calculations need no user-defined function. [Database design, §§9–10](database-design.md#9-index-design)

## Reconciliation fixture

Illustrative rows for a future test DB, all amounts in VND. A, B and C denote MovieIds 1, 2 and 3. Screenings start sufficiently far in the future for the refunds to be eligible. Ticket count describes the source booking and is never a multiplier. All five postings have PaymentStatus SUCCESS.

| Posting | Booking | Movie | Tickets | TransactionUtc | Local date | Type | Amount |
|---|---|---|---:|---|---|---|---:|
| 1 | 101 | A | 2 | 2026-12-01 08:00:00.000 | Dec 1 | PAYMENT | 185000 |
| 2 | 102 | B | 1 | 2026-12-01 09:00:00.000 | Dec 1 | PAYMENT | 185000 |
| 3 | 103 | C | 1 | 2026-12-01 10:00:00.000 | Dec 1 | PAYMENT | 50000 |
| 4 | 103 | C | 1 | 2026-12-01 16:59:59.999 | Dec 1 | REFUND | 50000 |
| 5 | 101 | A | 2 | 2026-12-01 17:00:00.000 | Dec 2 | REFUND | 185000 |

| Requested local dates | Gross | Refunds | Net | Expected movie items (net, rank) |
|---|---:|---:|---:|---|
| Dec 1 | 420000 | 50000 | 370000 | A (185000, 1), B (185000, 1), C (0, 2) |
| Dec 2 | 0 | 185000 | −185000 | A (−185000, 1) |
| Dec 1–2 | 420000 | 235000 | 185000 | B (185000, 1), A (0, 2), C (0, 2) |

For Dec 1–2 the daily items are Dec 1 at 370000 and Dec 2 at −185000. An additional attempted FAILURE sale creates no posting and changes none of these totals.

## Acceptance cases

Day 2 SQL execution results are recorded in the [reporting verification evidence](evidence/tv4-day2-sql-reporting.md). Use the fixture above on a disposable database. Use the same date inputs for both routes unless the case names one report. Use ADMIN unless another actor is specified.

| Test ID | Scenario | Preconditions | Action | Expected result |
|---|---|---|---|---|
| R01 | Single ticket | Only posting 2 | Report Dec 1 | Gross and net 185000; refunds 0. |
| R02 | Multiple tickets | Only posting 1 | Report Dec 1 | A contributes 185000 once for two tickets. |
| R03 | Multiple bookings in one day | Postings 1–3 | Daily report Dec 1 | One day, gross/net 420000. |
| R04 | Same-day refund | Postings 3–4 | Report Dec 1 | Gross 50000, refund 50000, net 0. |
| R05 | Cross-day refund | Postings 1 and 5 | Daily report both days | +185000 on Dec 1, −185000 on Dec 2, range net 0. |
| R06 | Failed payment | Full fixture | Attempt FAILURE sale then report | No new posting; totals equal the fixture. |
| R07 | Tied films | Full fixture | Movie report Dec 1 | A and B rank 1 in MovieId order, C rank 2. |
| R08 | Zero net group | Full fixture | Movie report both days | A and C both appear with 0 and rank 2. |
| R09 | Negative net | Full fixture | Report Dec 2 alone | Header net −185000 and refund 185000. |
| R10 | Empty range | No posting on Dec 3 | Report Dec 3 | 200, three zero totals, empty items. |
| R11 | Local midnight | Postings 4 and 5 present | Run Dec 1 and Dec 2 separately | Posting 4 included only on Dec 1, posting 5 only on Dec 2. |
| R12 | Invalid dates | ADMIN session | Reverse bounds or supply malformed date | 400 validation error. |
| R13 | Customer access | CUSTOMER session | Request each report | 403, no revenue data. |
| R14 | Staff access | STAFF session | Request each report | 403, no revenue data. |
| R15 | Admin access | ADMIN session, full fixture | Request both reports for Dec 1–2 | 200; both headers match the hand calculation, with their respective item fields. |

## Index benchmark · Day 5

Benchmark the daily UTC range aggregation and the movie aggregation/ranking query on the same disposable dataset. Retain every PK, FK-supporting UNIQUE constraint, ledger uniqueness on (BookingId, PaymentType), and the filtered unique active-ticket index throughout. Day 1 produces a measurement plan only.

1. Prepare reproducible, integrity-valid data over several months with multiple films, multi-seat purchases and some full refunds on later days. Record actual row counts, distribution, SQL Server version and query parameters. Include a selective one-day range and a broader monthly range.
2. With only required indexes, capture the actual execution plan and run each query with SET STATISTICS IO ON and SET STATISTICS TIME ON. Record logical reads by table, CPU time, elapsed time and output rows/totals/ranks. Repeat under consistent cache conditions.
3. Evaluate the existing candidate on Payments (TransactionUtc) INCLUDE (BookingId, PaymentType, Amount). Re-run identical queries, parameters and dataset. Compare access paths, lookups, reads, CPU and elapsed time. A broad-range scan can be appropriate.
4. Compare complete ordered results, including ties, dates and header totals. Record before/after plans and measured values in [performance-report.md](performance-report.md). Retain the candidate only if the evidence justifies it. If reads do not improve, document the result and investigate the plan.

## Restore rehearsal · Day 6

Take a full backup of the demo database and restore it to a separately named disposable database with separate physical data/log paths. Verify the current database name before running checks. Compare the 14 tables, keys, filtered index, procedures, per-table row counts and ledger sums against the backup-time source. Run both report queries for the same ranges and compare full results. In the restored copy, exercise a sale and eligible cancellation with disposable seats and verify one charge and one refund. Record source/restore names, actual outcomes and evidence.

## Days 2–7

| Day | TV4 handoff |
|---|---|
| 2 | Prepare fixtures, expected figures, parameterized query drafts and a repeatable baseline dataset with TV2/TV3. |
| 3 | Implement daily and movie SQL/API, aggregate before ranking and check ADMIN access. |
| 4 | Connect the reporting UI and reconcile displayed headers and rows. |
| 5 | Run the index comparison and check output equivalence. |
| 6 | Complete the performance report, backup/restore and evidence. |
| 7 | Demo revenue reconciliation, a ranking tie and the measured optimization result. |

TV4 can start fixture and query work now. Executing them depends on TV2's schema and representative ledger postings. The two reports require no new schema, endpoint or business decision. [Project plan](project-plan.md)
