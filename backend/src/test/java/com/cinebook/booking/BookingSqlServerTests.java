package com.cinebook.booking;

import static com.cinebook.booking.BookingDtos.*;
import static org.assertj.core.api.Assertions.*;
import com.cinebook.auth.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@EnabledIfEnvironmentVariable(named="CINEBOOK_BOOKING_SQL_TESTS", matches="true")
class BookingSqlServerTests {
    @Autowired JdbcTemplate sql;
    @Autowired BookingRepository repo;
    @Autowired BookingService service;
    @Autowired ObjectMapper mapper;
    @Autowired WebApplicationContext context;

    @BeforeEach void requireTestDatabase() {
        String database = sql.queryForObject("SELECT DB_NAME()",String.class);
        assertThat(database).matches("CineBook_Test(?:_TV3_[A-Za-z0-9_]+)?");
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void inventoryReflectsSeatActivityPricesAndShowtimeStatus() throws Exception {
        // This test changes only disposable fixtures. Spring rolls back after the test.
        var fixture = sql.queryForMap("""
            SELECT TOP(1) sh.ShowtimeId,sh.VipPrice,sh.StandardPrice FROM dbo.Showtimes sh
            JOIN dbo.ShowtimeSeats ss ON ss.ShowtimeId=sh.ShowtimeId
            JOIN dbo.Seats s ON s.SeatId=ss.SeatId
            WHERE sh.Status='SCHEDULED' AND sh.StartUtc>SYSUTCDATETIME() AND s.IsActive=1 AND NOT EXISTS
                (SELECT 1 FROM dbo.Tickets t WHERE t.ShowtimeId=sh.ShowtimeId)
            GROUP BY sh.ShowtimeId,sh.VipPrice,sh.StandardPrice
            HAVING COUNT(DISTINCT s.SeatTypeId)=2 ORDER BY sh.ShowtimeId
            """);
        int show=(int)fixture.get("ShowtimeId");
        var seats=repo.inventory(show).seats();
        Seat standard=free(seats,"STANDARD"), vip=free(seats,"VIP");
        assertThat(standard.price()).isEqualTo(fixture.get("StandardPrice"));
        assertThat(vip.price()).isEqualTo(fixture.get("VipPrice"));
        sql.update("UPDATE dbo.Seats SET IsActive=0 WHERE SeatId=?",vip.seatId());
        assertThat(repo.inventory(show).seats()).filteredOn(s -> s.seatId()==vip.seatId())
                .hasSize(1).noneMatch(Seat::available);
        sql.update("UPDATE dbo.Showtimes SET Status='CANCELLED' WHERE ShowtimeId=?",show);
        var mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        mvc.perform(get("/api/showtimes/{id}/seats",show)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SHOWTIME_CANCELLED"));
        int missing=sql.queryForObject("SELECT MAX(ShowtimeId)+1 FROM dbo.Showtimes",Integer.class);
        mvc.perform(get("/api/showtimes/{id}/seats",missing)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SHOWTIME_NOT_FOUND"));
    }

    @Test void buyTwoSeatsVerifyLedgerAndRefundHistory() throws Exception {
        int customer = sql.queryForObject("""
            SELECT MIN(u.UserId) FROM dbo.Users u JOIN dbo.UserRoles ur ON ur.UserId=u.UserId
            JOIN dbo.Roles r ON r.RoleId=ur.RoleId WHERE u.IsActive=1 AND r.RoleCode='CUSTOMER'
            """,Integer.class);
        var actor = new CineBookPrincipal(customer,"fixture","unused",true,List.of(Role.CUSTOMER));
        int show = sql.queryForObject("""
            SELECT TOP(1) sh.ShowtimeId FROM dbo.Showtimes sh
            JOIN dbo.ShowtimeSeats ss ON ss.ShowtimeId=sh.ShowtimeId JOIN dbo.Seats s ON s.SeatId=ss.SeatId
            WHERE sh.Status='SCHEDULED' AND sh.StartUtc>DATEADD(hour,1,SYSUTCDATETIME()) AND s.IsActive=1
            AND NOT EXISTS (SELECT 1 FROM dbo.Tickets t WHERE t.SeatId=s.SeatId AND t.ShowtimeId=sh.ShowtimeId AND t.Status='CONFIRMED')
            GROUP BY sh.ShowtimeId HAVING COUNT(DISTINCT s.SeatTypeId)=2 ORDER BY sh.ShowtimeId
            """,Integer.class);
        var inventory=repo.inventory(show).seats();
        assertThat(inventory).extracting(Seat::seatId).doesNotHaveDuplicates();
        Seat standard=free(inventory,"STANDARD"), vip=free(inventory,"VIP");
        var ids=mapper.valueToTree(List.of(standard.seatId(),vip.seatId()));
        var fail=new Request(mapper.valueToTree(show),ids,"FAILURE");
        var success=new Request(fail.showtimeId(),ids,"SUCCESS");
        long[] before=counts();
        assertCode(() -> service.create(actor,fail),400,"PAYMENT_FAILED");
        assertThat(counts()).containsExactly(before);
        var sale=service.create(actor,success);
        assertThat(sale.totalAmount()).isEqualTo(standard.price()+vip.price());
        assertThat(sale.tickets()).extracting(Ticket::price).containsExactlyInAnyOrder(standard.price(),vip.price());
        assertThat(sale.tickets()).extracting(Ticket::ticketId).isSorted();
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM dbo.Bookings WHERE BookingId=? AND CustomerId=? AND StaffId IS NULL",
                Integer.class,sale.bookingId(),customer)).isOne();
        assertCode(() -> service.create(actor,success),409,"SEAT_UNAVAILABLE");
        assertThat(repo.inventory(show).seats()).filteredOn(s->s.seatId()==standard.seatId()).allMatch(s->!s.available());
        var sold=service.detail(actor,sale.bookingId());
        assertThat(service.history(actor,0,20,"").items()).contains(sold.booking());
        assertThat(sold.payments()).hasSize(1);
        assertThat(sold.payments().getFirst().amount()).isEqualTo(sale.totalAmount());
        sql.queryForMap("EXEC dbo.CancelBookingAndRefund ?,?",customer,sale.bookingId());
        var cancelled=service.detail(actor,sale.bookingId());
        assertThat(cancelled.booking().status()).isEqualTo("CANCELLED");
        assertThat(cancelled.payments()).extracting(Posting::amount).containsExactly(sale.totalAmount(),sale.totalAmount());
        assertThat(cancelled.tickets()).isEqualTo(sale.tickets());
        assertThat(repo.inventory(show).seats()).filteredOn(s->s.seatId()==standard.seatId()).hasSize(1).allMatch(Seat::available);
        assertThat(service.history(actor,0,20,"").items()).extracting(Summary::bookingId).contains(sale.bookingId());
        var mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        mvc.perform(get("/api/showtimes/{id}/seats",show)).andExpect(status().isOk());
        String single=mapper.writeValueAsString(new Request(fail.showtimeId(),
                mapper.valueToTree(List.of(standard.seatId())),"SUCCESS"));
        var response=mvc.perform(post("/api/bookings").with(user(actor)).with(csrf())
                .contentType("application/json").content(single)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.tickets.length()").value(1))
                .andExpect(jsonPath("$.totalAmount").value(standard.price())).andReturn();
        int singleId=mapper.readTree(response.getResponse().getContentAsString()).get("bookingId").intValue();
        mvc.perform(get("/api/bookings/{id}",singleId).with(user(actor))).andExpect(status().isOk());
        mvc.perform(get("/api/bookings/me").with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].bookingId").value(singleId));
        sql.queryForMap("EXEC dbo.CancelBookingAndRefund ?,?",customer,singleId);

        int staff=sql.queryForObject("SELECT UserId FROM dbo.Users WHERE Username='staff01'",Integer.class);
        var seller=new CineBookPrincipal(staff,"seller","unused",true,List.of(Role.STAFF));
        var matches=service.customers(0,20,"customer01");
        assertThat(matches.items()).hasSize(1);
        int buyer=matches.items().getFirst().customerId();
        assertThat(service.customers(0,20,"staff01").items()).isEmpty();
        assertThat(service.customers(1,20,"customer01").items()).isEmpty();
        var counter=new CounterRequest(mapper.valueToTree(buyer),fail.showtimeId(),ids,"SUCCESS");
        long[] preCounter=counts();
        assertCode(() -> service.counter(seller,new CounterRequest(counter.customerId(),
                counter.showtimeId(),ids,"FAILURE")),400,"PAYMENT_FAILED");
        assertThat(counts()).containsExactly(preCounter);
        var counterResult=mvc.perform(post("/api/staff/bookings").with(user(seller)).with(csrf())
                .contentType("application/json").content(mapper.writeValueAsString(counter)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.totalAmount").value(sale.totalAmount()))
                .andExpect(jsonPath("$.tickets.length()").value(2)).andReturn();
        int counterId=mapper.readTree(counterResult.getResponse().getContentAsString()).get("bookingId").intValue();
        var listed=service.management(0,20,Integer.toString(counterId)).items();
        assertThat(listed).hasSize(1);
        assertThat(listed.getFirst().customer().customerId()).isEqualTo(buyer);
        assertThat(listed.getFirst().staffId()).isEqualTo(staff);
        var owner=new CineBookPrincipal(buyer,"owner","unused",true,List.of(Role.CUSTOMER));
        int otherId=sql.queryForObject("SELECT UserId FROM dbo.Users WHERE Username='customer02'",Integer.class);
        var other=new CineBookPrincipal(otherId,"other","unused",true,List.of(Role.CUSTOMER));
        mvc.perform(post("/api/bookings/{id}/cancel",counterId).with(user(other)).with(csrf()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        int missing=sql.queryForObject("SELECT MAX(BookingId)+1 FROM dbo.Bookings",Integer.class);
        mvc.perform(post("/api/bookings/{id}/cancel",missing).with(user(owner)).with(csrf()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("BOOKING_NOT_FOUND"));
        int missingCustomer=sql.queryForObject("SELECT MAX(UserId)+1 FROM dbo.Users",Integer.class);
        for (int invalidCustomer : List.of(staff,missingCustomer)) {
            var invalid=new CounterRequest(mapper.valueToTree(invalidCustomer),counter.showtimeId(),ids,"SUCCESS");
            mvc.perform(post("/api/staff/bookings").with(user(seller)).with(csrf())
                    .contentType("application/json").content(mapper.writeValueAsString(invalid)))
                    .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CUSTOMER_NOT_FOUND"));
        }
        mvc.perform(post("/api/bookings/{id}/cancel",counterId).with(user(owner)).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.refundAmount").value(sale.totalAmount()));
        mvc.perform(post("/api/bookings/{id}/cancel",counterId).with(user(owner)).with(csrf()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BOOKING_ALREADY_CANCELLED"));
        assertThat(service.management(0,20,Integer.toString(counterId)).items().getFirst().booking().totalAmount())
                .isEqualTo(sale.totalAmount());
    }

    private long[] counts() {
        return sql.queryForObject("""
            SELECT (SELECT COUNT_BIG(*) FROM dbo.Bookings),(SELECT COUNT_BIG(*) FROM dbo.Tickets),
                   (SELECT COUNT_BIG(*) FROM dbo.Payments)
            """,(r,n)->new long[]{r.getLong(1),r.getLong(2),r.getLong(3)});
    }
    private static Seat free(List<Seat> seats,String type) {
        return seats.stream().filter(s->s.available() && s.seatType().equals(type)).findFirst().orElseThrow();
    }
    private static void assertCode(Runnable operation,int status,String code) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(DataAccessException.class,e->{
            var response=new BookingErrors().database(e);
            assertThat(response.getStatusCode().value()).isEqualTo(status);
            assertThat(response.getBody().code()).isEqualTo(code);
        });
    }
}
