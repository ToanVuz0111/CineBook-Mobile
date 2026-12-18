package com.cinebook.cinema;

import com.cinebook.auth.CineBookPrincipal;
import com.cinebook.auth.Role;
import com.cinebook.repository.AccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class RoomApiTests {
    @Autowired WebApplicationContext context;
    @MockitoBean RoomRepository rooms;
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
    void adminAndStaffCanListRoomsAndRoomSeatsWhileCustomerIsForbidden() throws Exception {
        when(rooms.findAllRooms()).thenReturn(List.of(
                new RoomRepository.RoomRow(1, "ROOM-01", true, 40),
                new RoomRepository.RoomRow(2, "ROOM-02", true, 40)));
        when(rooms.findRoomById(1)).thenReturn(Optional.of(new RoomRepository.RoomRow(1, "ROOM-01", true, 2)));
        when(rooms.findSeatsByRoomId(1)).thenReturn(List.of(
                new CinemaDtos.SeatResponse(1, 1, "A01", "STANDARD", "ACTIVE"),
                new CinemaDtos.SeatResponse(2, 1, "C01", "VIP", "ACTIVE")));

        var staff = asRole(2, "staff01", Role.STAFF);
        var customer = asRole(3, "customer01", Role.CUSTOMER);

        mvc.perform(get("/api/rooms").with(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].roomCode").value("ROOM-01"))
                .andExpect(jsonPath("$[0].seatCount").value(40));

        mvc.perform(get("/api/rooms/1/seats").with(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roomCode").value("ROOM-01"))
                .andExpect(jsonPath("$.seats[0].seatType").value("STANDARD"))
                .andExpect(jsonPath("$.seats[1].seatType").value("VIP"));

        mvc.perform(get("/api/rooms").with(customer)).andExpect(status().isForbidden());
        mvc.perform(get("/api/rooms/1/seats").with(customer)).andExpect(status().isForbidden());
        mvc.perform(get("/api/rooms")).andExpect(status().isUnauthorized());
    }

    @Test
    void adminCreatesRoomAndRejectsDuplicateRoomCode() throws Exception {
        var admin = asRole(1, "admin", Role.ADMIN);
        var staff = asRole(2, "staff01", Role.STAFF);

        when(rooms.insertRoom("ROOM-04")).thenReturn(4);
        mvc.perform(post("/api/rooms").with(admin).with(csrf())
                        .contentType("application/json").content("{\"roomCode\":\" ROOM-04 \"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.roomId").value(4))
                .andExpect(jsonPath("$.roomCode").value("ROOM-04"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.seatCount").value(0));
        verify(connection).commit();

        when(rooms.insertRoom("ROOM-01")).thenThrow(new DuplicateKeyException("UQ_Rooms_RoomCode"));
        mvc.perform(post("/api/rooms").with(admin).with(csrf())
                        .contentType("application/json").content("{\"roomCode\":\"ROOM-01\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROOM_CODE_ALREADY_EXISTS"));
        verify(connection).rollback();

        mvc.perform(post("/api/rooms").with(staff).with(csrf())
                        .contentType("application/json").content("{\"roomCode\":\"ROOM-05\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminAddsStandardAndVipSeatsAtomically() throws Exception {
        var admin = asRole(1, "admin", Role.ADMIN);
        when(rooms.findRoomById(1)).thenReturn(Optional.of(new RoomRepository.RoomRow(1, "ROOM-01", true, 40)));
        when(rooms.findSeatTypeIdsByCode()).thenReturn(Map.of("STANDARD", 1, "VIP", 2));
        when(rooms.insertSeat(1, "E01", 1)).thenReturn(121);
        when(rooms.insertSeat(1, "E02", 2)).thenReturn(122);

        String body = """
                {"seats":[{"seatCode":" E01 ","seatType":"STANDARD"},{"seatCode":"E02","seatType":"VIP"}]}
                """;
        mvc.perform(post("/api/rooms/1/seats").with(admin).with(csrf())
                        .contentType("application/json").content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.roomId").value(1))
                .andExpect(jsonPath("$.addedSeats.length()").value(2))
                .andExpect(jsonPath("$.addedSeats[0].seatCode").value("E01"))
                .andExpect(jsonPath("$.addedSeats[0].seatType").value("STANDARD"))
                .andExpect(jsonPath("$.addedSeats[1].seatCode").value("E02"))
                .andExpect(jsonPath("$.addedSeats[1].seatType").value("VIP"));
        verify(connection).commit();
    }

    @Test
    void addSeatsRejectsDuplicatesInvalidTypesMissingRoomAndRollsBackDbConflict() throws Exception {
        var admin = asRole(1, "admin", Role.ADMIN);
        var staff = asRole(2, "staff01", Role.STAFF);
        when(rooms.findRoomById(1)).thenReturn(Optional.of(new RoomRepository.RoomRow(1, "ROOM-01", true, 40)));
        when(rooms.findRoomById(999)).thenReturn(Optional.empty());
        when(rooms.findSeatTypeIdsByCode()).thenReturn(Map.of("STANDARD", 1, "VIP", 2));

        mvc.perform(post("/api/rooms/999/seats").with(admin).with(csrf())
                        .contentType("application/json")
                        .content("{\"seats\":[{\"seatCode\":\"A01\",\"seatType\":\"STANDARD\"}]}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROOM_NOT_FOUND"));

        mvc.perform(post("/api/rooms/1/seats").with(admin).with(csrf())
                        .contentType("application/json")
                        .content("{\"seats\":[{\"seatCode\":\"E01\",\"seatType\":\"DELUXE\"}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mvc.perform(post("/api/rooms/1/seats").with(admin).with(csrf())
                        .contentType("application/json")
                        .content("{\"seats\":[{\"seatCode\":\"E01\",\"seatType\":\"STANDARD\"},{\"seatCode\":\"e01\",\"seatType\":\"VIP\"}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        when(rooms.insertSeat(1, "E01", 1)).thenReturn(121);
        when(rooms.insertSeat(1, "A01", 1)).thenThrow(new DuplicateKeyException("UQ_Seats_RoomId_SeatCode"));
        mvc.perform(post("/api/rooms/1/seats").with(admin).with(csrf())
                        .contentType("application/json")
                        .content("{\"seats\":[{\"seatCode\":\"E01\",\"seatType\":\"STANDARD\"},{\"seatCode\":\"A01\",\"seatType\":\"STANDARD\"}]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEAT_CODE_ALREADY_EXISTS"));
        verify(connection, atLeastOnce()).rollback();

        mvc.perform(post("/api/rooms/1/seats").with(staff).with(csrf())
                        .contentType("application/json")
                        .content("{\"seats\":[{\"seatCode\":\"E03\",\"seatType\":\"STANDARD\"}]}"))
                .andExpect(status().isForbidden());
    }
}
