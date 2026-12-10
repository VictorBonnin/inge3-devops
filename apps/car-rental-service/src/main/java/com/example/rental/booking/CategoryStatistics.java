package com.example.rental.booking;

import java.math.BigDecimal;

public record CategoryStatistics(
        String category,
        long rentalCount,
        long totalDays,
        BigDecimal revenue,
        BigDecimal averageDailyRate) {
}
