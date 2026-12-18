package com.cinebook.cinema;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "CINEBOOK_SQL_TESTS", matches = "true")
class CinemaSqlServerTests {
    @Autowired MovieService movieService;
    @Autowired RoomService roomService;
    @Autowired JdbcTemplate jdbc;

    @Test
    void movieCreateUpdateStatusAndSearchAgainstSqlServer() {
        List<CinemaDtos.GenreResponse> genres = movieService.listGenres();
        assertThat(genres.size()).isGreaterThanOrEqualTo(2);
        int g1 = genres.get(0).genreId();
        int g2 = genres.get(1).genreId();
        String title = "TV2-Test-" + UUID.randomUUID();
        Integer createdId = null;
        try {
            var created = movieService.createMovie(new CinemaDtos.MovieWriteRequest(
                    title, 121, LocalDate.of(2026, 5, 1), List.of(g1, g2)));
            createdId = created.movieId();
            assertThat(created.status()).isEqualTo("ACTIVE");
            assertThat(created.genres()).hasSize(2);

            var page = movieService.listMovies(0, 10, title, "ACTIVE");
            assertThat(page.totalElements()).isEqualTo(1);
            assertThat(page.items().getFirst().movieId()).isEqualTo(createdId);

            var updated = movieService.updateMovie(createdId, new CinemaDtos.MovieWriteRequest(
                    title + " v2", 130, LocalDate.of(2026, 5, 2), List.of(g1)));
            assertThat(updated.durationMinutes()).isEqualTo(130);
            assertThat(updated.genres()).hasSize(1);

            var deactivated = movieService.updateMovieStatus(createdId, new CinemaDtos.MovieStatusRequest("INACTIVE"));
            assertThat(deactivated.status()).isEqualTo("INACTIVE");
        } finally {
            if (createdId != null) {
                jdbc.update("DELETE FROM dbo.MovieGenres WHERE MovieId = ?", createdId);
                jdbc.update("DELETE FROM dbo.Movies WHERE MovieId = ?", createdId);
            }
        }
    }

    @Test
    void roomAndSeatCreationRejectsDuplicatesAgainstSqlServer() {
        String roomCode = "T2-" + UUID.randomUUID().toString().substring(0, 8);
        Integer roomId = null;
        try {
            var room = roomService.createRoom(new CinemaDtos.CreateRoomRequest(roomCode));
            roomId = room.roomId();
            assertThat(room.status()).isEqualTo("ACTIVE");

            assertThatThrownBy(() -> roomService.createRoom(new CinemaDtos.CreateRoomRequest(roomCode)))
                    .isInstanceOf(CinemaErrors.CinemaException.class);

            var added = roomService.addSeats(roomId, new CinemaDtos.AddSeatsRequest(List.of(
                    new CinemaDtos.SeatInput("A01", "STANDARD"),
                    new CinemaDtos.SeatInput("B01", "VIP"))));
            assertThat(added.addedSeats()).hasSize(2);

            int finalRoomId = roomId;
            assertThatThrownBy(() -> roomService.addSeats(finalRoomId, new CinemaDtos.AddSeatsRequest(List.of(
                    new CinemaDtos.SeatInput("C01", "STANDARD"),
                    new CinemaDtos.SeatInput("A01", "VIP")))))
                    .isInstanceOf(CinemaErrors.CinemaException.class);

            var seats = roomService.listRoomSeats(roomId);
            assertThat(seats.seats()).hasSize(2);
        } finally {
            if (roomId != null) {
                jdbc.update("DELETE FROM dbo.Seats WHERE RoomId = ?", roomId);
                jdbc.update("DELETE FROM dbo.Rooms WHERE RoomId = ?", roomId);
            }
        }
    }
}
