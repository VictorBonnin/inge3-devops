package com.example.insurance.insurance;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * dailyPremium = max(minimum, ceil(dailyRate * rate)) + surcharge if an
 * additional driver is declared (an option only published by RentalConfirmed V2).
 */
@Component
public class PremiumCalculator {

    private final BigDecimal rate;
    private final BigDecimal minimumDaily;
    private final BigDecimal additionalDriverDaily;

    public PremiumCalculator(
            @Value("${insurance.premium.rate:0.10}") BigDecimal rate,
            @Value("${insurance.premium.minimum-daily:5.00}") BigDecimal minimumDaily,
            @Value("${insurance.premium.additional-driver-daily:2.00}") BigDecimal additionalDriverDaily) {
        this.rate = rate;
        this.minimumDaily = minimumDaily.setScale(2, RoundingMode.HALF_UP);
        this.additionalDriverDaily = additionalDriverDaily.setScale(2, RoundingMode.HALF_UP);
    }

    public Premium calculate(BigDecimal dailyRate, int days, List<String> options) {
        BigDecimal daily = dailyRate.multiply(rate).setScale(2, RoundingMode.CEILING).max(minimumDaily);
        if (options.contains("ADDITIONAL_DRIVER")) {
            daily = daily.add(additionalDriverDaily);
        }
        return new Premium(daily, daily.multiply(BigDecimal.valueOf(days)).setScale(2, RoundingMode.HALF_UP));
    }

    public record Premium(BigDecimal daily, BigDecimal total) {
    }
}
