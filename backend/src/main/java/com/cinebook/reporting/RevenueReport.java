package com.cinebook.reporting;

import java.math.BigInteger;
import java.time.LocalDate;
import java.util.List;

public record RevenueReport<T>(LocalDate from, LocalDate to, BigInteger grossRevenue,
        BigInteger refundAmount, BigInteger netRevenue, List<T> items) {
    public record Day(LocalDate date, BigInteger netRevenue) {}
    public record Movie(int movieId, String title, BigInteger netRevenue, long rank) {}
}
