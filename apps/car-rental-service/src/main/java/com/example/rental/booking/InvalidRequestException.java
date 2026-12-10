package com.example.rental.booking;

/** A request that the client must change before retrying (HTTP 400). */
public class InvalidRequestException extends RuntimeException {

    public InvalidRequestException(String message) {
        super(message);
    }
}
