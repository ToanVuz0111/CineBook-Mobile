package com.cinebook.cinema;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class RoomService {
    private static final Set<String> SUPPORTED_SEAT_TYPES = Set.of("STANDARD", "VIP");

    private final RoomRepository rooms;

    public RoomService(RoomRepository rooms) {
        this.rooms = rooms;
    }

    public List<CinemaDtos.RoomResponse> listRooms() {
        return rooms.findAllRooms().stream().map(RoomService::toRoomResponse).toList();
    }

    @Transactional
    public CinemaDtos.RoomResponse createRoom(CinemaDtos.CreateRoomRequest input) {
        try {
            int roomId = rooms.insertRoom(input.roomCode());
            return new CinemaDtos.RoomResponse(roomId, input.roomCode(), "ACTIVE", 0);
        } catch (DuplicateKeyException ex) {
            throw CinemaErrors.conflict("ROOM_CODE_ALREADY_EXISTS", "Room code already exists.");
        }
    }

    public CinemaDtos.RoomSeatsResponse listRoomSeats(int roomId) {
        requirePositiveId(roomId, "roomId");
        RoomRepository.RoomRow room = rooms.findRoomById(roomId)
                .orElseThrow(() -> CinemaErrors.notFound("ROOM_NOT_FOUND", "Room not found."));
        List<CinemaDtos.SeatResponse> seats = rooms.findSeatsByRoomId(roomId);
        return new CinemaDtos.RoomSeatsResponse(
                room.roomId(),
                room.roomCode(),
                room.active() ? "ACTIVE" : "INACTIVE",
                seats);
    }

    @Transactional
    public CinemaDtos.AddedSeatsResponse addSeats(int roomId, CinemaDtos.AddSeatsRequest input) {
        requirePositiveId(roomId, "roomId");
        RoomRepository.RoomRow room = rooms.findRoomById(roomId)
                .orElseThrow(() -> CinemaErrors.notFound("ROOM_NOT_FOUND", "Room not found."));

        Set<String> seenCodes = new HashSet<>();
        for (CinemaDtos.SeatInput seat : input.seats()) {
            if (!SUPPORTED_SEAT_TYPES.contains(seat.seatType())) {
                throw CinemaErrors.validation("Seat type must be STANDARD or VIP.");
            }
            String normalized = seat.seatCode().toUpperCase(Locale.ROOT);
            if (!seenCodes.add(normalized)) {
                throw CinemaErrors.validation("Duplicate seat codes in the same request are not allowed.");
            }
        }

        Map<String, Integer> seatTypes = rooms.findSeatTypeIdsByCode();
        for (CinemaDtos.SeatInput seat : input.seats()) {
            if (!seatTypes.containsKey(seat.seatType())) {
                throw new DataIntegrityViolationException("Missing seeded seat type: " + seat.seatType());
            }
        }

        List<CinemaDtos.SeatResponse> created = new ArrayList<>(input.seats().size());
        try {
            for (CinemaDtos.SeatInput seat : input.seats()) {
                int seatTypeId = seatTypes.get(seat.seatType());
                int seatId = rooms.insertSeat(roomId, seat.seatCode(), seatTypeId);
                created.add(new CinemaDtos.SeatResponse(
                        seatId, roomId, seat.seatCode(), seat.seatType(), "ACTIVE"));
            }
        } catch (DuplicateKeyException ex) {
            throw CinemaErrors.conflict("SEAT_CODE_ALREADY_EXISTS",
                    "One or more seat codes already exist in this room.");
        }

        return new CinemaDtos.AddedSeatsResponse(room.roomId(), room.roomCode(), List.copyOf(created));
    }

    private static void requirePositiveId(int id, String name) {
        if (id <= 0) {
            throw CinemaErrors.validation(name + " must be a positive integer.");
        }
    }

    private static CinemaDtos.RoomResponse toRoomResponse(RoomRepository.RoomRow row) {
        return new CinemaDtos.RoomResponse(
                row.roomId(),
                row.roomCode(),
                row.active() ? "ACTIVE" : "INACTIVE",
                row.seatCount());
    }
}
