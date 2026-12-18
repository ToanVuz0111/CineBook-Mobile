package com.cinebook.reporting;

import org.springframework.stereotype.Service;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

@Service
class ReportingService {
    private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");
    private final ReportingRepository repository;

    ReportingService(ReportingRepository repository) {
        this.repository = repository;
    }

    record Period(LocalDate from, LocalDate to) {
        LocalDateTime fromUtc() {
            var start = utcMidnight(from);
            // datetime2 starts in year 1. An earlier bound includes the same stored rows.
            return start.getYear() < 1 ? LocalDate.of(1, 1, 1).atStartOfDay() : start;
        }

        LocalDateTime toUtcExclusive() {
            return utcMidnight(to.plusDays(1));
        }

        private static LocalDateTime utcMidnight(LocalDate date) {
            return date.atStartOfDay(VIETNAM).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        }
    }

    static class InvalidPeriod extends RuntimeException {}

    private LocalDate date(String value) {
        if (value == null || !value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) throw new InvalidPeriod();
        try {
            var parsed = LocalDate.parse(value);
            if (parsed.getYear() == 0) throw new InvalidPeriod();
            return parsed;
        } catch (DateTimeException ex) {
            throw new InvalidPeriod();
        }
    }

    private Period period(String from, String to) {
        var period = new Period(date(from), date(to));
        if (period.from().isAfter(period.to())) throw new InvalidPeriod();
        return period;
    }

    RevenueReport<RevenueReport.Day> daily(String from, String to) {
        return repository.daily(period(from, to));
    }

    RevenueReport<RevenueReport.Movie> movies(String from, String to) {
        return repository.movies(period(from, to));
    }
}
