package com.example.rental.booking;

import java.time.Instant;
import java.util.List;

public record RentalResponse(
        String rentalId,
        String customerId,
        RentalStatus status,
        Rental.Vehicle vehicle,
        Rental.Period period,
        Rental.Price price,
        List<String> options,
        Instant createdAt,
        Instant returnedAt) {

    public static RentalResponse from(Rental rental) {
        return new RentalResponse(
                rental.getRentalId(),
                rental.getCustomerId(),
                rental.getStatus(),
                rental.getVehicle(),
                rental.getPeriod(),
                rental.getPrice(),
                rental.getOptions(),
                rental.getCreatedAt(),
                rental.getReturnedAt());
    }
}
