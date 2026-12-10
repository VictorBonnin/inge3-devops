package com.example.insurance.insurance;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record InsuranceOfferResponse(
        String rentalId,
        String customerId,
        String plateNumber,
        String category,
        int days,
        List<String> options,
        BigDecimal dailyPremium,
        BigDecimal totalPremium,
        String currency,
        OfferStatus status,
        String sourceEventId,
        int sourceEventVersion,
        Instant createdAt,
        Instant acceptedAt) {

    public static InsuranceOfferResponse from(InsuranceOffer offer) {
        return new InsuranceOfferResponse(
                offer.getRentalId(),
                offer.getCustomerId(),
                offer.getVehicle().plateNumber(),
                offer.getVehicle().category(),
                offer.getDays(),
                offer.getOptions(),
                offer.getDailyPremium(),
                offer.getTotalPremium(),
                offer.getCurrency(),
                offer.getStatus(),
                offer.getSourceEventId(),
                offer.getSourceEventVersion(),
                offer.getCreatedAt(),
                offer.getAcceptedAt());
    }
}
