package com.cinebook.cinema;

import jakarta.validation.constraints.NotNull;

import java.time.OffsetDateTime;

public final class ShowtimeDtos {
    private ShowtimeDtos() {}

    public record ShowtimeWriteRequest(
            @NotNull Integer movieId,
            @NotNull Integer roomId,
            @NotNull OffsetDateTime startTime,
            @NotNull Long standardPrice,
            @NotNull Long vipPrice
    ) {}

    public record ShowtimeResponse(
            int showtimeId,
            int movieId,
            int roomId,
            OffsetDateTime startTime,
            OffsetDateTime endTime,
            long standardPrice,
            long vipPrice,
            String status
    ) {}

    public record ShowtimeCancelResponse(
            int showtimeId,
            String status
    ) {}
}
