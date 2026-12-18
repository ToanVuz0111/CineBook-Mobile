package com.cinebook.booking;

import static com.cinebook.booking.BookingDtos.*;
import com.cinebook.auth.*;
import java.util.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
class BookingService {
    private final BookingRepository repo;
    private final ObjectMapper mapper;
    BookingService(BookingRepository repo,ObjectMapper mapper) { this.repo=repo; this.mapper=mapper; }

    private static boolean positive(JsonNode value) {
        return value!=null && value.isIntegralNumber() && value.canConvertToInt() && value.intValue()>0;
    }
    Inventory inventory(int id) {
        if (id<=0) throw BookingErrors.invalid();
        return repo.inventory(id);
    }
    Confirmation create(CineBookPrincipal actor,Request request) {
        String seats = validatedSeats(request);
        return repo.create(actor.userId(),request.showtimeId().intValue(),seats,request.paymentOutcome());
    }
    Confirmation counter(CineBookPrincipal actor,CounterRequest input) {
        if (!positive(input.customerId())) throw BookingErrors.invalid();
        Request request = new Request(input.showtimeId(),input.seatIds(),input.paymentOutcome());
        String seats = validatedSeats(request);
        return repo.create(actor.userId(),input.customerId().intValue(),true,input.showtimeId().intValue(),seats,input.paymentOutcome());
    }
    private String validatedSeats(Request request) {
        if (!positive(request.showtimeId()) || !("SUCCESS".equals(request.paymentOutcome()) ||
                "FAILURE".equals(request.paymentOutcome()))) throw BookingErrors.invalid();
        var invalidSeats = new BookingErrors.Failure(400,"INVALID_SEAT_SELECTION");
        if (request.seatIds()==null || !request.seatIds().isArray() || request.seatIds().isEmpty()) throw invalidSeats;
        Set<Integer> seats = new LinkedHashSet<>();
        for (JsonNode seat : request.seatIds()) if (!positive(seat) || !seats.add(seat.intValue())) throw invalidSeats;
        return mapper.writeValueAsString(seats);
    }
    @Transactional(readOnly=true,isolation=Isolation.SERIALIZABLE)
    public History history(CineBookPrincipal actor,int page,int size,String search) {
        return repo.history(actor.userId(),page,size,keyword(page,size,search));
    }
    private String keyword(int page,int size,String search) {
        String keyword = search == null ? "" : search.trim();
        if (page<0 || size<1 || size>100 || keyword.length()>200) throw BookingErrors.invalid();
        return keyword;
    }
    Refund cancel(CineBookPrincipal actor,int id) {
        if (id<=0) throw BookingErrors.invalid();
        return repo.cancel(actor.userId(),id);
    }
    @Transactional(readOnly=true,isolation=Isolation.SERIALIZABLE)
    public Page<Customer> customers(int page,int size,String search) {
        return repo.customers(page,size,keyword(page,size,search));
    }
    @Transactional(readOnly=true,isolation=Isolation.SERIALIZABLE)
    public Page<ManagedBooking> management(int page,int size,String search) {
        return repo.management(page,size,keyword(page,size,search));
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Detail detail(CineBookPrincipal actor,int id) {
        if (id<=0) throw BookingErrors.invalid();
        var header=repo.header(id);
        if (header.owner()!=actor.userId() && !actor.roles().contains(Role.ADMIN) && !actor.roles().contains(Role.STAFF))
            throw new BookingErrors.Failure(403,"ACCESS_DENIED");
        return new Detail(header.summary(),repo.tickets(id),repo.postings(id));
    }
}
