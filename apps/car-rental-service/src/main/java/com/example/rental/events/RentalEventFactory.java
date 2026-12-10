package com.example.rental.events;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.example.rental.booking.Rental;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Builds the RentalConfirmed integration event. During the V1 -> V2 migration
 * the producer stages one outbox row per published version (dual publish);
 * all representations share the same eventId because they describe one fact.
 */
@Component
public class RentalEventFactory {

    public static final String RENTAL_CONFIRMED = "RentalConfirmed";
    public static final String PRODUCER = "car-rental-service";

    private final ObjectMapper objectMapper;
    private final List<Integer> versions;

    public RentalEventFactory(
            ObjectMapper objectMapper,
            @Value("${events.rental-confirmed.versions:1,2}") String versions) {
        this.objectMapper = objectMapper;
        this.versions = Arrays.stream(versions.split(","))
                .map(String::trim).filter(value -> !value.isEmpty())
                .map(Integer::valueOf).distinct().sorted().toList();
        if (this.versions.isEmpty() || !List.of(1, 2).containsAll(this.versions)) {
            throw new IllegalArgumentException("events.rental-confirmed.versions must contain 1 and/or 2");
        }
    }

    public List<OutboxEvent> rentalConfirmed(Rental rental, UUID eventId, Instant occurredAt) {
        List<OutboxEvent> events = new ArrayList<>();
        for (int version : versions) {
            Map<String, Object> payload = version == 1
                    ? v1(rental, eventId, occurredAt)
                    : v2(rental, eventId, occurredAt);
            events.add(new OutboxEvent(
                    eventId.toString(),
                    RENTAL_CONFIRMED,
                    version,
                    "Rental",
                    rental.getRentalId(),
                    "rental.confirmed.v" + version,
                    write(payload),
                    rental.getCorrelationId(),
                    occurredAt));
        }
        return events;
    }

    public List<Integer> versions() {
        return versions;
    }

    private Map<String, Object> envelope(Rental rental, UUID eventId, Instant occurredAt, int version) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventId", eventId.toString());
        payload.put("eventType", RENTAL_CONFIRMED);
        payload.put("eventVersion", version);
        payload.put("occurredAt", occurredAt.toString());
        payload.put("producer", PRODUCER);
        payload.put("correlationId", rental.getCorrelationId());
        payload.put("rentalId", rental.getRentalId());
        payload.put("customerId", rental.getCustomerId());
        return payload;
    }

    private Map<String, Object> v1(Rental rental, UUID eventId, Instant occurredAt) {
        Map<String, Object> payload = envelope(rental, eventId, occurredAt, 1);
        payload.put("plateNumber", rental.getVehicle().plateNumber());
        payload.put("carBrand", rental.getVehicle().brand());
        payload.put("carCategory", rental.getVehicle().category());
        payload.put("days", rental.getPeriod().days());
        payload.put("dailyRate", rental.getPrice().dailyRate());
        payload.put("totalPrice", rental.getPrice().total());
        payload.put("currency", rental.getPrice().currency());
        payload.put("startDate", rental.getPeriod().startDate().toString());
        payload.put("endDate", rental.getPeriod().endDate().toString());
        return payload;
    }

    private Map<String, Object> v2(Rental rental, UUID eventId, Instant occurredAt) {
        Map<String, Object> payload = envelope(rental, eventId, occurredAt, 2);
        Map<String, Object> vehicle = new LinkedHashMap<>();
        vehicle.put("plateNumber", rental.getVehicle().plateNumber());
        vehicle.put("brand", rental.getVehicle().brand());
        vehicle.put("category", rental.getVehicle().category());
        Map<String, Object> period = new LinkedHashMap<>();
        period.put("startDate", rental.getPeriod().startDate().toString());
        period.put("endDate", rental.getPeriod().endDate().toString());
        period.put("days", rental.getPeriod().days());
        Map<String, Object> price = new LinkedHashMap<>();
        price.put("dailyRate", rental.getPrice().dailyRate());
        price.put("total", rental.getPrice().total());
        price.put("currency", rental.getPrice().currency());
        payload.put("vehicle", vehicle);
        payload.put("period", period);
        payload.put("price", price);
        payload.put("options", rental.getOptions());
        return payload;
    }

    private String write(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Could not serialize RentalConfirmed", error);
        }
    }
}
