package com.example.insurance.insurance;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class FailureInjectionTest {

    private final FailureInjection injection = new FailureInjection("RENT-FLAKY-", 2, "RENT-POISON-");

    @Test
    void flakyRentalsFailTheConfiguredNumberOfTimesThenSucceed() {
        assertThrows(FailureInjection.InjectedFailureException.class,
                () -> injection.beforeHandling("RENT-FLAKY-1", "e1"));
        assertThrows(FailureInjection.InjectedFailureException.class,
                () -> injection.beforeHandling("RENT-FLAKY-1", "e1"));
        assertDoesNotThrow(() -> injection.beforeHandling("RENT-FLAKY-1", "e1"));
    }

    @Test
    void poisonRentalsAlwaysFailAndOthersNeverDo() {
        for (int i = 0; i < 5; i++) {
            assertThrows(FailureInjection.InjectedFailureException.class,
                    () -> injection.beforeHandling("RENT-POISON-1", "e2"));
        }
        assertDoesNotThrow(() -> injection.beforeHandling("RENT-42AB", "e3"));
        assertDoesNotThrow(() -> new FailureInjection("", 2, "").beforeHandling("RENT-POISON-1", "e4"));
    }
}
