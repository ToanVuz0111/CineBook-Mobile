# Mobile delivery plan

F01–F05 passed review at `f67b247a468991c0626afd77e810b0d4c31a0379` and reached main in `44eae60`. The live Pixel 6 F05 Customer journey and F02 backend results are recorded in the [test plan](mobile-test-plan.md) and [backend verification](mobile-backend-verification.md). All three delivery branches start at the foundation merge.

## Parallel delivery and acceptance gates

The following breakdown defines the proposed work after Foundation. Review I01–I02 on feature/integration. M2 can begin C01 and M3 can begin B01 independently from the reviewed baseline. Use the [onboarding fixtures](mobile-team-onboarding.md) for live tests and the [integration contracts](mobile-integration-contracts.md) for independent test hosts.

| Owner and branch | Task | Acceptance evidence |
| --- | --- | --- |
| M1 · feature/integration | I01 team setup | Remote branches, reproducible setup, dated fixtures, build and smoke results |
| M1 | I02 integration contracts | Reviewed ownership, endpoint shapes, callbacks, draft and UI conventions |
| M1 | I03 catalog integration | Construct M2 dependencies and exercise public catalog routes |
| M1 | I04 booking integration | Wire the Customer graph, shared draft and ID handoffs |
| M1 | I05 session regression | Check guest access, expiry, logout and private stack reset |
| M1 | I06 end-to-end integration | Search through purchase, detail, refund and logout on one build |
| M1 | I07 verification | Record recovery, contention, accessibility and theme results with owners |
| M1 | I08 final handoff | Resolve mandatory failures and publish reviewed main revision and reproducible demo evidence |
| M2 · feature/movie-catalog | C01 catalog data | Decode movie detail, nullable date, genres and paged reads |
| M2 | C02 Home | Active list with load, empty, failure and safe retry |
| M2 | C03 search | Paged title search resets on query change and ignores stale results |
| M2 | C04 movie detail | Show actual fields and emit movieId for schedules |
| M2 | C05 showtime data | Decode array/detail, apply cinema-date filters and compare start instants |
| M2 | C06 showtime selection | Display future scheduled shows and emit showtimeId |
| M2 | C07 handoff | Demonstrate guest browsing, paging, empty dates and ID callbacks |
| M3 · feature/booking-tickets | B01 inventory data | Read a known screening directly, decode available Standard and VIP seats |
| M3 | B02 selection | Distinct available IDs, restored inventory validation and integer estimate |
| M3 | B03 checkout | One deliberate submission, graph state survives navigation |
| M3 | B04 payment and recovery | Simulate failure, resolve stale seats and reconcile a lost response |
| M3 | B05 confirmation | Server ticket prices/total and bookingId reach detail |
| M3 | B06 history | Owned paged results, search and empty states |
| M3 | B07 detail | Owned booking, tickets and payment/refund rows; handle 403/404 |
| M3 | B08 cancellation | Confirm once, respect server cutoff and refresh refund and inventory |
| M3 | B09 handoff | Demonstrate success, contention, failure, unknown outcome and ownership cases |

M1 reviews feature handoffs and integrates shared files on feature/integration. Review the combined build before merging to main. Use buffer time for failed mandatory cases and rerun the affected journey against future screenings. Room favorites remain optional after acceptance.

## Handoff evidence

The four-day schedule uses day 1 for Foundation and team readiness, day 2 for parallel catalog and booking data slices, day 3 for screen handoffs and day 4 for the integrated journey. Day 5 is the defect and retest buffer.

M1 records the tested base URL pattern, build command, runtime prerequisites and session lifecycle results. M2 supplies the selected movie and showtime IDs and evidence for empty/search/date states. M3 supplies test booking IDs and before/after inventory and refund results. Use disposable records and omit authentication material. [Verification cases](mobile-test-plan.md)
