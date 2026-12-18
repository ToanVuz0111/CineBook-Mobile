package com.cinebook.cinema;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Repository
public class ShowtimeRepository {
    public record ShowtimeRow(
            int showtimeId,
            int movieId,
            int roomId,
            LocalDateTime startUtc,
            LocalDateTime endUtc,
            long standardPrice,
            long vipPrice,
            String status
    ) {}

    private final JdbcTemplate jdbc;

    public ShowtimeRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<ShowtimeRow> findShowtimes(
            Integer movieId,
            Integer roomId,
            LocalDateTime fromUtc,
            LocalDateTime toUtc,
            String statusFilter) {
        StringBuilder sql = new StringBuilder("""
                SELECT ShowtimeId, MovieId, RoomId, StartUtc, EndUtc, StandardPrice, VipPrice, Status
                FROM dbo.Showtimes
                WHERE 1 = 1
                """);
        List<Object> params = new ArrayList<>();
        if (movieId != null) {
            sql.append(" AND MovieId = ?");
            params.add(movieId);
        }
        if (roomId != null) {
            sql.append(" AND RoomId = ?");
            params.add(roomId);
        }
        if (fromUtc != null && toUtc != null) {
            sql.append(" AND StartUtc >= ? AND StartUtc < ?");
            params.add(fromUtc);
            params.add(toUtc);
        }
        if (statusFilter != null) {
            sql.append(" AND Status = ?");
            params.add(statusFilter);
        }
        sql.append(" ORDER BY StartUtc ASC, ShowtimeId ASC");

        return jdbc.query(sql.toString(), (rs, rowNum) -> mapRow(rs), params.toArray());
    }

    public Optional<ShowtimeRow> findShowtimeById(int showtimeId) {
        List<ShowtimeRow> rows = jdbc.query("""
                SELECT ShowtimeId, MovieId, RoomId, StartUtc, EndUtc, StandardPrice, VipPrice, Status
                FROM dbo.Showtimes
                WHERE ShowtimeId = ?
                """, (rs, rowNum) -> mapRow(rs), showtimeId);
        return rows.stream().findFirst();
    }

    public ShowtimeRow createShowtime(
            int actorId,
            int movieId,
            int roomId,
            LocalDateTime startUtc,
            long standardPrice,
            long vipPrice) {
        try {
            List<ShowtimeRow> rows = jdbc.query(
                    "EXEC dbo.CreateShowtime ?, ?, ?, ?, ?, ?",
                    (rs, rowNum) -> mapRow(rs),
                    actorId, movieId, roomId, startUtc, standardPrice, vipPrice);
            if (rows.isEmpty()) {
                throw new IllegalStateException("CreateShowtime returned no row.");
            }
            return rows.getFirst();
        } catch (DataAccessException ex) {
            throw translateProcedureError(ex);
        }
    }

    public ShowtimeRow updateShowtime(
            int actorId,
            int showtimeId,
            int movieId,
            int roomId,
            LocalDateTime startUtc,
            long standardPrice,
            long vipPrice) {
        try {
            List<ShowtimeRow> rows = jdbc.query(
                    "EXEC dbo.UpdateShowtime ?, ?, ?, ?, ?, ?, ?",
                    (rs, rowNum) -> mapRow(rs),
                    actorId, showtimeId, movieId, roomId, startUtc, standardPrice, vipPrice);
            if (rows.isEmpty()) {
                throw new IllegalStateException("UpdateShowtime returned no row.");
            }
            return rows.getFirst();
        } catch (DataAccessException ex) {
            throw translateProcedureError(ex);
        }
    }

    public ShowtimeDtos.ShowtimeCancelResponse cancelShowtime(int actorId, int showtimeId) {
        try {
            List<ShowtimeDtos.ShowtimeCancelResponse> rows = jdbc.query(
                    "EXEC dbo.CancelShowtime ?, ?",
                    (rs, rowNum) -> new ShowtimeDtos.ShowtimeCancelResponse(
                            rs.getInt("ShowtimeId"),
                            rs.getString("Status")),
                    actorId, showtimeId);
            if (rows.isEmpty()) {
                throw new IllegalStateException("CancelShowtime returned no row.");
            }
            return rows.getFirst();
        } catch (DataAccessException ex) {
            throw translateProcedureError(ex);
        }
    }

    private static RuntimeException translateProcedureError(DataAccessException ex) {
        Integer sqlError = extractSqlErrorCode(ex);
        if (sqlError == null) {
            return ex;
        }
        return switch (sqlError) {
            case 51001 -> CinemaErrors.forbidden("Access denied.");
            case 51002 -> CinemaErrors.validation("Invalid showtime request.");
            case 51003 -> CinemaErrors.badRequest("INVALID_MOVIE", "Movie does not exist or is inactive.");
            case 51004 -> CinemaErrors.badRequest("INVALID_ROOM", "Room does not exist or is inactive.");
            case 51005 -> CinemaErrors.badRequest("INVALID_PRICE", "Ticket prices must be greater than zero.");
            case 51006 -> CinemaErrors.conflict("SHOWTIME_CONFLICT",
                    "Showtime conflicts with room schedule or cannot be modified or cancelled.");
            case 51007 -> CinemaErrors.notFound("SHOWTIME_NOT_FOUND", "Showtime not found.");
            default -> ex;
        };
    }

    private static Integer extractSqlErrorCode(Throwable error) {
        Throwable cursor = error;
        while (cursor != null) {
            if (cursor instanceof SQLException sqlEx && sqlEx.getErrorCode() != 0) {
                return sqlEx.getErrorCode();
            }
            cursor = cursor.getCause();
        }
        return null;
    }

    private static ShowtimeRow mapRow(ResultSet rs) throws SQLException {
        return new ShowtimeRow(
                rs.getInt("ShowtimeId"),
                rs.getInt("MovieId"),
                rs.getInt("RoomId"),
                rs.getObject("StartUtc", LocalDateTime.class),
                rs.getObject("EndUtc", LocalDateTime.class),
                rs.getLong("StandardPrice"),
                rs.getLong("VipPrice"),
                rs.getString("Status"));
    }
}
