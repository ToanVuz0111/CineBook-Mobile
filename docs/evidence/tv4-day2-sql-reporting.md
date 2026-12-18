# TV4 Day 2 reporting verification

Run on 17 December 2026 using Windows authentication and sqlcmd with exit-on-error, SQL Server 17.0.1165.4 on ToanVuz, database `CineBook_Reporting_Test`. Branch `feature/reporting` and remote develop both started at `90a1703`. The setup used TV2's 14-table schema, auth and catalog seeds, showtime procedures, trigger, demo showtimes, grants and filtered unique index. Fixture setup was repeated. The final database contained five payment postings.

Both shipping queries were included verbatim in temporary procedures. For each scenario the SQL suite compared the header and every daily and movie item with the hand-calculated amounts, IDs and ranks. Each isolated subset was rolled back. The final sqlcmd exit code was 0.

| Local dates | Expected gross / refund / net (VND) | Actual daily header | Actual movie header |
|---|---|---|---|
| Dec 1 | 420000 / 50000 / 370000 | 420000 / 50000 / 370000 | 420000 / 50000 / 370000 |
| Dec 2 | 0 / 185000 / −185000 | 0 / 185000 / −185000 | 0 / 185000 / −185000 |
| Dec 1–2 | 420000 / 235000 / 185000 | 420000 / 235000 / 185000 | 420000 / 235000 / 185000 |
| Dec 3 | 0 / 0 / 0 | 0 / 0 / 0 | 0 / 0 / 0 |

Fixture A = Interstellar (ID 1), B = Inception (ID 2), C = Dune: Part Two (ID 3). Values below are integer VND.

| Case | Expected | Observed | SQL result |
|---|---|---|---|
| R01 | One ticket, 185000 | B gross and net 185000, refund 0 | PASS |
| R02 | Two tickets, one charge of 185000 | A gross and net 185000, refund 0 | PASS |
| R03 | Three bookings total 420000 | One day, gross/net 420000 | PASS |
| R04 | Same-day refund offsets 50000 | C gross/refund 50000 each, net 0 | PASS |
| R05 | A contributes +185000 then −185000 | Two daily rows as expected, A range net 0 | PASS |
| R06 | Failed sale rolls back, totals unchanged | dbo.CreateBooking absent (OBJECT_ID returned NULL) | NOT RUN |
| R07 | Day 1 A/B tie, then C | A 185000 rank 1, B 185000 rank 1, C 0 rank 2 | PASS |
| R08 | Full period keeps both zero groups | B 185000 rank 1, A 0 rank 2, C 0 rank 2 | PASS |
| R09 | Day 2 net −185000 | Refund 185000, net −185000 in both headers | PASS |
| R10 | Empty interval, zero totals | Both headers 0/0/0 with zero items | PASS |
| R11 | Local midnight separates the refunds | Dec 1 included C's 50000 at 16:59:59.999 UTC, Dec 2 included A's 185000 at 17:00:00.000 UTC | PASS |
| R12 | Invalid dates return 400 | Day 3 HTTP validation | NOT RUN |
| R13 | Customer receives 403 | Day 3 HTTP authorization | NOT RUN |
| R14 | Staff receives 403 | Day 3 HTTP authorization | NOT RUN |
| R15 | Admin receives 200 and matching report headers | Day 3 HTTP response | NOT RUN |

R10 initially failed because an empty input produced no header. Both queries now include a zero contribution and suppress its detail group. The table records the full rerun after the fix.

## Day 5 benchmark handoff

Use the same two files under `database/queries` for baseline and candidate. Prepare a separate reproducible dataset covering October–December 2026, targeting 100000 bookings across multiple movies and non-overlapping screenings. Allocate unique confirmed seats, include multi-seat bookings, and fully refund every tenth sale the following day. Record actual row counts, date distribution and seed inputs. Use UTC bounds [2026-11-30 17:00, 2026-12-01 17:00) and [2026-11-30 17:00, 2026-12-31 17:00) for a local day and month. Retain integrity indexes, collect actual plans, logical reads, CPU and elapsed time under equivalent cache conditions and compare ordered results before and after the candidate Payments index. Benchmark execution is scheduled for Day 5.
