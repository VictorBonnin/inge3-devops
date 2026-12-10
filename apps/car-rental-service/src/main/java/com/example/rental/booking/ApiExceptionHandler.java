package com.example.rental.booking;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Translates integrity and validation failures to explicit HTTP errors. The
 * unique indexes remain the final guard against concurrent duplicates.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(DuplicateKeyException.class)
    ResponseEntity<Map<String, String>> duplicate(DuplicateKeyException exception) {
        String message = String.valueOf(exception.getMessage());
        String error = message.contains("ux_rentals_active_plate")
                ? "This car already has an active rental"
                : "A rental with this business identifier already exists";
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", error));
    }

    /** MongoDB unavailable: nothing was written, the client may retry later. */
    @ExceptionHandler(DataAccessResourceFailureException.class)
    ResponseEntity<Map<String, String>> storageUnavailable(DataAccessResourceFailureException exception) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("error", "Rental storage is unavailable, retry later"));
    }

    @ExceptionHandler(RentalConflictException.class)
    ResponseEntity<Map<String, String>> conflict(RentalConflictException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", String.valueOf(exception.getMessage())));
    }

    @ExceptionHandler({CarNotFoundException.class, RentalNotFoundException.class})
    ResponseEntity<Map<String, String>> notFound(RuntimeException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", String.valueOf(exception.getMessage())));
    }

    /** Only explicit request errors are 400: a generic IllegalArgumentException may hide an infrastructure failure. */
    @ExceptionHandler(InvalidRequestException.class)
    ResponseEntity<Map<String, String>> badRequest(InvalidRequestException exception) {
        return ResponseEntity.badRequest().body(Map.of("error", String.valueOf(exception.getMessage())));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<Map<String, Object>> invalid(MethodArgumentNotValidException exception) {
        Map<String, String> fields = new LinkedHashMap<>();
        exception.getBindingResult().getFieldErrors()
                .forEach(error -> fields.put(error.getField(), error.getDefaultMessage()));
        return ResponseEntity.badRequest().body(Map.of("error", "Invalid request", "fields", fields));
    }
}
