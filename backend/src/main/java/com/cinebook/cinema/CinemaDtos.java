package com.cinebook.cinema;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

public final class CinemaDtos {
    private CinemaDtos() {}

    public record GenreResponse(int genreId, String genreName) {}

    public record MovieResponse(
            int movieId,
            String title,
            int durationMinutes,
            LocalDate releaseDate,
            List<String> genres,
            String status
    ) {}

    public record PagedResponse<T>(
            List<T> items,
            int page,
            int size,
            long totalElements,
            int totalPages
    ) {}

    public record MovieWriteRequest(
            @NotBlank @Size(max = 200) String title,
            @NotNull @Min(1) @Max(1440) Integer durationMinutes,
            LocalDate releaseDate,
            @NotEmpty @Size(max = 20) List<@NotNull @Min(1) Integer> genreIds
    ) {
        public MovieWriteRequest {
            title = title == null ? null : title.trim();
        }
    }

    public record MovieStatusRequest(
            @NotBlank String status
    ) {
        public MovieStatusRequest {
            status = status == null ? null : status.trim();
        }
    }

    public record RoomResponse(
            int roomId,
            String roomCode,
            String status,
            int seatCount
    ) {}

    public record CreateRoomRequest(
            @NotBlank @Size(max = 32) String roomCode
    ) {
        public CreateRoomRequest {
            roomCode = roomCode == null ? null : roomCode.trim();
        }
    }

    public record SeatResponse(
            int seatId,
            int roomId,
            String seatCode,
            String seatType,
            String status
    ) {}

    public record RoomSeatsResponse(
            int roomId,
            String roomCode,
            String status,
            List<SeatResponse> seats
    ) {}

    public record SeatInput(
            @NotBlank @Size(max = 16) String seatCode,
            @NotBlank String seatType
    ) {
        public SeatInput {
            seatCode = seatCode == null ? null : seatCode.trim();
            seatType = seatType == null ? null : seatType.trim();
        }
    }

    public record AddSeatsRequest(
            @NotEmpty @Size(max = 200) List<@NotNull @Valid SeatInput> seats
    ) {}

    public record AddedSeatsResponse(
            int roomId,
            String roomCode,
            List<SeatResponse> addedSeats
    ) {}
}
