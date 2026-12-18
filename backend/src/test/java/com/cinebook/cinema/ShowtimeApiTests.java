package com.cinebook.cinema;

import com.cinebook.auth.CineBookPrincipal;
import com.cinebook.auth.Role;
import com.cinebook.repository.AccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import javax.sql.DataSource;
import java.sql.Connection;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class ShowtimeApiTests {
    @Autowired WebApplicationContext context;
    @MockitoBean ShowtimeRepository showtimes;
    @MockitoBean AccountRepository accounts;
    @MockitoBean DataSource dataSource;
    Connection connection;
    MockMvc mvc;

    @BeforeEach
    void setup() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        connection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        when(accounts.isActive(anyInt())).thenReturn(true);
    }

    private RequestPostProcessor asRole(int userId, String username, Role role) {
        var principal = new CineBookPrincipal(userId, username, "hash", true, List.of(role));
        return authentication(UsernamePasswordAuthenticationToken.authenticated(
                principal, null, principal.getAuthorities()));
    }

    @Test
    void publicListShowtimesConvertsLocalDateToUtcIntervalAndFormatsOffsetOutput() throws Exception {
        var row = new ShowtimeRepository.ShowtimeRow(
                501, 1, 2,
                LocalDateTime.of(2026, 12, 20, 12, 0),
                LocalDateTime.of(2026, 12, 20, 14, 49),
                75000L, 110000L, "SCHEDULED");

        /* 2026-12-20 in Asia/Ho_Chi_Minh = [2026-12-19T17:00, 2026-12-20T17:00) UTC */
        when(showtimes.findShowtimes(
                1, null,
                LocalDateTime.of(2026, 12, 19, 17, 0),
                LocalDateTime.of(2026, 12, 20, 17, 0),
                "SCHEDULED")).thenReturn(List.of(row));

        mvc.perform(get("/api/showtimes").param("movieId", "1").param("date", "2026-12-20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].showtimeId").value(501))
                .andExpect(jsonPath("$[0].movieId").value(1))
                .andExpect(jsonPath("$[0].roomId").value(2))
                .andExpect(jsonPath("$[0].startTime").value("2026-12-20T19:00:00+07:00"))
                .andExpect(jsonPath("$[0].endTime").value("2026-12-20T21:49:00+07:00"))
                .andExpect(jsonPath("$[0].standardPrice").value(75000))
                .andExpect(jsonPath("$[0].vipPrice").value(110000))
                .andExpect(jsonPath("$[0].status").value("SCHEDULED"));

        when(showtimes.findShowtimes(null, 2, null, null, null)).thenReturn(List.of(row));
        mvc.perform(get("/api/showtimes").param("roomId", "2").param("status", "ALL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void rejectsInvalidShowtimeQueryFiltersAndReturnsNotFoundOnDetail() throws Exception {
        mvc.perform(get("/api/showtimes").param("date", "20-12-2026"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mvc.perform(get("/api/showtimes").param("movieId", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mvc.perform(get("/api/showtimes").param("status", "ENDED"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        for (String outOfRangeDate : List.of("0001-01-01", "+10000-01-01")) {
            mvc.perform(get("/api/showtimes").param("date", outOfRangeDate))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }

        String outOfRangeStart = """
                {
                  "movieId": 1,
                  "roomId": 2,
                  "startTime": "9999-12-31T23:55:00+00:00",
                  "standardPrice": 75000,
                  "vipPrice": 110000
                }
                """;
        mvc.perform(post("/api/showtimes").with(asRole(1, "admin", Role.ADMIN)).with(csrf())
                        .contentType("application/json").content(outOfRangeStart))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        verify(showtimes, never()).findShowtimes(any(), any(), any(), any(), any());
        verify(showtimes, never()).createShowtime(anyInt(), anyInt(), anyInt(), any(), anyLong(), anyLong());

        when(showtimes.findShowtimeById(999)).thenReturn(Optional.empty());
        mvc.perform(get("/api/showtimes/999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SHOWTIME_NOT_FOUND"));
    }

    @Test
    void adminAndStaffCreateShowtimeWithoutOuterSpringTransaction() throws Exception {
        var created = new ShowtimeRepository.ShowtimeRow(
                501, 1, 2,
                LocalDateTime.of(2026, 12, 20, 12, 0),
                LocalDateTime.of(2026, 12, 20, 14, 49),
                75000L, 110000L, "SCHEDULED");

        when(showtimes.createShowtime(
                2, 1, 2,
                LocalDateTime.of(2026, 12, 20, 12, 0),
                75000L, 110000L)).thenReturn(created);

        String body = """
                {
                  "movieId": 1,
                  "roomId": 2,
                  "startTime": "2026-12-20T19:00:00+07:00",
                  "standardPrice": 75000,
                  "vipPrice": 110000
                }
                """;
        mvc.perform(post("/api/showtimes").with(asRole(2, "staff01", Role.STAFF)).with(csrf())
                        .contentType("application/json").content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.showtimeId").value(501))
                .andExpect(jsonPath("$.startTime").value("2026-12-20T19:00:00+07:00"))
                .andExpect(jsonPath("$.endTime").value("2026-12-20T21:49:00+07:00"))
                .andExpect(jsonPath("$.status").value("SCHEDULED"));

        /* Stored procedure owns the transaction; Spring must not open an outer JDBC transaction. */
        verifyNoInteractions(dataSource);
    }

    @Test
    void updateAndCancelShowtimeReturnContractResponsesAndMapErrors() throws Exception {
        var admin = asRole(1, "admin", Role.ADMIN);
        var updated = new ShowtimeRepository.ShowtimeRow(
                501, 1, 3,
                LocalDateTime.of(2026, 12, 21, 13, 0),
                LocalDateTime.of(2026, 12, 21, 15, 49),
                80000L, 120000L, "SCHEDULED");

        when(showtimes.updateShowtime(
                1, 501, 1, 3,
                LocalDateTime.of(2026, 12, 21, 13, 0),
                80000L, 120000L)).thenReturn(updated);

        String body = """
                {
                  "movieId": 1,
                  "roomId": 3,
                  "startTime": "2026-12-21T20:00:00+07:00",
                  "standardPrice": 80000,
                  "vipPrice": 120000
                }
                """;
        mvc.perform(put("/api/showtimes/501").with(admin).with(csrf())
                        .contentType("application/json").content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roomId").value(3))
                .andExpect(jsonPath("$.startTime").value("2026-12-21T20:00:00+07:00"))
                .andExpect(jsonPath("$.vipPrice").value(120000));

        when(showtimes.cancelShowtime(1, 501))
                .thenReturn(new ShowtimeDtos.ShowtimeCancelResponse(501, "CANCELLED"));
        mvc.perform(post("/api/showtimes/501/cancel").with(admin).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.showtimeId").value(501))
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        when(showtimes.cancelShowtime(1, 501))
                .thenThrow(CinemaErrors.conflict("SHOWTIME_CONFLICT", "Cannot cancel."));
        mvc.perform(post("/api/showtimes/501/cancel").with(admin).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SHOWTIME_CONFLICT"));

        when(showtimes.createShowtime(anyInt(), anyInt(), anyInt(), any(), anyLong(), anyLong()))
                .thenThrow(new DataAccessResourceFailureException("db down"));
        mvc.perform(post("/api/showtimes").with(admin).with(csrf())
                        .contentType("application/json").content(body))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
    }

    @Test
    void enforcesRolesCsrfAndPriceValidationOnShowtimeWrites() throws Exception {
        var admin = asRole(1, "admin", Role.ADMIN);
        var customer = asRole(3, "customer01", Role.CUSTOMER);

        String validBody = """
                {
                  "movieId": 1,
                  "roomId": 2,
                  "startTime": "2026-12-20T19:00:00+07:00",
                  "standardPrice": 75000,
                  "vipPrice": 110000
                }
                """;
        String badPrice = """
                {
                  "movieId": 1,
                  "roomId": 2,
                  "startTime": "2026-12-20T19:00:00+07:00",
                  "standardPrice": 0,
                  "vipPrice": 110000
                }
                """;

        mvc.perform(post("/api/showtimes").with(admin).with(csrf())
                        .contentType("application/json").content(badPrice))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PRICE"));
        verifyNoInteractions(showtimes);

        mvc.perform(post("/api/showtimes").with(customer).with(csrf())
                        .contentType("application/json").content(validBody))
                .andExpect(status().isForbidden());

        mvc.perform(put("/api/showtimes/1").with(customer).with(csrf())
                        .contentType("application/json").content(validBody))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/showtimes/1/cancel").with(customer).with(csrf()))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/showtimes").with(admin)
                        .contentType("application/json").content(validBody))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/showtimes").with(csrf())
                        .contentType("application/json").content(validBody))
                .andExpect(status().isUnauthorized());
    }
}
