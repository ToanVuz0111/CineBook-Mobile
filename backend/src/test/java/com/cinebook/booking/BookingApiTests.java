package com.cinebook.booking;

import static com.cinebook.booking.BookingDtos.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.cinebook.auth.*;
import com.cinebook.repository.AccountRepository;
import java.sql.SQLException;
import java.util.List;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
class BookingApiTests {
    @Autowired WebApplicationContext context;
    @MockitoBean AccountRepository accounts;
    @MockitoBean BookingRepository repo;
    @MockitoBean PlatformTransactionManager transactions;
    MockMvc mvc;
    static final int CUSTOMER = 72;
    static final String SALE = "{\"showtimeId\":42,\"seatIds\":[7,8],\"paymentOutcome\":\"SUCCESS\",\"customerId\":999,\"price\":0}";
    CineBookPrincipal actor(Role role) {
        return new CineBookPrincipal(CUSTOMER,"buyer","unused",true,List.of(role));
    }
    @BeforeEach void setup() {
        when(accounts.isActive(CUSTOMER)).thenReturn(true);
        mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }
    @Test void inventoryIsPublic() throws Exception {
        when(repo.inventory(42)).thenReturn(new Inventory(42,List.of(new Seat(7,"A","VIP",90000,true))));
        mvc.perform(get("/api/showtimes/42/seats")).andExpect(status().isOk())
            .andExpect(jsonPath("$.seats[0].available").value(true));
    }
    @ParameterizedTest @EnumSource(Role.class)
    void dayFourEndpointsRequireTheContractRole(Role role) throws Exception {
        var auth=user(actor(role));
        mvc.perform(get("/api/staff/customers").with(auth))
            .andExpect(status().is(role==Role.STAFF ? 200 : 403));
        mvc.perform(get("/api/admin/bookings").with(auth))
            .andExpect(status().is(role==Role.CUSTOMER ? 403 : 200));
        mvc.perform(post("/api/staff/bookings").with(auth).with(csrf()).contentType("application/json").content(SALE))
            .andExpect(status().is(role==Role.STAFF ? 201 : 403));
        mvc.perform(post("/api/bookings/42/cancel").with(auth).with(csrf()))
            .andExpect(status().is(role==Role.CUSTOMER ? 200 : 403));
    }
    @Test void dayFourWritesRequireCsrfAndSession() throws Exception {
        for (String path : List.of("/api/bookings/42/cancel","/api/staff/bookings")) {
            var auth=user(actor(path.contains("/staff/") ? Role.STAFF : Role.CUSTOMER));
            mvc.perform(post(path).with(auth)).andExpect(status().isForbidden());
            mvc.perform(post(path).with(auth).with(csrf().useInvalidToken())).andExpect(status().isForbidden());
            mvc.perform(post(path).with(csrf())).andExpect(status().isUnauthorized());
        }
        mvc.perform(get("/api/staff/customers")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/bookings")).andExpect(status().isUnauthorized());
        verifyNoInteractions(repo);
    }
    @Test void successfulPurchaseUsesSessionIdentityAndPreservesTicketOrder() throws Exception {
        when(repo.create(CUSTOMER,42,"[7,8]","SUCCESS")).thenReturn(new Confirmation(9,42,"CONFIRMED",150000,
                List.of(new Ticket(20,"A",60000),new Ticket(21,"B",90000))));
        mvc.perform(post("/api/bookings").with(user(actor(Role.CUSTOMER))).with(csrf()).contentType("application/json").content(SALE))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.totalAmount").value(150000))
            .andExpect(jsonPath("$.tickets[1].ticketId").value(21));
        verify(repo).create(CUSTOMER,42,"[7,8]","SUCCESS");
    }
    @ParameterizedTest @ValueSource(strings={"[]","[0]","[-1]","[7,7]","[null]","[1.5]","[\"1\"]","[2147483648]","null"})
    void rejectsInvalidSeats(String seats) throws Exception {
        mvc.perform(post("/api/bookings").with(user(actor(Role.CUSTOMER))).with(csrf()).contentType("application/json")
            .content(SALE.replace("[7,8]",seats))).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_SEAT_SELECTION"));
        verifyNoInteractions(repo);
    }
    @Test void rejectsInvalidOutcome() throws Exception {
        mvc.perform(post("/api/bookings").with(user(actor(Role.CUSTOMER))).with(csrf()).contentType("application/json")
            .content(SALE.replace("SUCCESS","OTHER"))).andExpect(status().isBadRequest());
        verifyNoInteractions(repo);
    }
    @ParameterizedTest @CsvSource({"51007,404,SHOWTIME_NOT_FOUND","51009,409,SHOWTIME_STARTED","51010,409,SHOWTIME_CANCELLED",
        "51011,400,INVALID_SEAT_SELECTION","51012,409,SEAT_UNAVAILABLE","51013,400,PAYMENT_FAILED",
        "51014,404,BOOKING_NOT_FOUND",
        "51099,503,SERVICE_UNAVAILABLE","2627,500,INTERNAL_ERROR"})
    void translatesWrappedSqlErrors(int number,int expected,String code) throws Exception {
        when(repo.create(anyInt(),anyInt(),anyString(),anyString())).thenThrow(new DataAccessResourceFailureException(
                "Internal details",new SQLException("Driver details","S0001",number)));
        mvc.perform(post("/api/bookings").with(user(actor(Role.CUSTOMER))).with(csrf()).contentType("application/json").content(SALE))
            .andExpect(status().is(expected)).andExpect(jsonPath("$.code").value(code));
    }
    @Test void checksSessionCsrfAndAccountActivity() throws Exception {
        var customer=user(actor(Role.CUSTOMER));
        mvc.perform(post("/api/bookings").with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/bookings").with(customer)).andExpect(status().isForbidden());
        mvc.perform(post("/api/bookings").with(customer).with(csrf().useInvalidToken())).andExpect(status().isForbidden());
        mvc.perform(get("/api/bookings/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/bookings/9")).andExpect(status().isUnauthorized());
        when(accounts.isActive(CUSTOMER)).thenReturn(false);
        mvc.perform(post("/api/bookings").with(customer).with(csrf())).andExpect(status().isUnauthorized());
        verifyNoInteractions(repo);
    }
    @ParameterizedTest @EnumSource(value=Role.class,names={"STAFF","ADMIN"})
    void managementCanReadDetailsOnly(Role role) throws Exception {
        var manager=user(actor(role));
        mvc.perform(post("/api/bookings").with(manager).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(get("/api/bookings/me").with(manager)).andExpect(status().isForbidden());
        when(repo.header(9)).thenReturn(new BookingRepository.Owned(CUSTOMER+1,null));
        mvc.perform(get("/api/bookings/9").with(manager)).andExpect(status().isOk());
    }
    @Test void historyAlwaysUsesAuthenticatedCustomerAndBoundsPagination() throws Exception {
        var customer=user(actor(Role.CUSTOMER));
        when(repo.history(CUSTOMER,0,20,"")).thenReturn(new History(List.of(),0,20,0,0));
        mvc.perform(get("/api/bookings/me?customerId=999").with(customer)).andExpect(status().isOk())
            .andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get("/api/bookings/me?size=101").with(customer)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/bookings/me?page=-1").with(customer)).andExpect(status().isBadRequest());
    }
    @Test void checksOwnerBeforeReadingPrivateDetails() throws Exception {
        var customer=user(actor(Role.CUSTOMER));
        when(repo.header(9)).thenReturn(new BookingRepository.Owned(CUSTOMER+1,null));
        mvc.perform(get("/api/bookings/9").with(customer)).andExpect(status().isForbidden());
        verify(repo,never()).tickets(anyInt());
        when(repo.header(9)).thenReturn(new BookingRepository.Owned(CUSTOMER,null));
        mvc.perform(get("/api/bookings/9").with(customer)).andExpect(status().isOk());
        when(repo.header(9)).thenThrow(new BookingErrors.Failure(404,"BOOKING_NOT_FOUND"));
        mvc.perform(get("/api/bookings/9").with(customer)).andExpect(status().isNotFound());
    }
}
