package com.example.rental.booking;

public class RentalNotFoundException extends RuntimeException {

    public RentalNotFoundException(String rentalId) {
        super("Unknown rental " + rentalId);
    }
}
