package com.example.insurance.insurance;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.example.insurance.outbox.OutboxEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/** InsuranceOfferProposed V1 and InsuranceOfferAccepted V1 (contracts/events). */
@Component
public class InsuranceEventFactory {

    public static final String PROPOSED = "InsuranceOfferProposed";
    public static final String ACCEPTED = "InsuranceOfferAccepted";

    private final ObjectMapper objectMapper;

    public InsuranceEventFactory(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public OutboxEvent proposed(InsuranceOffer offer) {
        return event(PROPOSED, "insurance.offer-proposed.v1", offer.getProposedEventId(), offer,
                offer.getCreatedAt(), offer.getCorrelationId());
    }

    public OutboxEvent accepted(InsuranceOffer offer, String correlationId) {
        return event(ACCEPTED, "insurance.offer-accepted.v1", offer.getAcceptedEventId(), offer,
                offer.getAcceptedAt(), correlationId);
    }

    private OutboxEvent event(
            String type, String routingKey, String eventId, InsuranceOffer offer,
            Instant occurredAt, String correlationId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventId", eventId);
        payload.put("eventType", type);
        payload.put("eventVersion", 1);
        payload.put("occurredAt", occurredAt.toString());
        payload.put("producer", "insurance-service");
        payload.put("correlationId", correlationId);
        payload.put("rentalId", offer.getRentalId());
        payload.put("sourceEventId", offer.getSourceEventId());
        payload.put("plateNumber", offer.getVehicle().plateNumber());
        payload.put("dailyPremium", offer.getDailyPremium());
        payload.put("totalPremium", offer.getTotalPremium());
        payload.put("currency", offer.getCurrency());
        payload.put("status", offer.getStatus().name());
        try {
            return new OutboxEvent(eventId, type, 1, "InsuranceOffer", offer.getRentalId(), routingKey,
                    objectMapper.writeValueAsString(payload), correlationId, occurredAt);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Could not serialize " + type, error);
        }
    }
}
