package com.example.rental.events;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.example.rental.booking.Rental;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.ValidationMessage;

class RentalEventFactoryTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Instant now = Instant.parse("2026-12-10T09:00:00Z");

    private Rental rental() {
        LocalDate start = LocalDate.parse("2026-12-10");
        return new Rental(
                "RENT-42AB", "CUST-001",
                new Rental.Vehicle("ABC123", "Toyota", "economy"),
                List.of("GPS"),
                new Rental.Period(start, start.plusDays(3), 3),
                new Rental.Price(new BigDecimal("40.00"), new BigDecimal("120.00"), "EUR"),
                "corr-1", now);
    }

    @Test
    void dualPublishStagesOneRowPerVersionWithTheSameFactIdentity() {
        RentalEventFactory factory = new RentalEventFactory(objectMapper, "1,2");
        UUID eventId = UUID.randomUUID();

        List<OutboxEvent> events = factory.rentalConfirmed(rental(), eventId, now);

        assertEquals(2, events.size());
        assertEquals(eventId.toString() + ":v1", events.get(0).getId());
        assertEquals("rental.confirmed.v1", events.get(0).getRoutingKey());
        assertEquals("rental.confirmed.v2", events.get(1).getRoutingKey());
        assertTrue(events.stream().allMatch(event -> event.getEventId().equals(eventId.toString())));
        assertTrue(events.stream().allMatch(event -> event.getStatus() == OutboxStatus.PENDING));
    }

    @Test
    void v1PayloadMatchesItsPublishedSchema() throws Exception {
        OutboxEvent v1 = new RentalEventFactory(objectMapper, "1").rentalConfirmed(rental(), UUID.randomUUID(), now).get(0);

        JsonNode payload = objectMapper.readTree(v1.getPayload());

        assertNoViolation(ContractSchemas.validate("events/rental-confirmed/v1/schema.json", payload));
        assertEquals(120.0, payload.get("totalPrice").asDouble());
    }

    @Test
    void v2PayloadMatchesItsPublishedSchema() throws Exception {
        OutboxEvent v2 = new RentalEventFactory(objectMapper, "2").rentalConfirmed(rental(), UUID.randomUUID(), now).get(0);

        JsonNode payload = objectMapper.readTree(v2.getPayload());

        assertNoViolation(ContractSchemas.validate("events/rental-confirmed/v2/schema.json", payload));
        assertEquals("economy", payload.at("/vehicle/category").asText());
        assertEquals("GPS", payload.at("/options/0").asText());
    }

    @Test
    void publishedExamplesRemainValid() throws Exception {
        for (int version = 1; version <= 2; version++) {
            String folder = "events/rental-confirmed/v" + version;
            JsonNode example = objectMapper.readTree(Files.readString(
                    ContractSchemas.contracts().resolve(folder + "/examples/rental-confirmed.json")));
            assertNoViolation(ContractSchemas.validate(folder + "/schema.json", example), folder);
        }
    }

    @Test
    void v1PayloadIsRejectedByTheV2Schema() throws Exception {
        OutboxEvent v1 = new RentalEventFactory(objectMapper, "1").rentalConfirmed(rental(), UUID.randomUUID(), now).get(0);

        assertTrue(ContractSchemas.validate("events/rental-confirmed/v2/schema.json",
                objectMapper.readTree(v1.getPayload())).size() > 0, "V2 is a breaking revision");
    }

    @Test
    void rejectsUnknownVersions() {
        assertThrows(IllegalArgumentException.class, () -> new RentalEventFactory(objectMapper, "3"));
    }

    private static void assertNoViolation(Set<ValidationMessage> violations) {
        assertTrue(violations.isEmpty(), violations::toString);
    }

    private static void assertNoViolation(Set<ValidationMessage> violations, String label) {
        assertTrue(violations.isEmpty(), () -> label + ": " + violations);
    }
}
