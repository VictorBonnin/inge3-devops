package com.example.insurance.insurance;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

class PremiumCalculatorTest {

    private final PremiumCalculator calculator =
            new PremiumCalculator(new BigDecimal("0.10"), new BigDecimal("5.00"), new BigDecimal("2.00"));

    @Test
    void cheapCategoriesPayTheMinimumDailyPremium() {
        PremiumCalculator.Premium premium = calculator.calculate(new BigDecimal("40.00"), 3, List.of());

        assertEquals(new BigDecimal("5.00"), premium.daily());
        assertEquals(new BigDecimal("15.00"), premium.total());
    }

    @Test
    void premiumIsTenPercentRoundedUp() {
        assertEquals(new BigDecimal("10.00"), calculator.calculate(new BigDecimal("100.00"), 1, List.of()).daily());
        assertEquals(new BigDecimal("6.01"), calculator.calculate(new BigDecimal("60.01"), 1, List.of()).daily());
    }

    @Test
    void additionalDriverAddsASurcharge() {
        PremiumCalculator.Premium premium =
                calculator.calculate(new BigDecimal("100.00"), 2, List.of("GPS", "ADDITIONAL_DRIVER"));

        assertEquals(new BigDecimal("12.00"), premium.daily());
        assertEquals(new BigDecimal("24.00"), premium.total());
    }
}
