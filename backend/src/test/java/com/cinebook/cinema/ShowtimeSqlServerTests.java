package com.cinebook.cinema;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "CINEBOOK_SQL_TESTS", matches = "true")
class ShowtimeSqlServerTests {
    @Autowired ShowtimeService showtimeService;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void requireTestDatabase() {
        String database = jdbc.queryForObject("SELECT DB_NAME()", String.class);
        assertThat(database).matches("CineBook_Test(?:_[A-Za-z0-9_]+)?");
    }

    @Test
    void createUpdateGapRoomMoveCancelAndErrorMappingAgainstSqlServer() {
        int adminId = jdbc.queryForObject("SELECT UserId FROM dbo.Users WHERE Username = N'admin'", Integer.class);
        int staffId = jdbc.queryForObject("SELECT UserId FROM dbo.Users WHERE Username = N'staff01'", Integer.class);
        int custId = jdbc.queryForObject("SELECT UserId FROM dbo.Users WHERE Username = N'customer01'", Integer.class);
        int movieId = jdbc.queryForObject("SELECT MovieId FROM dbo.Movies WHERE Title = N'Inside Out 2'", Integer.class); /* 96m */
        int room1Id = jdbc.queryForObject("SELECT RoomId FROM dbo.Rooms WHERE RoomCode = N'ROOM-01'", Integer.class);
        int room2Id = jdbc.queryForObject("SELECT RoomId FROM dbo.Rooms WHERE RoomCode = N'ROOM-02'", Integer.class);

        LocalDate testDay = LocalDate.now(ShowtimeService.CINEMA_ZONE).plusDays(45);
        OffsetDateTime slot1 = testDay.atTime(19, 0).atOffset(ZoneOffset.ofHours(7));
        List<Integer> createdIds = new ArrayList<>();

        try {
            /* 1. Unauthorized CUSTOMER actor rejected with 403 ACCESS_DENIED (51001) */
            assertThatThrownBy(() -> showtimeService.createShowtime(
                    custId, new ShowtimeDtos.ShowtimeWriteRequest(movieId, room1Id, slot1, 70000L, 100000L)))
                    .isInstanceOfSatisfying(CinemaErrors.CinemaException.class, ex -> {
                        assertThat(ex.status()).isEqualTo(HttpStatus.FORBIDDEN);
                        assertThat(ex.code()).isEqualTo("ACCESS_DENIED");
                    });

            /* 2. Create valid showtime as STAFF -> EndUtc = +96m and active ShowtimeSeats populated */
            var st1 = showtimeService.createShowtime(
                    staffId, new ShowtimeDtos.ShowtimeWriteRequest(movieId, room1Id, slot1, 70000L, 100000L));
            createdIds.add(st1.showtimeId());
            assertThat(st1.status()).isEqualTo("SCHEDULED");
            assertThat(st1.startTime()).isEqualTo(slot1);
            assertThat(st1.endTime()).isEqualTo(slot1.plusMinutes(96));

            Integer seatCount = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.ShowtimeSeats WHERE ShowtimeId = ? AND RoomId = ?",
                    Integer.class, st1.showtimeId(), room1Id);
            assertThat(seatCount).isEqualTo(40);

            /* 3. List by movieId + local Vietnam date finds st1 */
            var listed = showtimeService.listShowtimes(movieId, null, testDay.toString(), "SCHEDULED");
            assertThat(listed).extracting(ShowtimeDtos.ShowtimeResponse::showtimeId).contains(st1.showtimeId());

            /* 4. 14-minute cleaning gap rejected with 409 SHOWTIME_CONFLICT (51006) */
            OffsetDateTime gap14 = st1.endTime().plusMinutes(14);
            assertThatThrownBy(() -> showtimeService.createShowtime(
                    adminId, new ShowtimeDtos.ShowtimeWriteRequest(movieId, room1Id, gap14, 70000L, 100000L)))
                    .isInstanceOfSatisfying(CinemaErrors.CinemaException.class, ex -> {
                        assertThat(ex.status()).isEqualTo(HttpStatus.CONFLICT);
                        assertThat(ex.code()).isEqualTo("SHOWTIME_CONFLICT");
                    });

            /* 5. Exact 15-minute cleaning gap accepted */
            OffsetDateTime gap15 = st1.endTime().plusMinutes(15);
            var st2 = showtimeService.createShowtime(
                    adminId, new ShowtimeDtos.ShowtimeWriteRequest(movieId, room1Id, gap15, 75000L, 105000L));
            createdIds.add(st2.showtimeId());
            assertThat(st2.startTime()).isEqualTo(gap15);

            /* 6. Update st2 moving to ROOM-02 rebuilds ShowtimeSeats */
            var updated2 = showtimeService.updateShowtime(
                    adminId, st2.showtimeId(),
                    new ShowtimeDtos.ShowtimeWriteRequest(movieId, room2Id, gap15, 85000L, 120000L));
            assertThat(updated2.roomId()).isEqualTo(room2Id);
            assertThat(updated2.standardPrice()).isEqualTo(85000L);
            Integer movedSeats = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.ShowtimeSeats WHERE ShowtimeId = ? AND RoomId = ?",
                    Integer.class, st2.showtimeId(), room2Id);
            assertThat(movedSeats).isEqualTo(40);

