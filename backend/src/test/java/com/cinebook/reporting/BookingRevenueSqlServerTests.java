package com.cinebook.reporting;

import com.cinebook.repository.AccountRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "CINEBOOK_RECON_TESTS", matches = "true")
class BookingRevenueSqlServerTests {
    @Autowired WebApplicationContext context;
    @Autowired AccountRepository accounts;
    @Autowired JdbcClient sql;
    @Autowired ObjectMapper mapper;
    MockMvc mvc;

    JsonNode postAs(String login, String path, Object body, int expected) throws Exception {
        var response = mvc.perform(post(path).with(user(accounts.loadUserByUsername(login))).with(csrf())
                .contentType("application/json").content(mapper.writeValueAsString(body)))
                .andExpect(status().is(expected)).andReturn().getResponse();
        return mapper.readTree(response.getContentAsByteArray());
    }

    JsonNode report(String kind, String date) throws Exception {
        var response = mvc.perform(get("/api/reports/revenue/" + kind).param("from", date).param("to", date)
                .with(user(accounts.loadUserByUsername("admin")))).andExpect(status().isOk())
                .andReturn().getResponse();
        return mapper.readTree(response.getContentAsByteArray());
    }

    @Test
    void reconcileOnlineCounterRefundAndFailedPayment() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        assertThat(sql.sql("SELECT DB_NAME()").query(String.class).single()).matches("CineBook_TV4_Recon_[A-Za-z0-9_]+");
        assertThat(sql.sql("SELECT COUNT(*) FROM dbo.Bookings").query(Integer.class).single()).isZero();
        var date = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).toString();
        int show = sql.sql("SELECT MIN(ShowtimeId) FROM dbo.Showtimes WHERE Status='SCHEDULED' AND StartUtc>DATEADD(hour,1,SYSUTCDATETIME())")
                .query(Integer.class).single();
        var seats = sql.sql("SELECT TOP(4) SeatId FROM dbo.ShowtimeSeats WHERE ShowtimeId=? ORDER BY SeatId")
                .param(show).query(Integer.class).list();
        assertThat(seats).hasSize(4);
        var single = postAs("customer01", "/api/bookings", Map.of("showtimeId", show, "seatIds", seats.subList(0,1),
                "paymentOutcome", "SUCCESS"), 201);
        var counter = postAs("staff01", "/api/staff/bookings", Map.of("showtimeId", show, "seatIds", seats.subList(1,3),
                "customerId", accounts.loadUserByUsername("customer01").userId(), "paymentOutcome", "SUCCESS"), 201);
        postAs("customer01", "/api/bookings/" + single.get("bookingId").asInt() + "/cancel", Map.of(), 200);
        long onlineAmount = single.get("totalAmount").asLong();
        long counterAmount = counter.get("totalAmount").asLong();
        var amounts = sql.sql("SELECT Amount FROM dbo.Payments ORDER BY PaymentId").query(Long.class).list();
        assertThat(amounts).containsExactly(onlineAmount, counterAmount, onlineAmount);
        assertThat(sql.sql("SELECT PaymentType FROM dbo.Payments ORDER BY PaymentId").query(String.class).list())
                .containsExactly("PAYMENT", "PAYMENT", "REFUND");
        var daily = report("daily", date);
        var movies = report("movies", date);
        for (var result : List.of(daily, movies)) {
            assertThat(result.get("grossRevenue").asLong()).isEqualTo(onlineAmount + counterAmount);
            assertThat(result.get("refundAmount").asLong()).isEqualTo(onlineAmount);
            assertThat(result.get("netRevenue").asLong()).isEqualTo(counterAmount);
            assertThat(result.get("items").size()).isOne();
            assertThat(result.get("items").get(0).get("netRevenue").asLong()).isEqualTo(counterAmount);
        }
        var postings = sql.sql("SELECT * FROM dbo.Payments ORDER BY PaymentId").query().listOfRows();
        var failure = postAs("customer01", "/api/bookings", Map.of("showtimeId", show, "seatIds", seats.subList(3,4),
                "paymentOutcome", "FAILURE"), 400);
        assertThat(failure.get("code").asString()).isEqualTo("PAYMENT_FAILED");
        assertThat(sql.sql("SELECT COUNT(*) FROM dbo.Bookings").query(Integer.class).single()).isEqualTo(2);
        assertThat(sql.sql("SELECT COUNT(*) FROM dbo.Tickets").query(Integer.class).single()).isEqualTo(3);
        assertThat(sql.sql("SELECT * FROM dbo.Payments ORDER BY PaymentId").query().listOfRows()).isEqualTo(postings);
        assertThat(report("daily", date)).isEqualTo(daily);
        assertThat(report("movies", date)).isEqualTo(movies);
    }
}
