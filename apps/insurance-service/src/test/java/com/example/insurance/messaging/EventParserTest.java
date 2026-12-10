package com.example.insurance.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

import com.example.insurance.TestEvents;

class EventParserTest {

    @Test
    void readsTheEnvelopeOfAPublishedExample() {
        IncomingEvent event = TestEvents.parse(TestEvents.rentalConfirmedV2());

        assertEquals("0f8d7a52-6a43-4f53-9a8e-1d2f3c4b5a60", event.eventId());
        assertEquals("RentalConfirmed", event.eventType());
        assertEquals(2, event.eventVersion());
        assertEquals("c0ffee00-1234-4cde-8f00-000000000042", event.correlationId());
    }

    @Test
    void monetaryAmountsKeepTheirExactDecimalValue() {
        var node = TestEvents.rentalConfirmedV1();
        IncomingEvent event = TestEvents.PARSER.parse(node.toString().replace("\"dailyRate\":40.0", "\"dailyRate\":40.10"));

        assertEquals(new java.math.BigDecimal("40.10"), event.decimal("/dailyRate"));
    }

    @Test
    void malformedJsonIsPermanent() {
        PermanentEventException error = assertThrows(PermanentEventException.class,
                () -> TestEvents.PARSER.parse("{not json"));
        assertEquals("MALFORMED_JSON", error.reason());
    }

    @Test
    void nonObjectIsPermanent() {
        assertEquals("MALFORMED_JSON", assertThrows(PermanentEventException.class,
                () -> TestEvents.PARSER.parse("[1,2]")).reason());
    }

    @Test
    void envelopeWithoutUuidIdentityIsPermanent() {
        var node = TestEvents.rentalConfirmedV1().put("eventId", "42");
        assertEquals("INVALID_ENVELOPE", assertThrows(PermanentEventException.class,
                () -> TestEvents.parse(node)).reason());
    }

    @Test
    void envelopeWithoutVersionIsPermanent() {
        var node = TestEvents.rentalConfirmedV1();
        node.remove("eventVersion");
        assertEquals("INVALID_ENVELOPE", assertThrows(PermanentEventException.class,
                () -> TestEvents.parse(node)).reason());
    }
}