            /* 7. Cancel st2 -> CANCELLED; repeat cancel & update return 409 SHOWTIME_CONFLICT */
            var cancelled2 = showtimeService.cancelShowtime(staffId, st2.showtimeId());
            assertThat(cancelled2.status()).isEqualTo("CANCELLED");

            assertThatThrownBy(() -> showtimeService.cancelShowtime(adminId, st2.showtimeId()))
                    .isInstanceOfSatisfying(CinemaErrors.CinemaException.class, ex ->
                            assertThat(ex.code()).isEqualTo("SHOWTIME_CONFLICT"));
            assertThatThrownBy(() -> showtimeService.updateShowtime(
                    adminId, st2.showtimeId(),
                    new ShowtimeDtos.ShowtimeWriteRequest(movieId, room2Id, gap15, 85000L, 120000L)))
                    .isInstanceOfSatisfying(CinemaErrors.CinemaException.class, ex ->
                            assertThat(ex.code()).isEqualTo("SHOWTIME_CONFLICT"));

            /* 8. Missing movie / room / showtime error code mapping */
            assertThatThrownBy(() -> showtimeService.createShowtime(
                    adminId, new ShowtimeDtos.ShowtimeWriteRequest(999999, room1Id, slot1.plusDays(1), 70000L, 100000L)))
                    .isInstanceOfSatisfying(CinemaErrors.CinemaException.class, ex ->
                            assertThat(ex.code()).isEqualTo("INVALID_MOVIE"));

            assertThatThrownBy(() -> showtimeService.createShowtime(
                    adminId, new ShowtimeDtos.ShowtimeWriteRequest(movieId, 999999, slot1.plusDays(1), 70000L, 100000L)))
                    .isInstanceOfSatisfying(CinemaErrors.CinemaException.class, ex ->
                            assertThat(ex.code()).isEqualTo("INVALID_ROOM"));

            assertThatThrownBy(() -> showtimeService.cancelShowtime(adminId, 999999))
                    .isInstanceOfSatisfying(CinemaErrors.CinemaException.class, ex -> {
                        assertThat(ex.status()).isEqualTo(HttpStatus.NOT_FOUND);
                        assertThat(ex.code()).isEqualTo("SHOWTIME_NOT_FOUND");
                    });
        } finally {
            for (Integer id : createdIds) {
                jdbc.update("DELETE FROM dbo.ShowtimeSeats WHERE ShowtimeId = ?", id);
                jdbc.update("DELETE FROM dbo.Showtimes WHERE ShowtimeId = ?", id);
            }
        }
    }

    @Test
    void concurrentCreateShowtimeForSameRoomAllowsExactlyOneCommit() throws Exception {
        int adminId = jdbc.queryForObject("SELECT UserId FROM dbo.Users WHERE Username = N'admin'", Integer.class);
        int staffId = jdbc.queryForObject("SELECT UserId FROM dbo.Users WHERE Username = N'staff01'", Integer.class);
        int movieId = jdbc.queryForObject("SELECT MovieId FROM dbo.Movies WHERE Title = N'Inside Out 2'", Integer.class);
        int room3Id = jdbc.queryForObject("SELECT RoomId FROM dbo.Rooms WHERE RoomCode = N'ROOM-03'", Integer.class);

        OffsetDateTime raceSlot = LocalDate.now(ShowtimeService.CINEMA_ZONE)
                .plusDays(55)
                .atTime(20, 0)
                .atOffset(ZoneOffset.ofHours(7));

        var latch = new CountDownLatch(1);
        List<Integer> winnerIds = new ArrayList<>();
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<String> attemptAdmin = () -> runRace(adminId, movieId, room3Id, raceSlot, 70000L, 100000L, latch, winnerIds);
            Callable<String> attemptStaff = () -> runRace(staffId, movieId, room3Id, raceSlot, 75000L, 105000L, latch, winnerIds);
            var f1 = pool.submit(attemptAdmin);
            var f2 = pool.submit(attemptStaff);
            latch.countDown();
            assertThat(List.of(f1.get(), f2.get())).containsExactlyInAnyOrder("created", "conflict");
            assertThat(winnerIds).hasSize(1);
        } finally {
            for (Integer id : winnerIds) {
                jdbc.update("DELETE FROM dbo.ShowtimeSeats WHERE ShowtimeId = ?", id);
                jdbc.update("DELETE FROM dbo.Showtimes WHERE ShowtimeId = ?", id);
            }
        }
    }

    private String runRace(
            int actorId, int movieId, int roomId, OffsetDateTime startTime,
            long stdPrice, long vipPrice, CountDownLatch latch, List<Integer> winnerIds) throws Exception {
        latch.await();
        try {
            var created = showtimeService.createShowtime(
                    actorId, new ShowtimeDtos.ShowtimeWriteRequest(movieId, roomId, startTime, stdPrice, vipPrice));
            synchronized (winnerIds) {
                winnerIds.add(created.showtimeId());
            }
            return "created";
        } catch (CinemaErrors.CinemaException ex) {
            if ("SHOWTIME_CONFLICT".equals(ex.code())) {
                return "conflict";
            }
            throw ex;
        }
    }
}
