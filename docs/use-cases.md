# CineBook – Use Case Specification

**Version:** 1.0 Draft

## 1. Actors

| Actor | Description |
|---|---|
| Admin | Manages movies, rooms, seats and showtimes and views revenue reports. User and role administration are P1. |
| Staff | Manages showtimes, creates counter bookings, and searches booking records. |
| Customer | Browses movies, books tickets, views booking history, and cancels eligible bookings. |

## 2. UC02 – Login

**Primary Actor:** Admin, Staff, Customer

**Preconditions:**
- The user has an existing account.
- The account is active.

**Main Flow:**
1. The user opens the login page.
2. The user enters a username and password.
3. The system retrieves the corresponding user account.
4. The system verifies the password against the stored password hash.
5. The system retrieves the user's authorized roles.
6. The system establishes an authenticated session.
7. The user is redirected to an authorized interface.

**Alternative Flows:**
- Invalid username or password: reject authentication.
- Inactive account: deny access.

**Postconditions:**
- A valid authenticated session is established.

**Related Business Rules:** BR01, BR02, BR03, BR50.

**Database Entities:** Users, Roles, UserRoles.

## 3. UC13 – Create Showtime

**Primary Actor:** Admin, Staff

**Preconditions:**
- The actor is authenticated and authorized.
- The selected movie is active and the start time is in the future.
- The room is active.

**Main Flow:**
1. The actor selects a movie.
2. The actor selects a screening room.
3. The actor enters the showtime start time.
4. The system determines the end time.
5. The actor configures Standard and VIP ticket prices.
6. The system validates the input.
7. The system checks scheduling conflicts, including the 15-minute cleaning interval.
8. The system creates the showtime and its sellable seat records within a transaction.
9. The system displays the created showtime.

**Alternative Flows:**
- Invalid room or movie: reject the request.
- Invalid price: reject the request.
- Scheduling conflict: reject the request.
- Database failure: roll back the transaction.

**Postconditions:**
- A valid showtime and its seat inventory are created.
- No overlapping active showtime is introduced.

For a subsequent update or cancellation, the server locks the room and screening and then checks the stored row inside the transaction. It must be SCHEDULED, its stored start must be later than server UTC time, and it must have no tickets of any status. Otherwise the request returns SHOWTIME_CONFLICT (409).

**Related Business Rules:** BR17, BR19–BR24, BR53.

**Database Entities:** Movies, Rooms, Seats, SeatTypes, Showtimes, ShowtimeSeats.

## 4. UC15 – View Available Seats

**Primary Actor:** Public visitor, Customer, Staff, Admin

**Preconditions:**
- The selected showtime exists and is accessible.

**Main Flow:**
1. The actor selects a showtime.
2. The system retrieves the corresponding seat inventory.
3. The system determines seat availability.
4. The system retrieves seat types and ticket prices.
5. The system displays the seat layout.

**Alternative Flows:**
- Invalid or cancelled showtime: display an error.
- No available seats: display a sold-out message.

**Postconditions:**
- The current seat availability is displayed.
- No booking records are modified.

**Related Business Rules:** BR23, BR24, BR31, BR52.

**Database Entities:** Showtimes, ShowtimeSeats, Seats, SeatTypes, Tickets.

## 5. UC16 – Book Tickets

**Primary Actor:** Customer

**Preconditions:**
- The customer is authenticated.
- The customer account is active.
- The selected showtime has not started.
- The selected showtime is available for booking.

**Main Flow:**
1. The customer selects a movie and showtime.
2. The system displays available seats.
3. The customer selects one or more seats.
4. The system displays the estimated booking amount.
5. The customer confirms the booking and simulated payment.
6. The system starts a database transaction.
7. The system revalidates the selected seats and authoritative prices.
8. The system creates the booking and ticket records.
9. The system processes the simulated payment.
10. The system confirms the booking and tickets.
11. The system commits the transaction.
12. The system displays the booking identifier and ticket information.

**Alternative Flows:**
- Selected seat is unavailable: reject the entire booking.
- Showtime has started: reject the booking.
- Simulated payment fails: roll back the booking transaction.
- Database operation fails: roll back the transaction.
- Customer exits before confirmation: no booking is created.

