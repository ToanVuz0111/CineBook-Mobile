package com.cinebook.cinema;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class RoomRepository {
    public record RoomRow(int roomId, String roomCode, boolean active, int seatCount) {}

    private final JdbcTemplate jdbc;

    public RoomRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<RoomRow> findAllRooms() {
        return jdbc.query("""
                SELECT r.RoomId, r.RoomCode, r.IsActive, COUNT(s.SeatId) AS SeatCount
                FROM dbo.Rooms r
                LEFT JOIN dbo.Seats s ON s.RoomId = r.RoomId
                GROUP BY r.RoomId, r.RoomCode, r.IsActive
                ORDER BY r.RoomCode ASC, r.RoomId ASC
                """, (rs, rowNum) -> new RoomRow(
                rs.getInt("RoomId"),
                rs.getString("RoomCode"),
                rs.getBoolean("IsActive"),
                rs.getInt("SeatCount")));
    }

    public Optional<RoomRow> findRoomById(int roomId) {
        List<RoomRow> rows = jdbc.query("""
                SELECT r.RoomId, r.RoomCode, r.IsActive, COUNT(s.SeatId) AS SeatCount
                FROM dbo.Rooms r
                LEFT JOIN dbo.Seats s ON s.RoomId = r.RoomId
                WHERE r.RoomId = ?
                GROUP BY r.RoomId, r.RoomCode, r.IsActive
                """, (rs, rowNum) -> new RoomRow(
                rs.getInt("RoomId"),
                rs.getString("RoomCode"),
                rs.getBoolean("IsActive"),
                rs.getInt("SeatCount")), roomId);
        return rows.stream().findFirst();
    }

    public int insertRoom(String roomCode) {
        Integer id = jdbc.queryForObject("""
                INSERT INTO dbo.Rooms (RoomCode, IsActive)
                OUTPUT INSERTED.RoomId
                VALUES (?, 1)
                """, Integer.class, roomCode);
        if (id == null) {
            throw new IllegalStateException("Failed to retrieve generated RoomId.");
        }
        return id;
    }

    public List<CinemaDtos.SeatResponse> findSeatsByRoomId(int roomId) {
        return jdbc.query("""
                SELECT s.SeatId, s.RoomId, s.SeatCode, st.TypeCode, s.IsActive
                FROM dbo.Seats s
                JOIN dbo.SeatTypes st ON st.SeatTypeId = s.SeatTypeId
                WHERE s.RoomId = ?
                ORDER BY s.SeatCode ASC, s.SeatId ASC
                """, (rs, rowNum) -> new CinemaDtos.SeatResponse(
                rs.getInt("SeatId"),
                rs.getInt("RoomId"),
                rs.getString("SeatCode"),
                rs.getString("TypeCode"),
                rs.getBoolean("IsActive") ? "ACTIVE" : "INACTIVE"), roomId);
    }

    public Map<String, Integer> findSeatTypeIdsByCode() {
        Map<String, Integer> map = new LinkedHashMap<>();
        jdbc.query("SELECT SeatTypeId, TypeCode FROM dbo.SeatTypes", rs -> {
            map.put(rs.getString("TypeCode"), rs.getInt("SeatTypeId"));
        });
        return map;
    }

    public int insertSeat(int roomId, String seatCode, int seatTypeId) {
        Integer id = jdbc.queryForObject("""
                INSERT INTO dbo.Seats (RoomId, SeatCode, SeatTypeId, IsActive)
                OUTPUT INSERTED.SeatId
                VALUES (?, ?, ?, 1)
                """, Integer.class, roomId, seatCode, seatTypeId);
        if (id == null) {
            throw new IllegalStateException("Failed to retrieve generated SeatId.");
        }
        return id;
    }
}
