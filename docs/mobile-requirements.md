# Customer MVP requirements

Use the deployed application's existing JSON API. Paths below are relative to `/api`. Public reads can work before sign-in. Personal data, checkout and cancellation require a Customer session. Staff and Admin operations stay on the web.

| ID | Customer action | Existing contract and observable result |
| --- | --- | --- |
| R1 | Register | Fetch CSRF, then POST `/auth/register` with username, password, fullName and optional email. A 201 returns the assigned CUSTOMER role. Continue to Login. Show field errors or duplicate username feedback. |
| R2 | Login, Profile and Logout | POST `/auth/login`, retain rotated cookie, renew CSRF and show the Customer area for identities containing CUSTOMER. Profile reads userId, username and roles via GET `/auth/me`. For a web-only identity, end the mobile session and explain where to sign in. POST `/auth/logout` returns 204. Clear personal state and protected back-stack entries. |
| R3 | Browse and search | GET `/movies?status=ACTIVE&page=0&size=20`, using `search` for title queries. Omitted status allows inactive films. Read items and pagination metadata, reset page on query changes and handle an empty page. GET `/genres` provides the genre list if needed. |
| R4 | View movie | GET `/movies/{id}`. Show title, durationMinutes, genres (names), available releaseDate and status. Render a text-first detail view. The DTO has no poster URL or synopsis. |
| R5 | Select showtime | GET `/showtimes` with movieId, date (cinema-local YYYY-MM-DD) and SCHEDULED status. Result is an array. Display roomId, start/end and integer standard/VIP prices. Offer future scheduled entries and pass showtimeId to Seats. GET `/showtimes/{id}` can restore context. |
| R6 | Select seats | GET `/showtimes/{id}/seats`. Display seatCode, seatType, price and available. Use seatId for selection. Only available, distinct seats can proceed. Selection is local until purchase. |
| R7 | Checkout and simulate payment | Show chosen seats and estimated total in VND. POST `/bookings` once with showtimeId, seatIds and paymentOutcome equal to SUCCESS or FAILURE. Account identity and prices come from the server. Surface rejection and refresh inventory when seats change. |
| R8 | Booking confirmation | A 201 response supplies bookingId, showtimeId, status, totalAmount and tickets (ticketId, seatCode, price). Display the returned values and provide a route to My Tickets or the detail for this booking. |
| R9 | History and ticket details | GET `/bookings/me` supports page, size and movie-title search, newest first. Open GET `/bookings/{id}` for the booking summary, tickets and payments. Identify tickets by ticketId and display payment/refund entries once each. Scope history and cached detail to the signed-in user. |
| R10 | Cancel eligible booking | Offer cancellation of an owned CONFIRMED booking when the show starts in at least 30 minutes. Confirm intent and POST `/bookings/{id}/cancel` with CSRF. Show returned refundAmount and CANCELLED status, then refresh detail/history. The server clock settles boundary decisions. |
| R11 | Theme | Offer system, light and dark modes in a local preference. Apply the choice to the whole Compose tree and restore it from Preferences DataStore on relaunch. |

Registration trims username, limits it to 64 characters, requires full name (max 120) and permits a valid email up to 254 characters. Password must be nonblank and at most 72 UTF-8 bytes. List screens support loading, empty, error and retry states. Movie and history pages start at zero, default to 20 and accept sizes 1 through 100. Cap search at 200 characters.

Read-only Profile matches the identity DTO. Room favorites are optional local storage after acceptance of R1–R11. Editing accounts, real payment instruments, remote artwork, room management and revenue reporting are outside the Customer MVP. [REST contract](api-contract.md) · [Implementation inventory](mobile-architecture.md)