**Postconditions:**
- A successful booking contains confirmed tickets and a successful payment record.
- Failed transactions leave no partial confirmed booking.
- No duplicate active seat booking is created.

**Related Business Rules:** BR25, BR28–BR35, BR39–BR42, BR56–BR57.

**Database Entities:** Users, Showtimes, ShowtimeSeats, Bookings, Tickets, Payments.

## 6. UC17 – Create Counter Booking

**Primary Actor:** Staff

**Preconditions:**
- The staff member is authenticated and authorized.
- The customer has an existing active registered account.

**Main Flow:**
1. The staff member searches for a customer account.
2. The system validates the selected customer.
3. The staff member selects a movie and showtime.
4. The staff member selects seats requested by the customer.
5. The system calculates the booking amount.
6. The staff member confirms the simulated payment.
7. The system executes the shared booking transaction.
8. The system displays the booking identifier and ticket information.

**Alternative Flows:**
- Customer account does not exist: reject the request.
- Customer account is inactive: reject the request.
- Selected seats are unavailable: reject the booking.
- Payment or database operation fails: roll back the transaction.

**Postconditions:**
- The booking belongs to the identified customer.
- The staff member responsible for the counter booking is recorded.

**Related Business Rules:** BR28, BR31–BR35, BR54–BR55.

**Database Entities:** Users, Showtimes, ShowtimeSeats, Bookings, Tickets, Payments.

## 7. UC23 – Cancel Booking

**Primary Actor:** Customer

**Preconditions:**
- The customer is authenticated.
- The booking belongs to the customer.
- The booking is confirmed.
- At least 30 minutes remain before the showtime starts.

**Main Flow:**
1. The customer opens their booking history.
2. The customer selects a confirmed booking.
3. The customer requests cancellation of the entire booking.
4. The system starts a database transaction.
5. The system validates ownership, booking status, and cancellation deadline within the transaction.
6. The system updates the booking and ticket statuses.
7. The system releases the associated seats.
8. The system records one simulated refund for 100% of the successful payment.
9. The system commits the transaction.
10. The system displays the cancellation result.

**Alternative Flows:**
- Cancellation deadline has passed: reject the request.
- Booking belongs to another customer: deny access.
- Booking has already been cancelled: do not create another refund.
- Database operation fails: roll back the transaction.

**Postconditions:**
- The booking is cancelled.
- The associated seats become available.
- Historical records are preserved.
- No duplicate refund is generated.

**Related Business Rules:** BR04, BR36–BR38, BR43–BR44.

**Database Entities:** Bookings, Tickets, ShowtimeSeats, Showtimes, Payments.

**Note:** Only the booking owner may cancel in the MVP.

## 8. UC27 – View Revenue Reports

**Primary Actor:** Admin

**Preconditions:**
- The administrator is authenticated and authorized.

**Main Flow:**
1. The administrator opens the reporting page.
2. The administrator selects a reporting period.
3. The administrator selects daily totals or totals grouped by movie.
4. The system validates the reporting parameters.
5. The system retrieves successful payments and refunds by their respective transaction timestamps within the reporting interval.
6. The system calculates gross revenue, refunds, and net revenue.
7. The system displays the report. For the movie grouping, each row includes its net revenue rank for the selected period. Movies with equal totals share a rank.

**Alternative Flows:**
- Invalid date range: display a validation error.
- No matching transactions: display an empty report or zero revenue.
- Unauthorized request: deny access.

**Postconditions:**
- Revenue statistics are displayed.
- Transaction records remain unchanged.

**Related Business Rules:** BR45, BR46, BR48, BR49, BR58.

**Database Entities:** Payments, Bookings, Showtimes, Movies, Rooms.

## 9. Implementation Notes

- Online and counter bookings must reuse the same transactional booking logic.
- Seat availability displayed in the interface must be revalidated when booking is confirmed.
- Ticket prices must be retrieved from authoritative database records.
- Authentication and authorization must be enforced on the server.
- The application must not rely solely on frontend validation.
- Database transactions must not remain open while waiting for user input.
- Payment processing is simulated internally without an external payment gateway.

## 10. Implementation Dependencies

The procedures must enforce the [finalized MVP database choices](business-rules.md#10-finalized-mvp-database-choices). The [database design](database-design.md) defines their signatures and locking protocol.
