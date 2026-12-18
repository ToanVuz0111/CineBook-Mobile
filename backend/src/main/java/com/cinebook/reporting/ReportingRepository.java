package com.cinebook.reporting;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;

@Repository
class ReportingRepository {
    private final JdbcTemplate jdbc;
    private final String dailySql;
    private final String movieSql;

    ReportingRepository(JdbcTemplate jdbc) throws IOException {
        this.jdbc = jdbc;
        this.dailySql = load("01_daily_revenue.sql");
        this.movieSql = load("02_movie_revenue.sql");
    }

    private static String load(String name) throws IOException {
        // Declare JDBC parameters once and execute the exact Day 2 statement.
        return "DECLARE @FromUtc datetime2(3) = ?, @ToUtcExclusive datetime2(3) = ?;\n"
                + new ClassPathResource("sql/reporting/" + name).getContentAsString(StandardCharsets.UTF_8);
    }

    RevenueReport<RevenueReport.Day> daily(ReportingService.Period period) {
        return report(dailySql, period, (rs, row) -> new RevenueReport.Day(
                rs.getObject("date", LocalDate.class), rs.getBigDecimal("netRevenue").toBigIntegerExact()));
    }

    RevenueReport<RevenueReport.Movie> movies(ReportingService.Period period) {
        return report(movieSql, period, (rs, row) -> new RevenueReport.Movie(
                rs.getInt("movieId"), rs.getString("title"), rs.getBigDecimal("netRevenue").toBigIntegerExact(),
                rs.getLong("rank")));
    }

    private <T> RevenueReport<T> report(String sql, ReportingService.Period period, RowMapper<T> item) {
        return jdbc.query(sql, ps -> {
            // ISO UTC wall times bind to SQL Server datetime2 independently of the JVM default zone.
            ps.setString(1, period.fromUtc().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
            ps.setString(2, period.toUtcExclusive().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        }, rs -> {
            if (!rs.next()) throw new IllegalStateException("Missing revenue report header");
            var gross = rs.getBigDecimal("grossRevenue").toBigIntegerExact();
            var refund = rs.getBigDecimal("refundAmount").toBigIntegerExact();
            var net = rs.getBigDecimal("netRevenue").toBigIntegerExact();
            var items = new ArrayList<T>();
            while (rs.next()) items.add(item.mapRow(rs, items.size()));
            return new RevenueReport<>(period.from(), period.to(), gross, refund, net, items);
        });
    }
}
