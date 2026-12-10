package com.example.insurance.messaging;

/**
 * A message that can never succeed (malformed JSON, unsupported contract,
 * invalid business data). It goes to the dead-letter queue immediately
 * instead of cycling through retries.
 */
public class PermanentEventException extends RuntimeException {

    private final String reason;

    public PermanentEventException(String reason, String message) {
        super(message);
        this.reason = reason;
    }

    public String reason() {
        return reason;
    }
}
