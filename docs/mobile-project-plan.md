# Mobile delivery plan

F01–F05 passed review at `f67b247a468991c0626afd77e810b0d4c31a0379` and reached main in `44eae60`. The live Pixel 6 F05 Customer journey and F02 backend results are recorded in the [test plan](mobile-test-plan.md) and [backend verification](mobile-backend-verification.md). All three delivery branches start at the foundation merge.

## Parallel delivery and acceptance gates

I01–I02 were completed at `24c89cd` and merged into main at `652ccf4`. M2 can begin C01 and M3 can begin B01 independently from the reviewed baseline. Use the [onboarding fixtures](mobile-team-onboarding.md) for live tests and the [integration contracts](mobile-integration-contracts.md) for independent test hosts.

| Owner and branch | Task | Acceptance evidence |
| --- | --- | --- |
| M1 · feature/integration | I01 - Team Setup & Onboarding | Remote branches, reproducible setup, dated fixtures, build and smoke results |
| M1 | I02 - Integration Contracts | Reviewed ownership, endpoint shapes, callbacks, draft and UI conventions |
| M1 | I03 - Feature Code Review | Review M2 and M3 code and tests against the integration contracts and resolve review findings |
| M1 | I04 - Navigation & Dependency Integration | Ready for I05 review on 22 December 2026, integration worktree based on `0505b86`. Build, 53 JVM tests, lint and all seven production-shell tests passed on the combined build. Live B09 contention and refund/inventory checks remain pending. [Navigation and device evidence](mobile-test-plan.md#i04-combined-navigation--22-december-2026) |
| M1 | I05 - UI/UX Consistency | Check both feature flows against shared controls, themes, spacing, accessibility and date/currency formatting |
| M1 | I06 - End-to-End System Testing | Run the full Customer journey, session reset, payment failure, network recovery and cancellation cases on the combined build |
| M1 | I07 - Project Documentation | Update setup, architecture, API references and test evidence for the integrated revision |
| M1 | I08 - Release & Demo | Identify the verified release revision, prepare the demo build and rehearse the Customer journey with fresh fixtures |
| M2 · feature/movie-catalog | C01 - Movie Data Layer | Decode movie detail, nullable date, genres and paged reads |
| M2 | C02 - Home & Movie List | Active list with load, empty, failure and safe retry |
| M2 | C03 - Movie Search | Paged title search resets on query change and ignores stale results |
| M2 | C04 - Movie Detail | Show actual fields and emit movieId for schedules |
| M2 | C05 - Showtime Data Layer | Decode array/detail, apply cinema-date filters and compare start instants |
| M2 | C06 - Showtime Selection | Display future scheduled shows and emit showtimeId |
| M2 | C07 - Catalog Testing & Handoff | Demonstrate guest browsing, paging, empty dates and ID callbacks |
| M3 · feature/booking-tickets | B01 - Booking Data Layer | Deliver all seat, booking, ticket, history, detail and cancellation DTOs, Retrofit API interfaces and repository functions. Use SessionManager for inventory, create booking, paged history, detail and cancellation |
| M3 | B02 - Seat Selection | Distinct available IDs, restored inventory validation and integer estimate |
| M3 | B03 - Booking State & Checkout | Keep the draft in the booking graph, revalidate restored selections and show the checkout estimate |
| M3 | B04 - Booking Transaction | Submit once, display the server result, handle simulated failure and stale seats, and reconcile a lost response |
| M3 | B05 - Booking Success | Server ticket prices/total and bookingId reach detail |
| M3 | B06 - My Tickets & Booking History | Owned paged results, search and empty states |
| M3 | B07 - Ticket Detail | Owned booking, tickets and payment/refund rows; handle 403/404 |
| M3 | B08 - Cancellation & Refund | Confirm once, respect server cutoff and refresh refund and inventory |
| M3 | B09 - Booking Testing | Demonstrate success, contention, failure, unknown outcome and ownership cases |

M1 reviews feature handoffs and integrates shared files on feature/integration. Review the combined build before merging to main. Use buffer time for failed mandatory cases and rerun the affected journey against future screenings. Room favorites remain optional after acceptance.

## Handoff evidence

The four-day schedule uses day 1 for Foundation and team readiness, day 2 for parallel catalog and booking data slices, day 3 for screen handoffs and day 4 for the integrated journey. Day 5 is the defect and retest buffer.

M1 records the tested base URL pattern, build command, runtime prerequisites and session lifecycle results. M2 supplies the selected movie and showtime IDs and evidence for empty/search/date states. M3 supplies test booking IDs and before/after inventory and refund results. Use disposable records and omit authentication material. [Verification cases](mobile-test-plan.md)
