package com.example.rental.booking;

public class CarNotFoundException extends RuntimeException {

    public CarNotFoundException(String plateNumber) {
        super("Unknown car " + plateNumber);
    }
}
