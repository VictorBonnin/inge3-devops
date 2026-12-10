package com.example.insurance.insurance;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Deterministic failure injection for the labs (NoSQL assignment 08b+,
 * increment 3): it never depends on killing a process at the right instant.
 * Only rentals whose identifier starts with a configured prefix are affected,
 * and the event contract is unchanged. Leave both prefixes empty in production.
 */
@Component
public class FailureInjection {

    private final String transientPrefix;
    private final int transientFailures;
    private final String persistentPrefix;
    private final Map<String, AtomicInteger> attempts = new ConcurrentHashMap<>();

    public FailureInjection(
            @Value("${failure-injection.transient-prefix:}") String transientPrefix,
            @Value("${failure-injection.transient-failures:2}") int transientFailures,
            @Value("${failure-injection.persistent-prefix:}") String persistentPrefix) {
        this.transientPrefix = transientPrefix;
        this.transientFailures = transientFailures;
        this.persistentPrefix = persistentPrefix;
    }

    public void beforeHandling(String rentalId, String eventId) {
        if (!persistentPrefix.isBlank() && rentalId.startsWith(persistentPrefix)) {
            throw new InjectedFailureException("Injected persistent failure for " + rentalId);
        }
        if (!transientPrefix.isBlank() && rentalId.startsWith(transientPrefix)) {
            int attempt = attempts.computeIfAbsent(eventId, key -> new AtomicInteger()).incrementAndGet();
            if (attempt <= transientFailures) {
                throw new InjectedFailureException(
                        "Injected transient failure " + attempt + "/" + transientFailures + " for " + rentalId);
            }
        }
    }

    /** A transient (retryable) processing failure. */
    public static class InjectedFailureException extends RuntimeException {

        public InjectedFailureException(String message) {
            super(message);
        }
    }
}
