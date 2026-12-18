package com.cinebook.booking;

import static com.cinebook.booking.BookingDtos.*;
import com.cinebook.auth.CineBookPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class BookingController {
    private final BookingService bookings;
    BookingController(BookingService bookings) { this.bookings=bookings; }

    @GetMapping("/showtimes/{id}/seats")
    Inventory inventory(@PathVariable int id) { return bookings.inventory(id); }

    @PostMapping("/bookings")
    @ResponseStatus(HttpStatus.CREATED)
    Confirmation create(@AuthenticationPrincipal CineBookPrincipal actor,@RequestBody Request request) {
        return bookings.create(actor,request);
    }

    @GetMapping("/bookings/me")
    History history(@AuthenticationPrincipal CineBookPrincipal actor,@RequestParam(defaultValue="0") int page,
                    @RequestParam(defaultValue="20") int size,@RequestParam(defaultValue="") String search) {
        return bookings.history(actor,page,size,search);
    }

    @PostMapping("/bookings/{id}/cancel")
    Refund cancel(@AuthenticationPrincipal CineBookPrincipal actor,@PathVariable int id) {
        return bookings.cancel(actor,id);
    }

    @GetMapping("/staff/customers")
    Page<Customer> customers(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,
                             @RequestParam(defaultValue="") String search) {
        return bookings.customers(page,size,search);
    }

    @PostMapping("/staff/bookings")
    @ResponseStatus(HttpStatus.CREATED)
    Confirmation counter(@AuthenticationPrincipal CineBookPrincipal actor,@RequestBody CounterRequest request) {
        return bookings.counter(actor,request);
    }

    @GetMapping("/admin/bookings")
    Page<ManagedBooking> management(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,
                                   @RequestParam(defaultValue="") String search) {
        return bookings.management(page,size,search);
    }

    @GetMapping("/bookings/{id}")
    Detail detail(@AuthenticationPrincipal CineBookPrincipal actor,@PathVariable int id) {
        return bookings.detail(actor,id);
    }
}
