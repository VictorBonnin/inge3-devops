package com.example.insurance.insurance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.example.insurance.TestEvents;
import com.example.insurance.messaging.PermanentEventException;

/** Consumer-side compatibility matrix for RentalConfirmed (Lab 06). */
class RentalFactsTest {

    @Test
    void v1AndV2OfTheSameFactUpcastToTheSameBusinessFacts() {
        RentalFacts v1 = RentalFacts.from(TestEvents.parse(TestEvents.rentalConfirmedV1()));
        RentalFacts v2 = RentalFacts.from(TestEvents.parse(TestEvents.rentalConfirmedV2()));

        assertEquals(v1.eventId(), v2.eventId());
        assertEquals(v1.rentalId(), v2.rentalId());
        assertEquals(v1.plateNumber(), v2.plateNumber());
        assertEquals(v1.category(), v2.category());
        assertEquals(v1.days(), v2.days());
        assertEquals(0, v1.totalPrice().compareTo(v2.totalPrice()));
        assertEquals(List.of(), v1.options(), "V1 carries no option");
        assertEquals(List.of("GPS"), v2.options());
    }

    @Test
    void unknownAdditiveFieldsAreIgnored() {
        var node = TestEvents.rentalConfirmedV2().put("loyaltyTier", "GOLD");

        assertEquals("RENT-42AB", RentalFacts.from(TestEvents.parse(node)).rentalId());
    }

    @Test
    void onlyKnownVersionsAreSupported() {
        assertTrue(RentalFacts.supports("RentalConfirmed", 1));
        assertTrue(RentalFacts.supports("RentalConfirmed", 2));
        assertFalse(RentalFacts.supports("RentalConfirmed", 3));
        assertFalse(RentalFacts.supports("RentalCancelled", 1));
    }

    @Test
    void v2ShapeAnnouncedAsV1IsAPermanentFailure() {
        var node = TestEvents.rentalConfirmedV2().put("eventVersion", 1);

        assertEquals("INVALID_PAYLOAD", assertThrows(PermanentEventException.class,
                () -> RentalFacts.from(TestEvents.parse(node))).reason());
    }

    @Test
    void invalidBusinessDataIsPermanent() {
        var node = TestEvents.rentalConfirmedV1().put("days", 0);
        assertThrows(PermanentEventException.class, () -> RentalFacts.from(TestEvents.parse(node)));

        var negative = TestEvents.rentalConfirmedV1().put("dailyRate", new BigDecimal("-1"));
        assertThrows(PermanentEventException.class, () -> RentalFacts.from(TestEvents.parse(negative)));
    }
}
