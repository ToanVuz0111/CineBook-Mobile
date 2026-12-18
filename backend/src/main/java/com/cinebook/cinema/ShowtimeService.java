package com.cinebook.cinema;

import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
public class ShowtimeService {
    static final ZoneId CINEMA_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final ShowtimeRepository showtimes;

    public ShowtimeService(ShowtimeRepository showtimes) {
        this.showtimes = showtimes;
    }

    public List<ShowtimeDtos.ShowtimeResponse> listShowtimes(
            Integer movieId,
            Integer roomId,
            String dateStr,
            String statusStr) {
        if (movieId != null && movieId <= 0) {
            throw CinemaErrors.validation("movieId must be a positive integer.");
        }
        if (roomId != null && roomId <= 0) {
            throw CinemaErrors.validation("roomId must be a positive integer.");
        }

        LocalDateTime fromUtc = null;
        LocalDateTime toUtc = null;
        if (dateStr != null && !dateStr.trim().isEmpty()) {
            LocalDate localDate = parseDate(dateStr.trim());
            fromUtc = localDate.atStartOfDay(CINEMA_ZONE)
                    .withZoneSameInstant(ZoneOffset.UTC)
                    .toLocalDateTime();
            toUtc = localDate.plusDays(1).atStartOfDay(CINEMA_ZONE)
                    .withZoneSameInstant(ZoneOffset.UTC)
                    .toLocalDateTime();
            if (!isWithinSqlServerDateTime2(fromUtc) || !isWithinSqlServerDateTime2(toUtc)) {
                throw CinemaErrors.validation("Date is outside the supported SQL Server range.");
            }
        }

        String statusFilter = parseStatusFilter(statusStr);
        return showtimes.findShowtimes(movieId, roomId, fromUtc, toUtc, statusFilter)
                .stream()
                .map(ShowtimeService::toResponse)
                .toList();
    }

    public ShowtimeDtos.ShowtimeResponse getShowtime(int showtimeId) {
        requirePositiveId(showtimeId, "showtimeId");
        ShowtimeRepository.ShowtimeRow row = showtimes.findShowtimeById(showtimeId)
                .orElseThrow(() -> CinemaErrors.notFound("SHOWTIME_NOT_FOUND", "Showtime not found."));
        return toResponse(row);
    }

    /* No Spring @Transactional: dbo.CreateShowtime owns the transaction and sp_getapplock lifecycle. */
    public ShowtimeDtos.ShowtimeResponse createShowtime(int actorId, ShowtimeDtos.ShowtimeWriteRequest input) {
        validateWritePrices(input);
        LocalDateTime startUtc = toUtcMillis(input.startTime());
        ShowtimeRepository.ShowtimeRow row = showtimes.createShowtime(
                actorId,
                input.movieId(),
                input.roomId(),
                startUtc,
                input.standardPrice(),
                input.vipPrice());
        return toResponse(row);
    }

    /* No Spring @Transactional: dbo.UpdateShowtime owns the transaction and sp_getapplock lifecycle. */
    public ShowtimeDtos.ShowtimeResponse updateShowtime(
            int actorId,
            int showtimeId,
            ShowtimeDtos.ShowtimeWriteRequest input) {
        requirePositiveId(showtimeId, "showtimeId");
        validateWritePrices(input);
        LocalDateTime startUtc = toUtcMillis(input.startTime());
        ShowtimeRepository.ShowtimeRow row = showtimes.updateShowtime(
                actorId,
                showtimeId,
                input.movieId(),
                input.roomId(),
                startUtc,
                input.standardPrice(),
                input.vipPrice());
        return toResponse(row);
    }

    /* No Spring @Transactional: dbo.CancelShowtime owns the transaction and sp_getapplock lifecycle. */
    public ShowtimeDtos.ShowtimeCancelResponse cancelShowtime(int actorId, int showtimeId) {
        requirePositiveId(showtimeId, "showtimeId");
        return showtimes.cancelShowtime(actorId, showtimeId);
    }

    private static void validateWritePrices(ShowtimeDtos.ShowtimeWriteRequest input) {
        if (input.standardPrice() <= 0 || input.vipPrice() <= 0) {
            throw CinemaErrors.badRequest("INVALID_PRICE", "Ticket prices must be greater than zero.");
        }
    }

    private static LocalDate parseDate(String raw) {
        try {
            return LocalDate.parse(raw);
        } catch (DateTimeParseException ex) {
            throw CinemaErrors.validation("Date must use ISO format YYYY-MM-DD.");
        }
    }

    private static String parseStatusFilter(String statusStr) {
        if (statusStr == null || statusStr.trim().isEmpty()) {
            return "SCHEDULED";
        }
        return switch (statusStr.trim()) {
            case "SCHEDULED" -> "SCHEDULED";
            case "CANCELLED" -> "CANCELLED";
            case "ALL" -> null;
            default -> throw CinemaErrors.validation("Status filter must be SCHEDULED, CANCELLED, or ALL.");
        };
    }

    private static void requirePositiveId(int id, String name) {
        if (id <= 0) {
            throw CinemaErrors.validation(name + " must be a positive integer.");
        }
    }

    private static LocalDateTime toUtcMillis(OffsetDateTime time) {
        LocalDateTime utc = time.withOffsetSameInstant(ZoneOffset.UTC)
                .toLocalDateTime()
                .truncatedTo(ChronoUnit.MILLIS);
        if (!isWithinSqlServerWriteRange(utc)) {
            throw CinemaErrors.validation("Start time is outside the supported SQL Server range.");
        }
        return utc;
    }

    private static boolean isWithinSqlServerDateTime2(LocalDateTime utc) {
        int year = utc.getYear();
        return year >= 1 && year <= 9999;
    }

    private static boolean isWithinSqlServerWriteRange(LocalDateTime utc) {
        int year = utc.getYear();
        return year >= 1 && year <= 9998;
    }

    private static OffsetDateTime toCinemaOffset(LocalDateTime utc) {
        return utc.atOffset(ZoneOffset.UTC)
                .atZoneSameInstant(CINEMA_ZONE)
                .toOffsetDateTime();
    }

    private static ShowtimeDtos.ShowtimeResponse toResponse(ShowtimeRepository.ShowtimeRow row) {
        return new ShowtimeDtos.ShowtimeResponse(
                row.showtimeId(),
                row.movieId(),
                row.roomId(),
                toCinemaOffset(row.startUtc()),
                toCinemaOffset(row.endUtc()),
                row.standardPrice(),
                row.vipPrice(),
                row.status());
    }
}
